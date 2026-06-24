package com.library.system.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.library.system.base.BaseTest;
import com.library.system.security.SecurityAuditLogger;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * RateLimitFilter.getClientIp 解析逻辑测试
 *
 * 覆盖缺口: MEDIUM-4 修复了 X-Forwarded-For 解析顺序错误——
 * 原实现取最后一个 IP（最接近服务器的代理 IP），导致限流基于内网代理而非真实客户端，
 * 且可被伪造请求头绕过。修复后取第一个 IP（真实客户端）。
 * 该方法是登录/注册/通用限流的客户端标识来源，属安全关键解析逻辑，此前无测试覆盖。
 *
 * getClientIp 为 private 方法且为纯解析逻辑，无其他测试切面，
 * 故通过反射直接验证其行为，确保修复不被回归。
 */
@DisplayName("RateLimitFilter getClientIp 解析测试")
class RateLimitFilterClientIpTest extends BaseTest {

    private RateLimitFilter filter;
    private Method getClientIpMethod;
    private Field trustProxyHeadersField;

    @BeforeEach
    void setUpFilter() throws Exception {
        filter = new RateLimitFilter(
                mock(StringRedisTemplate.class),
                mock(ObjectMapper.class),
                mock(SecurityAuditLogger.class));

        getClientIpMethod = RateLimitFilter.class.getDeclaredMethod("getClientIp", HttpServletRequest.class);
        getClientIpMethod.setAccessible(true);

        trustProxyHeadersField = RateLimitFilter.class.getDeclaredField("trustProxyHeaders");
        trustProxyHeadersField.setAccessible(true);
    }

    private String invoke(HttpServletRequest request) throws Exception {
        return (String) getClientIpMethod.invoke(filter, request);
    }

    private void setTrustProxyHeaders(boolean value) throws IllegalAccessException {
        trustProxyHeadersField.setBoolean(filter, value);
    }

    private HttpServletRequest requestWith(String remoteAddr, String xForwardedFor) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        // 使用 lenient：getClientIp 在不同分支下只会调用其一，避免严格模式下的 UnnecessaryStubbing
        lenient().when(request.getRemoteAddr()).thenReturn(remoteAddr);
        lenient().when(request.getHeader("X-Forwarded-For")).thenReturn(xForwardedFor);
        return request;
    }

    @Nested
    @DisplayName("不信任代理头 (trustProxyHeaders=false)")
    class NoProxyTrustTests {

        @Test
        @DisplayName("应直接返回 remoteAddr，忽略 X-Forwarded-For")
        void shouldReturnRemoteAddrIgnoringForwardedHeader() throws Exception {
            setTrustProxyHeaders(false);

            HttpServletRequest request = requestWith("10.0.0.1", "203.0.113.5");

            assertEquals("10.0.0.1", invoke(request));
        }
    }

    @Nested
    @DisplayName("信任代理头 (trustProxyHeaders=true)")
    class ProxyTrustTests {

        @BeforeEach
        void trustProxy() throws IllegalAccessException {
            setTrustProxyHeaders(true);
        }

        @Test
        @DisplayName("多级代理 - 应取第一个 IP（真实客户端），而非最后一个代理 IP")
        void withMultipleForwardedIps_shouldReturnFirstClientIp() throws Exception {
            // X-Forwarded-For 格式: client, proxy1, proxy2
            // 修复前取最后一位（代理 IP），修复后取第一位（真实客户端）
            HttpServletRequest request = requestWith("10.0.0.99",
                    "203.0.113.5, 10.0.0.1, 10.0.0.2");

            String ip = invoke(request);

            assertEquals("203.0.113.5", ip,
                    "应取第一个 IP（真实客户端），取最后一个会导致限流基于代理 IP 而失效");
        }

        @Test
        @DisplayName("单个 IP - 应原样返回")
        void withSingleForwardedIp_shouldReturnIt() throws Exception {
            HttpServletRequest request = requestWith("10.0.0.1", "203.0.113.5");

            assertEquals("203.0.113.5", invoke(request));
        }

        @Test
        @DisplayName("带空格的多 IP - 应正确 trim 第一个 IP")
        void withSpacedForwardedIps_shouldTrimFirstIp() throws Exception {
            HttpServletRequest request = requestWith("10.0.0.1", "  203.0.113.5  ,  10.0.0.2");

            assertEquals("203.0.113.5", invoke(request));
        }

        @Test
        @DisplayName("header 为 unknown - 应回退到 remoteAddr")
        void withUnknownHeader_shouldFallbackToRemoteAddr() throws Exception {
            HttpServletRequest request = requestWith("10.0.0.1", "unknown");

            assertEquals("10.0.0.1", invoke(request));
        }

        @Test
        @DisplayName("header 缺失 - 应回退到 remoteAddr")
        void withMissingHeader_shouldFallbackToRemoteAddr() throws Exception {
            HttpServletRequest request = mock(HttpServletRequest.class);
            when(request.getRemoteAddr()).thenReturn("10.0.0.1");
            when(request.getHeader("X-Forwarded-For")).thenReturn(null);

            assertEquals("10.0.0.1", invoke(request));
        }

        @Test
        @DisplayName("header 为空字符串 - 应回退到 remoteAddr")
        void withEmptyHeader_shouldFallbackToRemoteAddr() throws Exception {
            HttpServletRequest request = requestWith("10.0.0.1", "");

            assertEquals("10.0.0.1", invoke(request));
        }
    }
}
