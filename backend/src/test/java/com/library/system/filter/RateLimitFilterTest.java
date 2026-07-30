package com.library.system.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.library.system.security.SecurityAuditLogger;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Semaphore;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * RateLimitFilter 单元测试
 *
 * 重点验证 Batch3-Medium 两项修复:
 * 1. #10: login/register 降级路径提前释放 Semaphore — 修复为在 finally 块统一释放 localPermits
 * 2. #11: getClientIp() 取 X-Forwarded-For 链末尾IP — 修复为取首个IP(真实客户端)
 *
 * 这两项修复对系统可用性(信号量泄漏导致请求被拒)和安全性(限流绕过)至关重要。
 */
@DisplayName("RateLimitFilter 限流过滤器测试")
@ExtendWith(MockitoExtension.class)
class RateLimitFilterTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private SecurityAuditLogger securityAuditLogger;

    @Mock
    private HttpServletRequest request;

    @Mock
    private HttpServletResponse response;

    @Mock
    private FilterChain filterChain;

    private RateLimitFilter filter;

    @BeforeEach
    void setUp() throws Exception {
        filter = new RateLimitFilter(redisTemplate, new ObjectMapper(), securityAuditLogger);

        // 通过反射设置必要的私有字段
        ReflectionTestUtils.setField(filter, "enabled", true);
        ReflectionTestUtils.setField(filter, "defaultLimit", 60);
        ReflectionTestUtils.setField(filter, "windowSize", 60);
        ReflectionTestUtils.setField(filter, "rateLimitPrefix", "rate:");
        ReflectionTestUtils.setField(filter, "loginLimit", 5);
        ReflectionTestUtils.setField(filter, "registerLimit", 3);
        ReflectionTestUtils.setField(filter, "heavyLimit", 10);
        ReflectionTestUtils.setField(filter, "heavyWindowSeconds", 600);

        // 通用 request/response mock
        lenient().when(request.getContextPath()).thenReturn("/api/v1");
        lenient().when(request.getAttribute("userId")).thenReturn(null);
        lenient().when(response.getWriter()).thenReturn(
                new PrintWriter(new StringWriter()));
    }

    /**
     * 获取过滤器内部的信号量(通过反射)
     */
    private Semaphore getSemaphore() {
        return (Semaphore) ReflectionTestUtils.getField(filter, "localRateLimiter");
    }

    /**
     * 配置 login 请求路径
     */
    private void mockLoginPath() {
        when(request.getRequestURI()).thenReturn("/api/v1/auth/login");
    }

    @Nested
    @DisplayName("信号量释放正确性 — Batch3-Medium #10: 修复提前释放 Semaphore")
    class SemaphoreReleaseTests {

        @Test
        @DisplayName("Redis不可用时 - 请求处理期间信号量被持有，请求完成后释放")
        void doFilterInternal_redisUnavailable_permitsHeldDuringRequestAndReleasedAfter() throws Exception {
            mockLoginPath();
            when(request.getRemoteAddr()).thenReturn("192.168.1.100");
            // Redis 始终抛异常，触发本地降级限流(需获取信号量)
            when(redisTemplate.execute(any(RedisScript.class), anyList(), any()))
                    .thenThrow(new RuntimeException("Redis unavailable"));

            Semaphore semaphore = getSemaphore();
            int initialPermits = semaphore.availablePermits();
            assertEquals(100, initialPermits);

            // 在 filterChain.doFilter 执行期间验证信号量被持有(permits < 100)
            doAnswer(inv -> {
                int permitsDuringRequest = semaphore.availablePermits();
                assertTrue(permitsDuringRequest < initialPermits,
                        "请求处理期间信号量应被持有(可用数应小于初始值)，实际: "
                                + permitsDuringRequest + "，初始: " + initialPermits);
                return null;
            }).when(filterChain).doFilter(any(), any());

            filter.doFilterInternal(request, response, filterChain);

            // 请求完成后所有信号量应已释放
            assertEquals(initialPermits, semaphore.availablePermits(),
                    "请求完成后所有信号量应已释放(finally块统一释放)，实际可用: "
                            + semaphore.availablePermits());
            verify(filterChain).doFilter(any(), any());
        }

        @Test
        @DisplayName("Redis不可用时 - 150次连续请求不应耗尽信号量(无泄漏)")
        void doFilterInternal_redisUnavailable_manyRequests_shouldNotExhaustSemaphore() throws Exception {
            mockLoginPath();
            when(request.getRemoteAddr()).thenReturn("192.168.1.100");
            when(redisTemplate.execute(any(RedisScript.class), anyList(), any()))
                    .thenThrow(new RuntimeException("Redis unavailable"));

            Semaphore semaphore = getSemaphore();
            int requestCount = 150; // 远超信号量容量(100)

            for (int i = 0; i < requestCount; i++) {
                filter.doFilterInternal(request, response, filterChain);
            }

            // 所有请求都应通过 filterChain.doFilter
            verify(filterChain, times(requestCount)).doFilter(any(), any());
            // 信号量应全部释放回初始值
            assertEquals(100, semaphore.availablePermits(),
                    "150次请求后信号量应全部释放，无泄漏。实际可用: "
                            + semaphore.availablePermits());

            // 不应有 429 响应(信号量耗尽才会返回429)
            verify(response, never()).setStatus(429);
        }

        @Test
        @DisplayName("Redis不可用时 - filterChain.doFilter抛异常时信号量仍应释放")
        void doFilterInternal_filterChainThrows_permitsStillReleased() throws Exception {
            mockLoginPath();
            when(request.getRemoteAddr()).thenReturn("192.168.1.100");
            when(redisTemplate.execute(any(RedisScript.class), anyList(), any()))
                    .thenThrow(new RuntimeException("Redis unavailable"));
            // 下游处理抛异常
            doThrow(new RuntimeException("downstream error"))
                    .when(filterChain).doFilter(any(), any());

            Semaphore semaphore = getSemaphore();
            int initialPermits = semaphore.availablePermits();

            // 即使下游抛异常，doFilterInternal 也会抛出，但 finally 块应释放信号量
            assertThrows(RuntimeException.class,
                    () -> filter.doFilterInternal(request, response, filterChain));

            assertEquals(initialPermits, semaphore.availablePermits(),
                    "即使下游抛异常，finally块仍应释放信号量，实际可用: "
                            + semaphore.availablePermits());
        }
    }

    @Nested
    @DisplayName("客户端IP解析 — Batch3-Medium #11: 修复 X-Forwarded-For 取末尾IP问题")
    class ClientIpResolutionTests {

        /**
         * 辅助方法：执行 login 请求并捕获第一次 execute 调用传入的 Redis key。
         * checkLoginRateLimit 使用 LOGIN_RATE_PREFIX + getClientIp(request) 作为 key，
         * 因此 key 中包含的 IP 即为 getClientIp 的解析结果。
         *
         * 注：execute 实际调用有 5 个参数(2 固定 + 3 varargs)，verify 需用 5 个匹配器。
         */
        @SuppressWarnings("unchecked")
        private String captureLoginRateLimitKey() throws Exception {
            filter.doFilterInternal(request, response, filterChain);

            ArgumentCaptor<List<String>> keysCaptor = ArgumentCaptor.forClass(List.class);
            // 5 个匹配器对应 execute(script, keys, arg1, arg2, arg3)
            verify(redisTemplate, atLeastOnce())
                    .execute(any(), keysCaptor.capture(), any(), any(), any());
            // 第一次 execute 调用来自 checkLoginRateLimit，其 key 为 "login_rate:<ip>"
            return keysCaptor.getAllValues().get(0).get(0);
        }

        @Test
        @DisplayName("trustProxyHeaders=true - X-Forwarded-For含多IP时应取首个IP(真实客户端)")
        void getClientIp_withMultipleForwardedIps_shouldUseFirstIp() throws Exception {
            ReflectionTestUtils.setField(filter, "trustProxyHeaders", true);
            mockLoginPath();

            // X-Forwarded-For: 客户端IP, 代理1, 代理2
            // 修复前取 ips[ips.length-1] = 10.0.0.2(代理，错误)，修复后取 ips[0] = 203.0.113.5(客户端，正确)
            when(request.getHeader("X-Forwarded-For")).thenReturn("203.0.113.5, 10.0.0.1, 10.0.0.2");
            // lenient: trustProxyHeaders=true 且 X-Forwarded-For 有效时不会调用 getRemoteAddr
            lenient().when(request.getRemoteAddr()).thenReturn("10.0.0.2");

            String loginKey = captureLoginRateLimitKey();

            assertTrue(loginKey.contains("203.0.113.5"),
                    "限流 key 应包含 X-Forwarded-For 首个IP(真实客户端)，实际 key: " + loginKey);
            assertFalse(loginKey.contains("10.0.0.2"),
                    "限流 key 不应包含末尾代理IP，实际 key: " + loginKey);
        }

        @Test
        @DisplayName("trustProxyHeaders=true - X-Forwarded-For含多IP时不应取末尾IP(代理)")
        void getClientIp_withMultipleForwardedIps_shouldNotUseLastIp() throws Exception {
            ReflectionTestUtils.setField(filter, "trustProxyHeaders", true);
            mockLoginPath();

            when(request.getHeader("X-Forwarded-For")).thenReturn("203.0.113.5, 10.0.0.1");
            lenient().when(request.getRemoteAddr()).thenReturn("10.0.0.1");

            String loginKey = captureLoginRateLimitKey();

            assertNotEquals("login_rate:10.0.0.1", loginKey,
                    "不应使用末尾代理IP作为限流标识，实际 key: " + loginKey);
        }

        @Test
        @DisplayName("trustProxyHeaders=false - 应使用 RemoteAddr 而非 X-Forwarded-For")
        void getClientIp_trustProxyHeadersFalse_shouldUseRemoteAddr() throws Exception {
            ReflectionTestUtils.setField(filter, "trustProxyHeaders", false);
            mockLoginPath();

            // 即使有 X-Forwarded-For 头，trustProxyHeaders=false 时应忽略它
            lenient().when(request.getHeader("X-Forwarded-For")).thenReturn("203.0.113.5, 10.0.0.1");
            when(request.getRemoteAddr()).thenReturn("192.168.1.100");

            String loginKey = captureLoginRateLimitKey();

            assertEquals("login_rate:192.168.1.100", loginKey,
                    "trustProxyHeaders=false 时应使用 RemoteAddr，实际 key: " + loginKey);
        }

        @Test
        @DisplayName("trustProxyHeaders=true - X-Forwarded-For 单个IP时应直接使用")
        void getClientIp_withSingleForwardedIp_shouldUseIt() throws Exception {
            ReflectionTestUtils.setField(filter, "trustProxyHeaders", true);
            mockLoginPath();

            when(request.getHeader("X-Forwarded-For")).thenReturn("198.51.100.10");
            lenient().when(request.getRemoteAddr()).thenReturn("10.0.0.1");

            String loginKey = captureLoginRateLimitKey();

            assertEquals("login_rate:198.51.100.10", loginKey,
                    "单个 X-Forwarded-For IP 应直接使用，实际 key: " + loginKey);
        }
    }
}
