package com.library.system.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.library.system.base.BaseTest;
import com.library.system.security.SecurityAuditLogger;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

/**
 * RateLimitFilter 单元测试
 *
 * <p>聚焦 MEDIUM-4 安全修复：{@code getClientIp} 解析 {@code X-Forwarded-For} 时
 * 必须取<strong>第一个</strong> IP（真实客户端 IP），而非最后一个（代理 IP）。
 * 取错位置会导致基于 IP 的限流被内网代理 IP 取代而整体失效，且可被伪造头绕过。
 * 修复前该方法无任何测试。</p>
 *
 * <p>{@code getClientIp} 为私有方法但属安全关键解析逻辑，故通过反射直接验证其契约，
 * 避免引入 Redis 脚本/mock 的非确定性。</p>
 */
@DisplayName("RateLimitFilter getClientIp 解析测试")
class RateLimitFilterTest extends BaseTest {

    private RateLimitFilter filter;
    private Method getClientIpMethod;

    @BeforeEach
    void setUp() throws Exception {
        RateLimitFilter constructed = new RateLimitFilter(
                mock(org.springframework.data.redis.core.StringRedisTemplate.class),
                new ObjectMapper(),
                mock(SecurityAuditLogger.class));
        this.filter = constructed;
        getClientIpMethod = RateLimitFilter.class.getDeclaredMethod("getClientIp", HttpServletRequest.class);
        getClientIpMethod.setAccessible(true);
    }

    private String getClientIp(HttpServletRequest request) throws Exception {
        return (String) getClientIpMethod.invoke(filter, request);
    }

    private MockHttpServletRequest requestWith(String remoteAddr, String xForwardedFor) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(remoteAddr);
        if (xForwardedFor != null) {
            request.addHeader("X-Forwarded-For", xForwardedFor);
        }
        return request;
    }

    @Nested
    @DisplayName("trustProxyHeaders=false（默认）")
    class NoProxyTrust {

        @Test
        @DisplayName("应忽略 X-Forwarded-For，直接返回 RemoteAddr")
        void getClientIp_noProxyTrust_shouldReturnRemoteAddr() throws Exception {
            ReflectionTestUtils.setField(filter, "trustProxyHeaders", false);

            String ip = getClientIp(requestWith("203.0.113.9", "1.1.1.1, 2.2.2.2"));

            assertEquals("203.0.113.9", ip, "不信任代理头时必须使用 RemoteAddr，防止伪造绕过限流");
        }
    }

    @Nested
    @DisplayName("trustProxyHeaders=true")
    class ProxyTrust {

        @BeforeEach
        void trustProxy() {
            ReflectionTestUtils.setField(filter, "trustProxyHeaders", true);
        }

        @Test
        @DisplayName("MEDIUM-4 回归守护: 多跳 X-Forwarded-For 应取第一个IP(真实客户端)，非最后一个(代理)")
        void getClientIp_multiHop_shouldReturnFirstIp() throws Exception {
            // 历史缺陷: 旧实现取 ips[ips.length-1] → 返回代理 IP，限流基于内网代理而失效
            String ip = getClientIp(requestWith("10.0.0.1", "203.0.113.50, 10.0.0.2, 10.0.0.3"));

            assertEquals("203.0.113.50", ip,
                    "必须取第一个 IP 作为真实客户端 IP，取最后一个会使限流基于代理 IP 而失效");
        }

        @Test
        @DisplayName("单个 X-Forwarded-For 应原样返回")
        void getClientIp_singleIp_shouldReturnIt() throws Exception {
            assertEquals("203.0.113.99",
                    getClientIp(requestWith("10.0.0.1", "203.0.113.99")));
        }

        @Test
        @DisplayName("多跳含空格应正确 trim 首个 IP")
        void getClientIp_withSpaces_shouldTrimFirstIp() throws Exception {
            assertEquals("203.0.113.50",
                    getClientIp(requestWith("10.0.0.1", " 203.0.113.50 , 10.0.0.2 ")));
        }

        @Test
        @DisplayName("X-Forwarded-For 为 unknown 应回退到 RemoteAddr")
        void getClientIp_unknownHeader_shouldFallBackToRemoteAddr() throws Exception {
            assertEquals("203.0.113.9",
                    getClientIp(requestWith("203.0.113.9", "unknown")));
        }

        @Test
        @DisplayName("X-Forwarded-For 缺失应回退到 RemoteAddr")
        void getClientIp_noHeader_shouldReturnRemoteAddr() throws Exception {
            assertEquals("203.0.113.9",
                    getClientIp(requestWith("203.0.113.9", null)));
        }

        @Test
        @DisplayName("X-Forwarded-For 为空字符串应回退到 RemoteAddr")
        void getClientIp_emptyHeader_shouldReturnRemoteAddr() throws Exception {
            assertEquals("203.0.113.9",
                    getClientIp(requestWith("203.0.113.9", "")));
        }
    }
}
