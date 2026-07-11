package com.library.system.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.library.system.base.BaseTest;
import com.library.system.security.SecurityAuditLogger;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

/**
 * RateLimitFilter.getClientIp 单元测试
 *
 * 锁定 MEDIUM-4 修复：X-Forwarded-For 链应取【第一个】IP（真实客户端 IP），
 * 而非最后一个（代理 IP）。该返回值直接作为登录/注册/高消耗接口的限流键，
 * 一旦取错位置将使基于 IP 的限流形同虚设，属安全关键回归点。
 *
 * getClientIp 与 trustProxyHeaders 均为私有，这里通过反射直接驱动该纯解析
 * 逻辑，避免引入完整 Redis/Filter 链路带来的不确定性。
 */
@DisplayName("RateLimitFilter.getClientIp IP 解析测试 (MEDIUM-4)")
class RateLimitFilterTest extends BaseTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private SecurityAuditLogger securityAuditLogger;

    private RateLimitFilter filter;

    @BeforeEach
    void setUpFilter() {
        filter = new RateLimitFilter(redisTemplate, new ObjectMapper(), securityAuditLogger);
    }

    private String invokeGetClientIp(HttpServletRequest request, boolean trustProxy) {
        ReflectionTestUtils.setField(filter, "trustProxyHeaders", trustProxy);
        try {
            Method m = RateLimitFilter.class.getDeclaredMethod("getClientIp", HttpServletRequest.class);
            m.setAccessible(true);
            return (String) m.invoke(filter, request);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    @DisplayName("trustProxyHeaders=false 时应忽略 X-Forwarded-For，返回 RemoteAddr")
    void getClientIp_whenNotTrustingProxy_shouldReturnRemoteAddr() {
        HttpServletRequest req = org.mockito.Mockito.mock(HttpServletRequest.class);
        when(req.getRemoteAddr()).thenReturn("192.168.1.50");

        assertEquals("192.168.1.50", invokeGetClientIp(req, false));
    }

    @Test
    @DisplayName("X-Forwarded-For 单个 IP 应原样返回")
    void getClientIp_singleForwardedIp_shouldReturnIt() {
        HttpServletRequest req = org.mockito.Mockito.mock(HttpServletRequest.class);
        when(req.getHeader("X-Forwarded-For")).thenReturn("203.0.113.7");

        assertEquals("203.0.113.7", invokeGetClientIp(req, true));
    }

    /**
     * 核心回归用例：多级代理链 "client, proxy1, proxy2" 必须返回 client（第一个）。
     * 修复前取 ips[ips.length-1] 会返回最末端代理 IP，使限流基于内网 IP 而失效。
     */
    @Test
    @DisplayName("X-Forwarded-For 多级代理链应返回第一个 IP（真实客户端）")
    void getClientIp_multiProxyChain_shouldReturnFirstIp() {
        HttpServletRequest req = org.mockito.Mockito.mock(HttpServletRequest.class);
        when(req.getHeader("X-Forwarded-For")).thenReturn("203.0.113.7, 10.0.0.1, 10.0.0.2");

        String result = invokeGetClientIp(req, true);
        assertEquals("203.0.113.7", result,
                "必须取第一个 IP 作为真实客户端 IP，而非最后一个代理 IP");
    }

    @Test
    @DisplayName("X-Forwarded-For 含前后空格时应 trim")
    void getClientIp_forwardedIpWithSpaces_shouldTrim() {
        HttpServletRequest req = org.mockito.Mockito.mock(HttpServletRequest.class);
        when(req.getHeader("X-Forwarded-For")).thenReturn("  203.0.113.7 , 10.0.0.1 ");

        assertEquals("203.0.113.7", invokeGetClientIp(req, true));
    }

    @Test
    @DisplayName("X-Forwarded-For 为 unknown 或缺失时应回退到 RemoteAddr")
    void getClientIp_unknownOrMissingHeader_shouldFallbackToRemoteAddr() {
        HttpServletRequest reqUnknown = org.mockito.Mockito.mock(HttpServletRequest.class);
        when(reqUnknown.getHeader("X-Forwarded-For")).thenReturn("unknown");
        when(reqUnknown.getRemoteAddr()).thenReturn("198.51.100.20");
        assertEquals("198.51.100.20", invokeGetClientIp(reqUnknown, true));

        HttpServletRequest reqMissing = org.mockito.Mockito.mock(HttpServletRequest.class);
        when(reqMissing.getHeader("X-Forwarded-For")).thenReturn(null);
        when(reqMissing.getRemoteAddr()).thenReturn("198.51.100.21");
        assertEquals("198.51.100.21", invokeGetClientIp(reqMissing, true));
    }
}
