package com.library.system.filter;

import com.library.system.base.BaseTest;
import com.library.system.security.SecurityAuditLogger;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

/**
 * XSS 过滤器测试
 * <p>
 * 该过滤器是请求侧安全防线，负责拦截含危险脚本的请求参数。
 * 本测试覆盖 isSafe 危险模式判定、白名单精确匹配、OPTIONS 跳过、
 * 安全参数放行(包装请求)与危险参数拦截(400+审计)等关键路径。
 */
@DisplayName("XssFilter 安全过滤测试")
class XssFilterTest extends BaseTest {

    @Mock
    private SecurityAuditLogger securityAuditLogger;

    @InjectMocks
    private XssFilter xssFilter;

    private MockHttpServletRequest request;
    private MockHttpServletResponse response;
    private FilterChain chain;

    @BeforeEach
    void setUp() {
        request = new MockHttpServletRequest();
        response = new MockHttpServletResponse();
        chain = mock(FilterChain.class);
        // 确保 XssRequestWrapper 构造时能正常读取空 body
        request.setContent(new byte[0]);
    }

    @Nested
    @DisplayName("isSafe 危险内容判定")
    class IsSafeTests {

        @Test
        @DisplayName("null与空白应判定为安全")
        void isSafe_blank_shouldReturnTrue() {
            assertTrue(XssFilter.isSafe(null));
            assertTrue(XssFilter.isSafe(""));
            assertTrue(XssFilter.isSafe("   "));
        }

        @Test
        @DisplayName("普通文本应判定为安全")
        void isSafe_plainText_shouldReturnTrue() {
            assertTrue(XssFilter.isSafe("hello world"));
            assertTrue(XssFilter.isSafe("正常文本"));
        }

        @Test
        @DisplayName("<script>标签应判定为危险")
        void isSafe_scriptTag_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("<script>alert(1)</script>"));
        }

        @Test
        @DisplayName("javascript:协议应判定为危险")
        void isSafe_javascriptProtocol_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("javascript:alert(1)"));
        }

        @Test
        @DisplayName("含onerror事件处理器的标签应判定为危险")
        void isSafe_onerrorHandler_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("<img src=x onerror=alert(1)>"));
        }

        @Test
        @DisplayName("<iframe>等危险标签应判定为危险")
        void isSafe_iframeTag_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("<iframe src=evil></iframe>"));
        }
    }

    @Nested
    @DisplayName("shouldNotFilter 方法过滤")
    class ShouldNotFilterTests {

        @Test
        @DisplayName("OPTIONS请求应跳过过滤")
        void shouldNotFilter_options_shouldReturnTrue() {
            request.setMethod("OPTIONS");
            assertTrue(xssFilter.shouldNotFilter(request));
        }

        @Test
        @DisplayName("GET请求不应跳过过滤")
        void shouldNotFilter_get_shouldReturnFalse() {
            request.setMethod("GET");
            assertFalse(xssFilter.shouldNotFilter(request));
        }
    }

    @Nested
    @DisplayName("doFilterInternal 请求过滤流程")
    class DoFilterInternalTests {

        @Test
        @DisplayName("白名单路径应直接放行原始请求，不包装不拦截")
        void doFilterInternal_whitelisted_shouldPassOriginalRequest() throws Exception {
            request.setMethod("GET");
            request.setRequestURI("/actuator/health");
            request.addParameter("q", "<script>alert(1)</script>");

            xssFilter.doFilterInternal(request, response, chain);

            verify(chain).doFilter(eq(request), eq(response));
            verify(securityAuditLogger, never()).logXssDetection(any(), any(), any());
            assertEquals(200, response.getStatus());
        }

        @Test
        @DisplayName("安全参数应放行并以XssRequestWrapper包装请求继续链路")
        void doFilterInternal_safeParam_shouldWrapAndContinue() throws Exception {
            request.setMethod("POST");
            request.setRequestURI("/api/announce");
            request.addParameter("title", "普通标题");

            xssFilter.doFilterInternal(request, response, chain);

            verify(chain).doFilter(argThat(arg -> arg instanceof XssRequestWrapper), eq(response));
            verify(securityAuditLogger, never()).logXssDetection(any(), any(), any());
        }

        @Test
        @DisplayName("危险参数应返回400、不继续链路并记录审计")
        void doFilterInternal_unsafeParam_shouldRejectAndAudit() throws Exception {
            request.setMethod("POST");
            request.setRequestURI("/api/announce");
            String evil = "<script>alert(1)</script>";
            request.addParameter("content", evil);

            xssFilter.doFilterInternal(request, response, chain);

            verify(chain, never()).doFilter(any(), any());
            assertEquals(400, response.getStatus());
            verify(securityAuditLogger).logXssDetection(eq("/api/announce"), eq("content"), eq(evil));
        }
    }
}
