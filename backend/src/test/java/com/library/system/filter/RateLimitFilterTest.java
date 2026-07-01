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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * RateLimitFilter IP 解析回归测试
 *
 * <p>覆盖范围：{@code getClientIp(HttpServletRequest)} 的 X-Forwarded-For 解析逻辑。
 * 该方法由 MEDIUM-4 修复：将 {@code ips[ips.length - 1]} 改为 {@code ips[0]}，确保限流基于
 * 真实客户端 IP 而非最接近服务器的代理 IP。修复前取最后一段会使整个限流机制基于内网代理 IP
 * 而失效，且可被伪造 X-Forwarded-For 绕过。修复前 RateLimitFilter 无任何测试覆盖。</p>
 *
 * <p>说明：getClientIp 为 private 方法，此处通过 {@link ReflectionTestUtils} 直接调用以
 * 隔离地验证纯解析逻辑，避免引入完整的 Redis 限流链路依赖，保证测试确定性。</p>
 */
@DisplayName("RateLimitFilter IP 解析测试")
class RateLimitFilterTest {

    private RateLimitFilter filter;

    @BeforeEach
    void setUp() {
        // 手工构造过滤器（不走 Spring 容器），getClientIp 不依赖 Redis/ObjectMapper/AuditLogger
        RateLimitFilter f = new RateLimitFilter(
                mock(StringRedisTemplate.class),
                new ObjectMapper(),
                mock(SecurityAuditLogger.class));
        ReflectionTestUtils.setField(f, "trustProxyHeaders", true);
        this.filter = f;
    }

    private String invokeGetClientIp(HttpServletRequest request) {
        return ReflectionTestUtils.invokeMethod(filter, "getClientIp", request);
    }

    @Nested
    @DisplayName("getClientIp X-Forwarded-For 解析")
    class GetClientIpTests {

        @Test
        @DisplayName("单段 X-Forwarded-For 应直接返回该 IP")
        void singleForwardedFor_returnsThatIp() {
            HttpServletRequest req = mock(HttpServletRequest.class);
            when(req.getHeader("X-Forwarded-For")).thenReturn("203.0.113.5");
            when(req.getRemoteAddr()).thenReturn("10.0.0.1");

            assertEquals("203.0.113.5", invokeGetClientIp(req));
        }

        @Test
        @DisplayName("多段 X-Forwarded-For 应返回第一段（真实客户端IP），而非最后一段代理IP")
        void multiForwardedFor_returnsFirstSegment_notLast() {
            HttpServletRequest req = mock(HttpServletRequest.class);
            // 格式: client, proxy1, proxy2 — 第一段是真实客户端，最后一段是最接近服务器的代理
            when(req.getHeader("X-Forwarded-For"))
                    .thenReturn("203.0.113.5, 198.51.100.2, 10.0.0.1");
            when(req.getRemoteAddr()).thenReturn("10.0.0.1");

            // FIXED: MEDIUM-4 — 必须取 ips[0]；若回退为 ips[length-1] 将返回 "10.0.0.1" 导致限流失效
            assertEquals("203.0.113.5", invokeGetClientIp(req));
        }

        @Test
        @DisplayName("多段 X-Forwarded-For 应去除首段两侧空白")
        void multiForwardedFor_trimsFirstSegment() {
            HttpServletRequest req = mock(HttpServletRequest.class);
            when(req.getHeader("X-Forwarded-For"))
                    .thenReturn("  203.0.113.5  , 198.51.100.2");
            when(req.getRemoteAddr()).thenReturn("10.0.0.1");

            assertEquals("203.0.113.5", invokeGetClientIp(req));
        }

        @Test
        @DisplayName("trustProxyHeaders 关闭时应忽略 X-Forwarded-For，返回 remoteAddr")
        void proxyHeadersDisabled_returnsRemoteAddr() {
            ReflectionTestUtils.setField(filter, "trustProxyHeaders", false);
            HttpServletRequest req = mock(HttpServletRequest.class);
            when(req.getRemoteAddr()).thenReturn("10.0.0.1");

            assertEquals("10.0.0.1", invokeGetClientIp(req));
        }

        @Test
        @DisplayName("X-Forwarded-For 为 unknown 时回退到 remoteAddr")
        void unknownHeader_returnsRemoteAddr() {
            HttpServletRequest req = mock(HttpServletRequest.class);
            when(req.getHeader("X-Forwarded-For")).thenReturn("unknown");
            when(req.getRemoteAddr()).thenReturn("10.0.0.1");

            assertEquals("10.0.0.1", invokeGetClientIp(req));
        }

        @Test
        @DisplayName("X-Forwarded-For 为空字符串时回退到 remoteAddr")
        void emptyHeader_returnsRemoteAddr() {
            HttpServletRequest req = mock(HttpServletRequest.class);
            when(req.getHeader("X-Forwarded-For")).thenReturn("");
            when(req.getRemoteAddr()).thenReturn("10.0.0.1");

            assertEquals("10.0.0.1", invokeGetClientIp(req));
        }

        @Test
        @DisplayName("X-Forwarded-For 缺失时回退到 remoteAddr")
        void missingHeader_returnsRemoteAddr() {
            HttpServletRequest req = mock(HttpServletRequest.class);
            when(req.getHeader("X-Forwarded-For")).thenReturn(null);
            when(req.getRemoteAddr()).thenReturn("10.0.0.1");

            assertEquals("10.0.0.1", invokeGetClientIp(req));
        }
    }
}
