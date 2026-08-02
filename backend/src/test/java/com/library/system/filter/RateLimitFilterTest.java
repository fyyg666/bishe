package com.library.system.filter;

import com.library.system.base.BaseTest;
import com.library.system.security.SecurityAuditLogger;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.concurrent.Semaphore;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * RateLimitFilter 单元测试
 *
 * <p>覆盖重点（来源于 2026-06-01 全面缺陷修复批次3 Medium 修复）：</p>
 * <ul>
 *   <li>FIXED: SEC-MEDIUM {@code getClientIp()} 取 X-Forwarded-For 链首位 IP（真实客户端 IP），
 *       原代码取末位导致限流基于代理 IP 而失效。</li>
 *   <li>FIXED: CONCURRENCY-MEDIUM {@code doFilterInternal} 中本地限流降级的信号量
 *       释放逻辑统一收敛到 {@code finally} 块，原代码在多个 catch 块中提前释放
 *       导致 semaphore 泄漏或重复释放。</li>
 * </ul>
 */
@DisplayName("RateLimitFilter 单元测试")
class RateLimitFilterTest extends BaseTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private SecurityAuditLogger securityAuditLogger;

    @InjectMocks
    private RateLimitFilter rateLimitFilter;

    private MockHttpServletRequest request;
    private MockHttpServletResponse response;
    private FilterChain filterChain;

    @BeforeEach
    void setUp() throws Exception {
        // 注入 @Value 字段（无法通过 Mockito 注入）
        ReflectionTestUtils.setField(rateLimitFilter, "enabled", true);
        ReflectionTestUtils.setField(rateLimitFilter, "trustProxyHeaders", false);
        ReflectionTestUtils.setField(rateLimitFilter, "defaultLimit", 60);
        ReflectionTestUtils.setField(rateLimitFilter, "windowSize", 60);
        ReflectionTestUtils.setField(rateLimitFilter, "rateLimitPrefix", "rate:");
        ReflectionTestUtils.setField(rateLimitFilter, "loginLimit", 5);
        ReflectionTestUtils.setField(rateLimitFilter, "registerLimit", 3);
        ReflectionTestUtils.setField(rateLimitFilter, "heavyLimit", 10);
        ReflectionTestUtils.setField(rateLimitFilter, "heavyWindowSeconds", 600);
        // 默认 Redis 可用，单测可按用例覆写
        ReflectionTestUtils.setField(rateLimitFilter, "redisAvailable", true);

        request = new MockHttpServletRequest();
        response = new MockHttpServletResponse();
        filterChain = mock(FilterChain.class);
    }

    @Nested
    @DisplayName("getClientIp 用例 (SEC-MEDIUM: X-Forwarded-For 首位 IP)")
    class GetClientIpTests {

        @Test
        @DisplayName("trustProxyHeaders=false 时应忽略 X-Forwarded-For，使用 RemoteAddr")
        void getClientIp_whenNotTrustingProxyHeaders_shouldUseRemoteAddr() {
            ReflectionTestUtils.setField(rateLimitFilter, "trustProxyHeaders", false);
            request.setRemoteAddr("192.168.1.100");
            request.addHeader("X-Forwarded-For", "203.0.113.5");

            String ip = ReflectionTestUtils.invokeMethod(rateLimitFilter, "getClientIp", request);

            assertEquals("192.168.1.100", ip);
        }

        @Test
        @DisplayName("trustProxyHeaders=true 且无 X-Forwarded-For 头应回退到 RemoteAddr")
        void getClientIp_withTrustProxyButNoHeader_shouldFallbackToRemoteAddr() {
            ReflectionTestUtils.setField(rateLimitFilter, "trustProxyHeaders", true);
            request.setRemoteAddr("10.0.0.1");

            String ip = ReflectionTestUtils.invokeMethod(rateLimitFilter, "getClientIp", request);

            assertEquals("10.0.0.1", ip);
        }

        @Test
        @DisplayName("trustProxyHeaders=true 且 X-Forwarded-For 为 'unknown' 应回退到 RemoteAddr")
        void getClientIp_withUnknownHeader_shouldFallbackToRemoteAddr() {
            ReflectionTestUtils.setField(rateLimitFilter, "trustProxyHeaders", true);
            request.setRemoteAddr("10.0.0.1");
            request.addHeader("X-Forwarded-For", "unknown");

            String ip = ReflectionTestUtils.invokeMethod(rateLimitFilter, "getClientIp", request);

            assertEquals("10.0.0.1", ip);
        }

        @Test
        @DisplayName("trustProxyHeaders=true 且 X-Forwarded-For 为空字符串应回退到 RemoteAddr")
        void getClientIp_withEmptyHeader_shouldFallbackToRemoteAddr() {
            ReflectionTestUtils.setField(rateLimitFilter, "trustProxyHeaders", true);
            request.setRemoteAddr("10.0.0.1");
            request.addHeader("X-Forwarded-For", "");

            String ip = ReflectionTestUtils.invokeMethod(rateLimitFilter, "getClientIp", request);

            assertEquals("10.0.0.1", ip);
        }

        @Test
        @DisplayName("trustProxyHeaders=true 且单 IP 头应直接返回该 IP")
        void getClientIp_withSingleIpHeader_shouldReturnThatIp() {
            ReflectionTestUtils.setField(rateLimitFilter, "trustProxyHeaders", true);
            request.setRemoteAddr("10.0.0.1");
            request.addHeader("X-Forwarded-For", "203.0.113.5");

            String ip = ReflectionTestUtils.invokeMethod(rateLimitFilter, "getClientIp", request);

            assertEquals("203.0.113.5", ip);
        }

        /**
         * 关键回归用例 — 验证 SEC-MEDIUM 修复： getClientIp 必须取 X-Forwarded-For 链首位
         * （即真实客户端 IP），而非修复前的末位（代理 IP）。
         *
         * <p>场景：请求经过多层代理转发 X-Forwarded-For: client, proxy1, proxy2。
         * 限流必须基于 client IP，否则同一代理后的大量请求会绕过限流。</p>
         */
        @Test
        @DisplayName("trustProxyHeaders=true 且 X-Forwarded-For 含多 IP 应取首位 (SEC-MEDIUM 修复)")
        void getClientIp_withMultipleForwardedIps_shouldReturnFirstIp() {
            ReflectionTestUtils.setField(rateLimitFilter, "trustProxyHeaders", true);
            request.setRemoteAddr("10.0.0.1");
            // 模拟经过多层代理: client(203.0.113.5), proxy1(10.0.0.2), proxy2(10.0.0.3)
            request.addHeader("X-Forwarded-For", "203.0.113.5, 10.0.0.2, 10.0.0.3");

            String ip = ReflectionTestUtils.invokeMethod(rateLimitFilter, "getClientIp", request);

            // 修复前取 ips[ips.length-1]=10.0.0.3 (代理 IP)，限流可被绕过
            assertEquals("203.0.113.5", ip,
                    "必须取 X-Forwarded-For 链首位真实客户端 IP，而非末位代理 IP");
        }

        @Test
        @DisplayName("X-Forwarded-For 首位 IP 含多余空格应被 trim")
        void getClientIp_shouldTrimWhitespaceAroundFirstIp() {
            ReflectionTestUtils.setField(rateLimitFilter, "trustProxyHeaders", true);
            request.setRemoteAddr("10.0.0.1");
            request.addHeader("X-Forwarded-For", "  203.0.113.5  , 10.0.0.2");

            String ip = ReflectionTestUtils.invokeMethod(rateLimitFilter, "getClientIp", request);

            assertEquals("203.0.113.5", ip);
        }
    }

    /**
     * 信号量泄漏修复的关键测试 — FIXED: CONCURRENCY-MEDIUM
     *
     * <p>原代码在 checkLoginRateLimit / checkRegisterRateLimit / checkHeavyPathRateLimit /
     * checkGeneralRateLimit 的多个 catch 块中都各自调用 localRateLimiter.release()，
     * 但 doFilterInternal 又使用 localPermits[0] 在 finally 中统一释放，
     * 导致重复释放或路径遗漏。修复方案：移除 catch 中的 release 调用，
     * 全部依赖 finally 块的 localPermits[0] 释放。</p>
     */
    @Nested
    @DisplayName("信号量释放用例 (CONCURRENCY-MEDIUM: finally 块统一释放)")
    class SemaphoreReleaseTests {

        @Test
        @DisplayName("enabled=false 时不应触碰信号量")
        void doFilter_whenDisabled_shouldNotTouchSemaphore() throws Exception {
            ReflectionTestUtils.setField(rateLimitFilter, "enabled", false);
            Semaphore sem = (Semaphore) ReflectionTestUtils.getField(rateLimitFilter, "localRateLimiter");
            int before = sem.availablePermits();

            rateLimitFilter.doFilter(request, response, filterChain);

            assertEquals(before, sem.availablePermits(), "禁用限流时信号量不应变化");
            verify(filterChain).doFilter(any(), any());
        }

        @Test
        @DisplayName("Redis 正常时不应获取本地信号量")
        void doFilter_whenRedisHealthy_shouldNotAcquireLocalSemaphore() throws Exception {
            // Redis 滑动窗口返回未超限 (count=1, limit=60)
            when(redisTemplate.execute(any(), any(), any(), any(), any()))
                    .thenReturn(List.of(1L, 60));
            Semaphore sem = (Semaphore) ReflectionTestUtils.getField(rateLimitFilter, "localRateLimiter");
            int before = sem.availablePermits();

            request.setRequestURI("/api/v1/books");
            rateLimitFilter.doFilter(request, response, filterChain);

            assertEquals(before, sem.availablePermits(),
                    "Redis 正常时不应消耗本地信号量");
            verify(filterChain).doFilter(any(), any());
        }

        @Test
        @DisplayName("Redis 异常时本地限流降级后应在 finally 释放信号量（无泄漏）")
        void doFilter_whenRedisThrows_shouldReleaseSemaphoreInFinally() throws Exception {
            // 模拟 Redis 抛异常触发本地限流降级
            when(redisTemplate.execute(any(), any(), any(), any(), any()))
                    .thenThrow(new RuntimeException("Redis connection refused"));
            Semaphore sem = (Semaphore) ReflectionTestUtils.getField(rateLimitFilter, "localRateLimiter");
            int initialPermits = sem.availablePermits();

            request.setRequestURI("/api/v1/books");

            // 连续触发 20 次降级请求
            for (int i = 0; i < 20; i++) {
                MockHttpServletRequest req = new MockHttpServletRequest();
                req.setRequestURI("/api/v1/books");
                req.setRemoteAddr("192.168.0." + (i % 256));
                MockHttpServletResponse resp = new MockHttpServletResponse();
                rateLimitFilter.doFilter(req, resp, mock(FilterChain.class));
            }

            // 关键断言：信号量不应泄漏。20 次降级请求每次 acquire+release，最终 permits 必须回到初始值。
            assertEquals(initialPermits, sem.availablePermits(),
                    "Redis 异常触发的本地限流降级必须在 finally 块释放信号量，不应泄漏");
        }

        @Test
        @DisplayName("Redis 异常触发限流降级响应 429 后仍应释放信号量")
        void doFilter_whenLocalLimitExhausted_shouldStillReleaseSemaphore() throws Exception {
            // 模拟 Redis 抛异常 + 本地信号量已耗尽
            when(redisTemplate.execute(any(), any(), any(), any(), any()))
                    .thenThrow(new RuntimeException("Redis down"));
            Semaphore sem = (Semaphore) ReflectionTestUtils.getField(rateLimitFilter, "localRateLimiter");
            // 把信号量耗尽到 0
            int acquired = sem.availablePermits();
            sem.acquireUninterruptibly(acquired);
            assertEquals(0, sem.availablePermits());

            request.setRequestURI("/api/v1/books");
            request.setRemoteAddr("192.168.0.1");

            // 信号量耗尽时，限流降级会抛 RateLimitedException (RuntimeException 子类) 并设置 429
            assertThrows(RuntimeException.class,
                    () -> rateLimitFilter.doFilter(request, response, filterChain));

            assertEquals(429, response.getStatus(), "信号量耗尽时应返回 429");
            // 关键：被拒请求未获取任何 permit，finally 块无需释放，semaphore 仍为 0（无泄漏）
            assertEquals(0, sem.availablePermits(),
                    "信号量已耗尽时被拒请求不应进一步影响信号量计数");
            verify(filterChain, never()).doFilter(any(), any());
            // 恢复信号量到初始值，避免影响后续测试
            sem.release(acquired);
        }
    }

    @Nested
    @DisplayName("shouldNotFilter 用例")
    class ShouldNotFilterTests {

        @Test
        @DisplayName("actuator/health 路径应跳过限流")
        void shouldNotFilter_actuatorHealth_shouldReturnTrue() {
            request.setRequestURI("/actuator/health");

            assertTrue(rateLimitFilter.shouldNotFilter(request));
        }

        @Test
        @DisplayName("普通业务路径不应跳过限流")
        void shouldNotFilter_businessPath_shouldReturnFalse() {
            request.setRequestURI("/api/v1/books");

            assertFalse(rateLimitFilter.shouldNotFilter(request));
        }
    }
}
