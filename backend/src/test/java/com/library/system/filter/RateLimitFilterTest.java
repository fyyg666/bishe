package com.library.system.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.library.system.base.BaseTest;
import com.library.system.security.SecurityAuditLogger;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.concurrent.Semaphore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * RateLimitFilter 单元测试
 *
 * 覆盖 2026-06-01 Medium 修复的两个高风险缺陷：
 * 1. getClientIp() 从 X-Forwarded-For 链中取【首个】真实客户端 IP（旧实现错误取末尾代理 IP，
 *    导致限流按代理聚合、攻击者可绕过）。属"涉及解析的复杂逻辑"。
 * 2. 信号量释放移至 finally 块统一管理（旧实现在降级 catch 内错误 release，未 acquire 先 release，
 *    导致许可超发、限流失效）。属"涉及并发的复杂逻辑"。
 *
 * 该过滤器是全局限流入口，下游使用广泛，两个缺陷都会让限流形同虚设，故为高优先级回归缺口。
 */
@DisplayName("RateLimitFilter 限流过滤器测试")
class RateLimitFilterTest extends BaseTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private SecurityAuditLogger securityAuditLogger;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private RateLimitFilter filter;

    @BeforeEach
    void setUp() {
        filter = new RateLimitFilter(redisTemplate, objectMapper, securityAuditLogger);
        ReflectionTestUtils.setField(filter, "enabled", true);
        ReflectionTestUtils.setField(filter, "trustProxyHeaders", false);
        ReflectionTestUtils.setField(filter, "defaultLimit", 60);
        ReflectionTestUtils.setField(filter, "windowSize", 60);
        ReflectionTestUtils.setField(filter, "rateLimitPrefix", "rate:");
        ReflectionTestUtils.setField(filter, "loginLimit", 5);
        ReflectionTestUtils.setField(filter, "registerLimit", 3);
        ReflectionTestUtils.setField(filter, "heavyLimit", 10);
        ReflectionTestUtils.setField(filter, "heavyWindowSeconds", 600);
        ReflectionTestUtils.setField(filter, "redisAvailable", true);
    }

    /** 反射调用私有 getClientIp —— 该方法是限流 key 的来源，IP 解析正确性是限流生效的前提 */
    private String invokeGetClientIp(HttpServletRequest request) throws Exception {
        Method m = RateLimitFilter.class.getDeclaredMethod("getClientIp", HttpServletRequest.class);
        m.setAccessible(true);
        return (String) m.invoke(filter, request);
    }

    private Semaphore getSemaphore() {
        return (Semaphore) ReflectionTestUtils.getField(filter, "localRateLimiter");
    }

    private boolean readRedisAvailable() {
        return (boolean) ReflectionTestUtils.getField(filter, "redisAvailable");
    }

    @Nested
    @DisplayName("getClientIp X-Forwarded-For 解析 — 覆盖 Medium 修复（取首个真实客户端 IP）")
    class GetClientIpTests {

        @Test
        @DisplayName("trustProxyHeaders=false 时应忽略 X-Forwarded-For，返回 RemoteAddr")
        void getClientIp_whenProxyHeadersNotTrusted_shouldReturnRemoteAddr() throws Exception {
            ReflectionTestUtils.setField(filter, "trustProxyHeaders", false);
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/books");
            request.setRemoteAddr("192.168.1.1");
            request.addHeader("X-Forwarded-For", "10.0.0.1");

            assertEquals("192.168.1.1", invokeGetClientIp(request));
        }

        @Test
        @DisplayName("trustProxyHeaders=true 且无 X-Forwarded-For 时返回 RemoteAddr")
        void getClientIp_whenNoForwardedHeader_shouldReturnRemoteAddr() throws Exception {
            ReflectionTestUtils.setField(filter, "trustProxyHeaders", true);
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/books");
            request.setRemoteAddr("192.168.1.1");

            assertEquals("192.168.1.1", invokeGetClientIp(request));
        }

        @Test
        @DisplayName("单 IP 的 X-Forwarded-For 应返回该 IP")
        void getClientIp_singleIp_shouldReturnIt() throws Exception {
            ReflectionTestUtils.setField(filter, "trustProxyHeaders", true);
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/books");
            request.setRemoteAddr("192.168.1.1");
            request.addHeader("X-Forwarded-For", "10.0.0.1");

            assertEquals("10.0.0.1", invokeGetClientIp(request));
        }

        @Test
        @DisplayName("多 IP 链的 X-Forwarded-For 应返回【首个】IP（真实客户端），而非末尾代理 IP")
        void getClientIp_multiIpChain_shouldReturnFirstIp() throws Exception {
            // 此用例直接守护 Medium 修复：旧实现错误地取 ips[ips.length-1]（末尾代理 IP），
            // 修复后取 ips[0]（首个真实客户端 IP），保证限流按真实客户端聚合，避免代理 IP 共享导致绕过。
            ReflectionTestUtils.setField(filter, "trustProxyHeaders", true);
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/books");
            request.setRemoteAddr("192.168.1.1");
            request.addHeader("X-Forwarded-For", "203.0.113.5, 10.0.0.1, 10.0.0.2");

            assertEquals("203.0.113.5", invokeGetClientIp(request),
                    "X-Forwarded-For 链应取首个 IP 作为真实客户端，修复前错误地取末尾代理 IP");
        }

        @Test
        @DisplayName("X-Forwarded-For 首段含空白时应 trim")
        void getClientIp_ipWithSpaces_shouldTrim() throws Exception {
            ReflectionTestUtils.setField(filter, "trustProxyHeaders", true);
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/books");
            request.setRemoteAddr("192.168.1.1");
            request.addHeader("X-Forwarded-For", " 203.0.113.5 , 10.0.0.1");

            assertEquals("203.0.113.5", invokeGetClientIp(request));
        }

        @Test
        @DisplayName("X-Forwarded-For 为 'unknown' 时应回退到 RemoteAddr")
        void getClientIp_unknownHeader_shouldFallbackToRemoteAddr() throws Exception {
            ReflectionTestUtils.setField(filter, "trustProxyHeaders", true);
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/books");
            request.setRemoteAddr("192.168.1.1");
            request.addHeader("X-Forwarded-For", "unknown");

            assertEquals("192.168.1.1", invokeGetClientIp(request));
        }
    }

    @Nested
    @DisplayName("信号量释放 — 覆盖 Medium 修复（finally 块统一释放，避免超发泄漏）")
    class SemaphoreReleaseTests {

        @Test
        @DisplayName("Redis 正常且未超限 —— 链路放行，不应获取/释放信号量（许可数不变）")
        void doFilter_whenRedisOkAndWithinLimit_shouldNotAcquirePermit() throws Exception {
            // Redis 返回 count=1, limit=60 → 未超限，正常放行，不进入降级路径
            // 注意：execute 第三参数为 Object... 变参，须用 any(Object[].class) 匹配整个变参数组，
            // 否则 Mockito 严格存根会抛 PotentialStubbingProblem 并被生产代码 catch 误判为 Redis 异常。
            when(redisTemplate.execute(any(), anyList(), any(Object[].class)))
                    .thenReturn(Arrays.asList(1L, 60));

            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/books/1");
            MockHttpServletResponse response = new MockHttpServletResponse();
            FilterChain chain = mock(FilterChain.class);

            Semaphore semaphore = getSemaphore();
            int permitsBefore = semaphore.availablePermits();

            filter.doFilter(request, response, chain);

            verify(chain).doFilter(request, response);
            assertEquals(permitsBefore, semaphore.availablePermits(),
                    "Redis 正常路径不应占用本地信号量");
            assertTrue(readRedisAvailable(), "Redis 正常时不应触发降级标志");
        }

        @Test
        @DisplayName("Redis 异常 —— 降级获取信号量并在 finally 释放，许可数最终恢复")
        void doFilter_whenRedisThrows_shouldAcquireAndReleaseInFinally() throws Exception {
            // Redis 抛异常 → 进入 catch 降级路径：tryAcquire 成功 → localPermits[0]=1 → finally 释放。
            // 修复前在 catch 内错误 release（与 finally 重复或未 acquire 先 release），导致许可超发。
            when(redisTemplate.execute(any(), anyList(), any(Object[].class)))
                    .thenThrow(new RuntimeException("redis down"));

            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/books/1");
            MockHttpServletResponse response = new MockHttpServletResponse();
            FilterChain chain = mock(FilterChain.class);

            Semaphore semaphore = getSemaphore();
            int permitsBefore = semaphore.availablePermits();

            filter.doFilter(request, response, chain);

            // 1) 链路放行（降级后仍处理请求）
            verify(chain).doFilter(request, response);
            // 2) 证明确实进入了 Redis 异常的 catch 降级路径（redisAvailable 被置 false）
            assertFalse(readRedisAvailable(),
                    "redisAvailable 置 false 证明进入了 Redis 异常 catch 块，即降级路径被执行");
            // 3) 许可数守恒：获取的信号量在 finally 块被释放
            assertEquals(permitsBefore, semaphore.availablePermits(),
                    "降级路径获取的信号量必须在 finally 释放，许可数应恢复到初始值");
        }

        @Test
        @DisplayName("多次 Redis 异常请求 —— 信号量许可数不应持续增长（证明无超发泄漏）")
        void doFilter_repeatedRedisFailures_shouldNotGrowPermits() throws Exception {
            // 此用例直接暴露修复前的超发缺陷：旧实现在每次降级时错误 release（未配对 acquire），
            // 导致许可数随请求次数增长，本地限流形同虚设。修复后许可数应恒定。
            when(redisTemplate.execute(any(), anyList(), any(Object[].class)))
                    .thenThrow(new RuntimeException("redis down"));

            Semaphore semaphore = getSemaphore();
            int permitsBefore = semaphore.availablePermits();

            for (int i = 0; i < 10; i++) {
                MockHttpServletRequest request = new MockHttpServletRequest("GET", "/books/1");
                MockHttpServletResponse response = new MockHttpServletResponse();
                FilterChain chain = mock(FilterChain.class);
                filter.doFilter(request, response, chain);
                verify(chain).doFilter(request, response);
            }

            assertEquals(permitsBefore, semaphore.availablePermits(),
                    "连续 10 次降级请求后许可数应保持不变，证明修复前 catch 内错误 release 导致的超发已被消除");
        }
    }

    @Nested
    @DisplayName("启用开关与放行路径")
    class EnabledAndBypassTests {

        @Test
        @DisplayName("enabled=false 时直接放行，不访问 Redis")
        void doFilter_whenDisabled_shouldBypassWithoutRedis() throws Exception {
            ReflectionTestUtils.setField(filter, "enabled", false);

            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/books/1");
            MockHttpServletResponse response = new MockHttpServletResponse();
            FilterChain chain = mock(FilterChain.class);

            filter.doFilter(request, response, chain);

            verify(chain).doFilter(request, response);
            verifyNoInteractions(redisTemplate);
        }

        @Test
        @DisplayName("actuator 健康检查路径应被 shouldNotFilter 跳过")
        void shouldNotFilter_actuatorPaths_shouldReturnTrue() {
            // shouldNotFilter 为 protected，测试类同包可访问
            assertTrue(filter.shouldNotFilter(new MockHttpServletRequest("GET", "/actuator/health")));
            assertTrue(filter.shouldNotFilter(new MockHttpServletRequest("GET", "/actuator/info")));
            assertTrue(filter.shouldNotFilter(new MockHttpServletRequest("GET", "/actuator/prometheus")));
        }

        @Test
        @DisplayName("业务路径不应被 shouldNotFilter 跳过")
        void shouldNotFilter_businessPath_shouldReturnFalse() {
            assertFalse(filter.shouldNotFilter(new MockHttpServletRequest("GET", "/api/v1/books")));
        }
    }
}
