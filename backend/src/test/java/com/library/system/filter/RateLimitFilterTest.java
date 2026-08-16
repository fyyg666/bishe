package com.library.system.filter;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link RateLimitFilter} 单元测试。
 * <p>
 * 重点覆盖 {@code getClientIp(HttpServletRequest)} 对 {@code X-Forwarded-For} 的解析：
 * 历史实现误取逗号分隔后的最后一个 IP（最接近服务端的代理 IP），导致限流基于内网
 * 代理 IP 而非真实客户端、且可被伪造头绕过（MEDIUM-4 安全修复）。修复后应取第一个 IP。
 * 该方法此前无任何测试覆盖。
 * </p>
 * <p>
 * getClientIp 仅依赖 {@code trustProxyHeaders} 字段与请求本身，不触及 Redis/ObjectMapper，
 * 因此构造时传入 null 协作方、仅通过 {@link ReflectionTestUtils} 注入开关，
 * 保证测试为纯函数化、确定且隔离（不依赖 Mockito mock 具体类）。
 * </p>
 */
@DisplayName("RateLimitFilter 限流过滤器测试")
class RateLimitFilterTest extends BaseTest {

    private RateLimitFilter filter;
    private MockHttpServletRequest request;

    @BeforeEach
    void setUp() {
        // getClientIp 仅依赖 trustProxyHeaders 与请求本身；构造参数置 null 即可隔离
        filter = new RateLimitFilter(null, null, null);
        request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.1");
    }

    private String getClientIp() {
        return (String) ReflectionTestUtils.invokeMethod(filter, "getClientIp", request);
    }

    @Nested
    @DisplayName("trustProxyHeaders=false（默认，不信任代理头）")
    class NoProxyHeadersTests {

        @Test
        @DisplayName("应忽略 X-Forwarded-For 直接返回 remoteAddr")
        void shouldIgnoreForwardedHeaderAndReturnRemoteAddr() {
            ReflectionTestUtils.setField(filter, "trustProxyHeaders", false);
            request.addHeader("X-Forwarded-For", "203.0.113.7");

            assertEquals("10.0.0.1", getClientIp());
        }
    }

    @Nested
    @DisplayName("trustProxyHeaders=true（信任代理头）")
    class TrustProxyHeadersTests {

        @BeforeEach
        void enableProxyHeaders() {
            ReflectionTestUtils.setField(filter, "trustProxyHeaders", true);
        }

        @Test
        @DisplayName("无 X-Forwarded-For 头时应回退到 remoteAddr")
        void noForwardedHeader_shouldFallbackToRemoteAddr() {
            assertEquals("10.0.0.1", getClientIp());
        }

        @Test
        @DisplayName("单个 IP 头应原样返回")
        void singleIpHeader_shouldReturnIt() {
            request.addHeader("X-Forwarded-For", "203.0.113.7");
            assertEquals("203.0.113.7", getClientIp());
        }

        @Test
        @DisplayName("多级代理头应取第一个（客户端真实IP），而非最后一个（代理IP）")
        void multiIpHeader_shouldReturnFirstClientIp_notLastProxyIp() {
            // FIXED: MEDIUM-4 — 历史实现取 ips[ips.length-1]，回归将使限流基于代理IP且可被伪造绕过
            request.addHeader("X-Forwarded-For", "203.0.113.7, 10.0.0.2, 10.0.0.3");

            String ip = getClientIp();
            assertEquals("203.0.113.7", ip, "应取第一个客户端IP，而非最后一个代理IP");
            assertNotEquals("10.0.0.3", ip, "不得退化为取最后一个代理IP");
        }

        @Test
        @DisplayName("头值为 'unknown' 时应回退到 remoteAddr")
        void unknownHeader_shouldFallbackToRemoteAddr() {
            request.addHeader("X-Forwarded-For", "unknown");
            assertEquals("10.0.0.1", getClientIp());
        }

        @Test
        @DisplayName("头值为空时应回退到 remoteAddr")
        void emptyHeader_shouldFallbackToRemoteAddr() {
            request.addHeader("X-Forwarded-For", "");
            assertEquals("10.0.0.1", getClientIp());
        }
    }
}
