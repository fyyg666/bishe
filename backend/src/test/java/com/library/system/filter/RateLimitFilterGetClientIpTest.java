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
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

/**
 * RateLimitFilter.getClientIp 单元测试
 *
 * 覆盖缺口：getClientIp 此前无任何测试覆盖。该方法是限流维度的关键决策点：
 * - 修复前取 X-Forwarded-For 链"末尾" IP（最靠近服务端的代理 IP），
 *   导致所有请求被归为反向代理 IP，限流形同虚设；
 * - 修复后取"第一个" IP（真实客户端 IP），符合 RFC 7239 语义。
 *
 * 注意：RateLimitFilter 标注 @Profile("!no-redis")，但本测试不启动 Spring 上下文，
 * 直接通过反射调用 private getClientIp，验证 IP 解析逻辑。
 * doFilterInternal 的信号量释放语义在 finally 中，需独立 Spring 上下文验证，
 * 暂不纳入最小测试集。
 */
@DisplayName("RateLimitFilter.getClientIp 单元测试")
class RateLimitFilterGetClientIpTest extends BaseTest {

    private RateLimitFilter rateLimitFilter;

    @BeforeEach
    void setUpFilter() {
        // RateLimitFilter 用 @RequiredArgsConstructor，需手动注入三个 final 字段
        rateLimitFilter = new RateLimitFilter(
                mock(StringRedisTemplate.class),
                new ObjectMapper(),
                mock(SecurityAuditLogger.class)
        );
    }

    /**
     * 反射调用 private getClientIp(HttpServletRequest)
     */
    private String invokeGetClientIp(HttpServletRequest request) throws Exception {
        Method method = RateLimitFilter.class.getDeclaredMethod("getClientIp", HttpServletRequest.class);
        method.setAccessible(true);
        return (String) method.invoke(rateLimitFilter, request);
    }

    private HttpServletRequest mockRequest(String remoteAddr, String xForwardedFor) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        // lenient() 因为 getClientIp 在不同 trustProxyHeaders / X-Forwarded-For 取值下
        // 只会读其中之一，另一 stub 会被 Mockito 严格模式判为冗余
        lenient().when(request.getRemoteAddr()).thenReturn(remoteAddr);
        if (xForwardedFor != null) {
            lenient().when(request.getHeader("X-Forwarded-For")).thenReturn(xForwardedFor);
        }
        return request;
    }

    private void setTrustProxyHeaders(boolean value) {
        ReflectionTestUtils.setField(rateLimitFilter, "trustProxyHeaders", value);
    }

    @Nested
    @DisplayName("trustProxyHeaders=false（默认）：忽略 X-Forwarded-For，直接返回 remoteAddr")
    class TrustProxyHeadersDisabledTests {

        @BeforeEach
        void disableTrust() {
            setTrustProxyHeaders(false);
        }

        @Test
        @DisplayName("无 X-Forwarded-For 头时返回 remoteAddr")
        void getClientIp_noProxyHeader_returnsRemoteAddr() throws Exception {
            HttpServletRequest request = mockRequest("192.168.1.100", null);

            assertEquals("192.168.1.100", invokeGetClientIp(request));
        }

        @Test
        @DisplayName("即使有 X-Forwarded-For 头也必须忽略（防止客户端伪造 IP 绕过限流）")
        void getClientIp_withProxyHeaderButDistrusted_returnsRemoteAddr() throws Exception {
            HttpServletRequest request = mockRequest("10.0.0.1", "203.0.113.5");

            // 关键安全语义：默认不信任代理头，避免客户端伪造 X-Forwarded-For 绕过限流
            assertEquals("10.0.0.1", invokeGetClientIp(request),
                    "trustProxyHeaders=false 时若仍读取 X-Forwarded-For，则攻击者可伪造 IP 绕过限流");
        }
    }

    @Nested
    @DisplayName("trustProxyHeaders=true：解析 X-Forwarded-For 第一个 IP（修复后语义）")
    class TrustProxyHeadersEnabledTests {

        @BeforeEach
        void enableTrust() {
            setTrustProxyHeaders(true);
        }

        @Test
        @DisplayName("单 IP 的 X-Forwarded-For 应直接返回该 IP")
        void getClientIp_singleIp_returnsThatIp() throws Exception {
            HttpServletRequest request = mockRequest("10.0.0.1", "203.0.113.5");

            assertEquals("203.0.113.5", invokeGetClientIp(request));
        }

        @Test
        @DisplayName("P0 关键修复：多级代理时取 X-Forwarded-For 第一个 IP（真实客户端），非末尾 IP（最末代理）")
        void getClientIp_multiIp_returnsFirstIp_notLast() throws Exception {
            // RFC 7239: X-Forwarded-For: client, proxy1, proxy2
            HttpServletRequest request = mockRequest("10.0.0.1", "203.0.113.5, 10.0.0.2, 10.0.0.3");

            String clientIp = invokeGetClientIp(request);

            // 修复前 bug：取 ips[ips.length - 1] 会返回 "10.0.0.3"（最末代理），
            // 导致限流维度错误，所有请求都被归为代理 IP，限流形同虚设
            assertEquals("203.0.113.5", clientIp,
                    "X-Forwarded-For 多 IP 应取第一个（真实客户端），修复前 bug 取末尾 IP 导致限流失效");
            assertNotEquals("10.0.0.3", clientIp, "不得返回末尾代理 IP");
            assertNotEquals("10.0.0.2", clientIp);
        }

        @Test
        @DisplayName("带空格的多 IP 应正确 trim 首个 IP")
        void getClientIp_multiIpWithSpaces_trimsFirstIp() throws Exception {
            HttpServletRequest request = mockRequest("10.0.0.1", "  203.0.113.5  , 10.0.0.2");

            assertEquals("203.0.113.5", invokeGetClientIp(request),
                    "首个 IP 应 trim 后返回，否则限流 key 含空格导致维度错误");
        }

        @Test
        @DisplayName("X-Forwarded-For 为 \"unknown\" 应回退到 remoteAddr")
        void getClientIp_unknownHeader_returnsRemoteAddr() throws Exception {
            HttpServletRequest request = mockRequest("10.0.0.1", "unknown");

            assertEquals("10.0.0.1", invokeGetClientIp(request));
        }

        @Test
        @DisplayName("X-Forwarded-For 为空字符串应回退到 remoteAddr")
        void getClientIp_emptyHeader_returnsRemoteAddr() throws Exception {
            HttpServletRequest request = mockRequest("10.0.0.1", "");

            assertEquals("10.0.0.1", invokeGetClientIp(request));
        }

        @Test
        @DisplayName("X-Forwarded-For 头不存在时应回退到 remoteAddr")
        void getClientIp_noHeader_returnsRemoteAddr() throws Exception {
            HttpServletRequest request = mockRequest("10.0.0.1", null);

            assertEquals("10.0.0.1", invokeGetClientIp(request));
        }
    }
}
