package com.library.system.filter;

import com.library.system.base.BaseTest;
import com.library.system.security.SecurityAuditLogger;
import jakarta.servlet.Servlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * XssFilter 单元测试
 *
 * <p>覆盖两类安全行为：
 * <ul>
 *   <li>{@link XssFilter#isSafe(String)} — 核心参数解析/校验逻辑，修复前无任何测试</li>
 *   <li>{@code doFilterInternal} — 白名单精确匹配(P2-013)与响应体不截断(MEDIUM-1)回归守护</li>
 * </ul>
 */
@DisplayName("XssFilter 安全过滤测试")
class XssFilterTest extends BaseTest {

    private SecurityAuditLogger securityAuditLogger;
    private XssFilter xssFilter;

    @BeforeEach
    void setUp() {
        securityAuditLogger = mock(SecurityAuditLogger.class);
        xssFilter = new XssFilter(securityAuditLogger);
    }

    @Nested
    @DisplayName("isSafe 静态校验")
    class IsSafeTests {

        @Test
        @DisplayName("null 与空白字符串应判定为安全")
        void isSafe_blankOrNull_shouldBeSafe() {
            assertTrue(XssFilter.isSafe(null));
            assertTrue(XssFilter.isSafe(""));
            assertTrue(XssFilter.isSafe("   "));
        }

        @Test
        @DisplayName("普通文本应判定为安全")
        void isSafe_normalText_shouldBeSafe() {
            assertTrue(XssFilter.isSafe("Hello World"));
            assertTrue(XssFilter.isSafe("图书馆管理系统"));
            // 包含 "on" 子串但非事件处理器，应安全
            assertTrue(XssFilter.isSafe("connection information"));
        }

        @Test
        @DisplayName("<script> 标签应判定为危险")
        void isSafe_scriptTag_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<script>alert(1)</script>"));
            assertFalse(XssFilter.isSafe("<SCRIPT src=evil.js>"));
        }

        @Test
        @DisplayName("javascript:/vbscript: 协议应判定为危险")
        void isSafe_scriptProtocols_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("javascript:alert(1)"));
            assertFalse(XssFilter.isSafe("vbscript:msgbox"));
        }

        @Test
        @DisplayName("事件处理器(onerror 等)应判定为危险")
        void isSafe_eventHandlers_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<img src=x onerror=alert(1)>"));
            assertFalse(XssFilter.isSafe("\" onmouseover=alert(1) x=\""));
            assertFalse(XssFilter.isSafe("<body onload=alert(1)>"));
        }

        @Test
        @DisplayName("iframe/object/embed 等危险标签应判定为危险")
        void isSafe_dangerousTags_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<iframe src=evil></iframe>"));
            assertFalse(XssFilter.isSafe("<object data=evil>"));
            assertFalse(XssFilter.isSafe("<embed src=evil>"));
        }

        @Test
        @DisplayName("<input>/<form>/<meta> 等标签应判定为危险")
        void isSafe_formRelatedTags_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<input value=a>"));
            assertFalse(XssFilter.isSafe("<form action=evil>"));
            assertFalse(XssFilter.isSafe("<meta http-equiv=refresh>"));
        }
    }

    @Nested
    @DisplayName("doFilter 过滤行为")
    class DoFilterTests {

        @Test
        @DisplayName("白名单精确路径应跳过过滤，直接放行原始请求")
        void doFilter_whitelistedPath_shouldBypassAndNotWrap() throws Exception {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setRequestURI("/actuator/health");
            request.setContextPath("");
            request.addParameter("q", "<script>alert(1)</script>");
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();

            xssFilter.doFilterInternal(request, response, chain);

            // 白名单路径即使携带危险参数也应放行，且不包装请求
            assertTrue(chain.getRequest() != null, "白名单路径应继续过滤链");
            assertFalse(chain.getRequest() instanceof XssRequestWrapper,
                    "白名单路径不得被 XssRequestWrapper 包装");
            verify(securityAuditLogger, never())
                    .logXssDetection(anyString(), anyString(), anyString());
        }

        @Test
        @DisplayName("P2-013 回归守护: 非白名单路径不得因前缀匹配被放行")
        void doFilter_nonWhitelistedPrefixPath_shouldNotBypass() throws Exception {
            // 历史缺陷: /books、/seats 等曾因前缀匹配被误加入白名单
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setRequestURI("/books");
            request.setContextPath("");
            request.addParameter("q", "<script>x</script>");
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();

            xssFilter.doFilterInternal(request, response, chain);

            // 危险参数应被拦截，链不得继续
            assertEquals(400, response.getStatus());
            assertNull(chain.getRequest(), "拦截后过滤链不应继续");
            verify(securityAuditLogger).logXssDetection(
                    "/books", "q", "<script>x</script>");
        }

        @Test
        @DisplayName("含危险参数的请求应返回 400 并中止过滤链")
        void doFilter_unsafeParam_shouldReturn400AndStopChain() throws Exception {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setRequestURI("/api/v1/books/search");
            request.setContextPath("");
            request.addParameter("keyword", "<iframe src=evil>");
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();

            xssFilter.doFilterInternal(request, response, chain);

            assertEquals(400, response.getStatus());
            assertTrue(response.getContentAsString().contains("不安全内容"));
            assertNull(chain.getRequest(), "拦截后过滤链不应继续");
        }

        @Test
        @DisplayName("安全参数的请求应继续过滤链（请求被包装）")
        void doFilter_safeParam_shouldProceedChainWithWrapper() throws Exception {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setRequestURI("/api/v1/books/search");
            request.setContextPath("");
            request.addParameter("keyword", "Java 编程");
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();

            xssFilter.doFilterInternal(request, response, chain);

            assertEquals(200, response.getStatus());
            assertTrue(chain.getRequest() instanceof XssRequestWrapper,
                    "非白名单安全请求应被 XssRequestWrapper 包装以过滤 body");
        }

        @Test
        @DisplayName("MEDIUM-1 回归守护: 下游写入的响应体不得被截断或丢失")
        void doFilter_responseBody_shouldNotBeTruncated() throws Exception {
            // 历史缺陷: ContentCachingResponseWrapper 在流式/大响应下导致空响应体
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setRequestURI("/api/v1/file/download");
            request.setContextPath("");
            MockHttpServletResponse response = new MockHttpServletResponse();
            // 模拟下游控制器直接写入二进制内容
            Servlet downstream = mock(Servlet.class);
            doAnswer(inv -> {
                HttpServletResponse res = inv.getArgument(1);
                res.getWriter().write("BINARY-PAYLOAD-12345");
                return null;
            }).when(downstream).service(any(), any());
            MockFilterChain chain = new MockFilterChain(downstream);

            xssFilter.doFilterInternal(request, response, chain);

            assertEquals("BINARY-PAYLOAD-12345", response.getContentAsString(),
                    "下游写入的响应体必须完整透传，不得被缓存包装截断");
        }
    }
}
