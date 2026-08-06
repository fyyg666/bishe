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
 * RateLimitFilter 单元测试
 *
 * 重点覆盖 SEC-MEDIUM 修复：getClientIp() 从 X-Forwarded-For 链中
 * 取第一个 IP（真实客户端 IP），而非最后一个 IP（代理 IP）。
 *
 * 该方法下游被登录/注册/高消耗接口限流使用，IP 提取错误会导致：
 *   - 所有限流基于代理 IP，单一客户端可绕过限流
 *   - 多个客户端共享代理 IP 时被误限流
 *
 * getClientIp 为 private 方法，使用反射直接测试以聚焦于 IP 解析逻辑，
 * 避免引入完整的 doFilterInternal 集成测试（需要 Redis/MockChain）。
 */
@DisplayName("RateLimitFilter 单元测试 — getClientIp IP 顺序修复覆盖")
class RateLimitFilterTest extends BaseTest {

    private RateLimitFilter filter;

    @BeforeEach
    void setUp() throws Exception {
        filter = new RateLimitFilter(
                mock(StringRedisTemplate.class),
                new ObjectMapper(),
                mock(SecurityAuditLogger.class));
    }

    /** 通过反射设置 RateLimitFilter 的 @Value 私有字段 */
    private void setField(String name, Object value) throws Exception {
        Field field = RateLimitFilter.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(filter, value);
    }

    /** 通过反射调用 private getClientIp */
    private String getClientIp(HttpServletRequest request) throws Exception {
        Method method = RateLimitFilter.class.getDeclaredMethod("getClientIp", HttpServletRequest.class);
        method.setAccessible(true);
        return (String) method.invoke(filter, request);
    }

    private HttpServletRequest mockRequest(String xForwardedFor, String remoteAddr) {
        HttpServletRequest req = mock(HttpServletRequest.class);
        // 使用 lenient 避免 trustProxyHeaders=false 用例中 getHeader 未被调用触发 UnnecessaryStubbingException
        lenient().when(req.getHeader("X-Forwarded-For")).thenReturn(xForwardedFor);
        lenient().when(req.getRemoteAddr()).thenReturn(remoteAddr);
        return req;
    }

    @Nested
    @DisplayName("trustProxyHeaders=false - 应始终使用 remoteAddr")
    class NoProxyHeadersTests {

        @Test
        @DisplayName("不信任代理头时 - 即使有 X-Forwarded-For 也用 remoteAddr")
        void getClientIp_whenNotTrustingProxy_shouldUseRemoteAddr() throws Exception {
            setField("trustProxyHeaders", false);
            HttpServletRequest req = mockRequest("203.0.113.5, 10.0.0.1", "10.0.0.99");

            String ip = getClientIp(req);

            assertEquals("10.0.0.99", ip, "trustProxyHeaders=false 时必须用 remoteAddr");
            verify(req, never()).getHeader("X-Forwarded-For");
        }
    }

    @Nested
    @DisplayName("trustProxyHeaders=true - SEC-MEDIUM 修复覆盖")
    class ProxyHeadersTests {

        @BeforeEach
        void trustProxy() throws Exception {
            setField("trustProxyHeaders", true);
        }

        @Test
        @DisplayName("单 IP X-Forwarded-For - 返回该 IP")
        void getClientIp_singleIp_shouldReturnThatIp() throws Exception {
            HttpServletRequest req = mockRequest("203.0.113.5", "10.0.0.99");

            String ip = getClientIp(req);

            assertEquals("203.0.113.5", ip);
        }

        /**
         * 核心回归用例：X-Forwarded-For: "客户端IP, 代理1, 代理2"
         * 修复前取 ips[ips.length-1]（最后一个=代理2），修复后取 ips[0]（第一个=客户端）。
         */
        @Test
        @DisplayName("多 IP X-Forwarded-For - 应返回第一个 IP（真实客户端），而非最后一个 IP（代理）")
        void getClientIp_multipleIps_shouldReturnFirstIp_notLast() throws Exception {
            HttpServletRequest req = mockRequest("203.0.113.5, 10.0.0.1, 10.0.0.2", "10.0.0.99");

            String ip = getClientIp(req);

            assertEquals("203.0.113.5", ip,
                    "必须取 X-Forwarded-For 链的第一个 IP（真实客户端），不得回退为最后一个 IP（代理）");
            assertNotEquals("10.0.0.2", ip, "不得返回最后一个代理 IP（修复前的 Bug 行为）");
        }

        @Test
        @DisplayName("多 IP 含空白 - 应正确 trim 第一个 IP")
        void getClientIp_multipleIpsWithSpaces_shouldTrimFirstIp() throws Exception {
            HttpServletRequest req = mockRequest("  203.0.113.5  , 10.0.0.1", "10.0.0.99");

            String ip = getClientIp(req);

            assertEquals("203.0.113.5", ip, "应 trim 第一个 IP 的前后空白");
        }

        @Test
        @DisplayName("X-Forwarded-For 为 null - 应回退到 remoteAddr")
        void getClientIp_nullHeader_shouldFallbackToRemoteAddr() throws Exception {
            HttpServletRequest req = mockRequest(null, "10.0.0.99");

            String ip = getClientIp(req);

            assertEquals("10.0.0.99", ip);
        }

        @Test
        @DisplayName("X-Forwarded-For 为空字符串 - 应回退到 remoteAddr")
        void getClientIp_emptyHeader_shouldFallbackToRemoteAddr() throws Exception {
            HttpServletRequest req = mockRequest("", "10.0.0.99");

            String ip = getClientIp(req);

            assertEquals("10.0.0.99", ip);
        }

        @Test
        @DisplayName("X-Forwarded-For 为 'unknown' - 应回退到 remoteAddr")
        void getClientIp_unknownHeader_shouldFallbackToRemoteAddr() throws Exception {
            HttpServletRequest req = mockRequest("unknown", "10.0.0.99");

            String ip = getClientIp(req);

            assertEquals("10.0.0.99", ip,
                    "X-Forwarded-For='unknown' 应回退到 remoteAddr，不得返回 'unknown'");
        }
    }
}
