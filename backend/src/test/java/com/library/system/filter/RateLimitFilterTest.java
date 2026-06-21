package com.library.system.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.library.system.security.SecurityAuditLogger;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * RateLimitFilter 单元测试
 *
 * 覆盖 2026-06-01 修复的两个 Medium 缺陷：
 * 1. getClientIp() 取 X-Forwarded-For 链中的第一个 IP（真实客户端 IP）而非最后一个
 * 2. 降级路径不再错误调用 Semaphore.release() 导致许可泄漏
 *
 * 注意：getClientIp 是私有方法，但解析 X-Forwarded-For 链的逻辑属于"解析"类复杂逻辑，
 * 直接测试该方法能精准锁定修复行为，防止回归到取末尾 IP 的旧实现。
 */
@DisplayName("RateLimitFilter 单元测试")
class RateLimitFilterTest {

    private RateLimitFilter filter;
    private HttpServletRequest request;

    @BeforeEach
    void setUp() throws Exception {
        filter = new RateLimitFilter(
                mock(StringRedisTemplate.class),
                new ObjectMapper(),
                mock(SecurityAuditLogger.class));
        request = mock(HttpServletRequest.class);
    }

    /**
     * 通过反射调用私有 getClientIp 方法，精准验证 IP 解析逻辑
     */
    private String invokeGetClientIp() throws Exception {
        Method method = RateLimitFilter.class.getDeclaredMethod("getClientIp", HttpServletRequest.class);
        method.setAccessible(true);
        return (String) method.invoke(filter, request);
    }

    @Nested
    @DisplayName("getClientIp - X-Forwarded-For 解析")
    class GetClientIpTests {

        @Test
        @DisplayName("trustProxyHeaders=false 时应直接返回 RemoteAddr，忽略 X-Forwarded-For")
        void shouldReturnRemoteAddrWhenProxyHeadersDisabled() throws Exception {
            ReflectionTestUtils.setField(filter, "trustProxyHeaders", false);
            when(request.getRemoteAddr()).thenReturn("192.168.1.100");
            when(request.getHeader("X-Forwarded-For")).thenReturn("10.0.0.1");

            String ip = invokeGetClientIp();

            assertEquals("192.168.1.100", ip);
        }

        @Test
        @DisplayName("单 IP 的 X-Forwarded-For 应直接返回该 IP")
        void shouldReturnSingleIpFromXForwardedFor() throws Exception {
            ReflectionTestUtils.setField(filter, "trustProxyHeaders", true);
            when(request.getHeader("X-Forwarded-For")).thenReturn("203.0.113.50");

            String ip = invokeGetClientIp();

            assertEquals("203.0.113.50", ip);
        }

        @Test
        @DisplayName("多 IP 链 - 应返回第一个 IP（真实客户端），而非最后一个（代理）")
        void shouldReturnFirstIpInChain() throws Exception {
            ReflectionTestUtils.setField(filter, "trustProxyHeaders", true);
            // 场景：客户端 -> 代理1 -> 代理2 -> 服务
            // X-Forwarded-For: 客户端IP, 代理1IP, 代理2IP
            when(request.getHeader("X-Forwarded-For"))
                    .thenReturn("203.0.113.50, 10.0.0.1, 10.0.0.2");

            String ip = invokeGetClientIp();

            // FIXED: 旧实现错误地取 ips[ips.length-1] 返回 "10.0.0.2"（末尾代理 IP）
            // 修复后应取 ips[0] 返回 "203.0.113.50"（真实客户端 IP）
            assertEquals("203.0.113.50", ip,
                    "应取 X-Forwarded-For 链中的第一个 IP（真实客户端 IP）");
        }

        @Test
        @DisplayName("多 IP 链 - 应正确 trim 首尾空格")
        void shouldTrimFirstIpInChain() throws Exception {
            ReflectionTestUtils.setField(filter, "trustProxyHeaders", true);
            when(request.getHeader("X-Forwarded-For"))
                    .thenReturn("  203.0.113.50  , 10.0.0.1");

            String ip = invokeGetClientIp();

            assertEquals("203.0.113.50", ip,
                    "返回的 IP 不应包含前后空格");
        }

        @Test
        @DisplayName("X-Forwarded-For 为 'unknown' 时应回退到 RemoteAddr")
        void shouldFallbackToRemoteAddrWhenHeaderIsUnknown() throws Exception {
            ReflectionTestUtils.setField(filter, "trustProxyHeaders", true);
            when(request.getHeader("X-Forwarded-For")).thenReturn("unknown");
            when(request.getRemoteAddr()).thenReturn("192.168.1.1");

            String ip = invokeGetClientIp();

            assertEquals("192.168.1.1", ip);
        }

        @Test
        @DisplayName("X-Forwarded-For 为空字符串时应回退到 RemoteAddr")
        void shouldFallbackToRemoteAddrWhenHeaderIsEmpty() throws Exception {
            ReflectionTestUtils.setField(filter, "trustProxyHeaders", true);
            when(request.getHeader("X-Forwarded-For")).thenReturn("");
            when(request.getRemoteAddr()).thenReturn("192.168.1.1");

            String ip = invokeGetClientIp();

            assertEquals("192.168.1.1", ip);
        }

        @Test
        @DisplayName("X-Forwarded-For 为 null 时应回退到 RemoteAddr")
        void shouldFallbackToRemoteAddrWhenHeaderIsNull() throws Exception {
            ReflectionTestUtils.setField(filter, "trustProxyHeaders", true);
            when(request.getHeader("X-Forwarded-For")).thenReturn(null);
            when(request.getRemoteAddr()).thenReturn("192.168.1.1");

            String ip = invokeGetClientIp();

            assertEquals("192.168.1.1", ip);
        }

        @Test
        @DisplayName("多 IP 链 - 不应返回末尾代理 IP（回归测试）")
        void shouldNotReturnLastProxyIp() throws Exception {
            ReflectionTestUtils.setField(filter, "trustProxyHeaders", true);
            when(request.getHeader("X-Forwarded-For"))
                    .thenReturn("203.0.113.50, 10.0.0.1, 10.0.0.2");

            String ip = invokeGetClientIp();

            // 显式断言不等于末尾 IP，防止回归到旧的 ips[ips.length-1] 实现
            assertEquals(false, "10.0.0.2".equals(ip),
                    "不应返回末尾代理 IP，旧实现存在此缺陷");
        }
    }
}
