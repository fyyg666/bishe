package com.library.system.filter;

import com.library.system.base.BaseTest;
import com.library.system.security.SecurityAuditLogger;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * {@link XssFilter} 单元测试。
 * <p>
 * 该过滤器是请求入口的 XSS 安全防线，在参数到达 Controller 之前执行白名单放行、
 * 危险参数拒绝（400 + 审计日志）以及对剩余请求体的 {@link XssRequestWrapper} 包装。
 * 现有 {@code XssRequestWrapperTest} 仅覆盖了包装器本身的过滤逻辑，而决定"是否放行 /
 * 是否拒绝"的过滤器层此前无任何直接测试覆盖，回归将导致安全绕过或误拦合法请求。
 * 本测试覆盖白名单精确匹配、OPTIONS 旁路、危险参数拒绝路径与 {@code isSafe} 静态
 * 判定方法的全部模式分支。
 * </p>
 */
@DisplayName("XssFilter 请求入口过滤测试")
class XssFilterTest extends BaseTest {

    @Mock
    private SecurityAuditLogger securityAuditLogger;

    @InjectMocks
    private XssFilter xssFilter;

    private MockHttpServletRequest request;
    private MockHttpServletResponse response;
    private FilterChain filterChain;

    @BeforeEach
    void setUp() {
        request = new MockHttpServletRequest();
        response = new MockHttpServletResponse();
        filterChain = mock(FilterChain.class);
    }

    // ==================== isSafe 静态方法 ====================

    @Nested
    @DisplayName("isSafe 危险内容判定")
    class IsSafeTests {

        @Test
        @DisplayName("null 输入视为安全 - 避免空指针")
        void isSafe_null_safe() {
            assertTrue(XssFilter.isSafe(null));
        }

        @Test
        @DisplayName("空白字符串视为安全")
        void isSafe_blank_safe() {
            assertTrue(XssFilter.isSafe(""));
            assertTrue(XssFilter.isSafe("   "));
        }

        @Test
        @DisplayName("纯文本安全内容返回 true")
        void isSafe_plainText_safe() {
            assertTrue(XssFilter.isSafe("hello world"));
            assertTrue(XssFilter.isSafe("正常的中文内容 123"));
        }

        @Test
        @DisplayName("<script 标签 - 拒绝")
        void isSafe_scriptTag_unsafe() {
            assertFalse(XssFilter.isSafe("<script>alert(1)</script>"));
            assertFalse(XssFilter.isSafe("<SCRIPT>case insensitive</SCRIPT>"));
        }

        @Test
        @DisplayName("javascript: 协议 - 拒绝")
        void isSafe_javascriptProtocol_unsafe() {
            assertFalse(XssFilter.isSafe("javascript:alert(document.cookie)"));
            assertFalse(XssFilter.isSafe("JAVASCRIPT:alert(1)"));
        }

        @Test
        @DisplayName("vbscript: 协议 - 拒绝")
        void isSafe_vbscriptProtocol_unsafe() {
            assertFalse(XssFilter.isSafe("vbscript:msgbox('x')"));
        }

        @Test
        @DisplayName("事件处理器 onerror/onload 等以 < / 空格 / 引号 / 等号 为前缀 - 拒绝")
        void isSafe_eventHandlers_unsafe() {
            assertFalse(XssFilter.isSafe("<img src=x onerror=alert(1)>"));
            assertFalse(XssFilter.isSafe("\" onmouseover=alert(1)"));
            assertFalse(XssFilter.isSafe("' onclick=alert(1)"));
            assertFalse(XssFilter.isSafe("=onload=alert(1)"));
            assertFalse(XssFilter.isSafe(" onfocus=alert(1)"));
        }

        @Test
        @DisplayName("事件处理器作为普通英文单词的一部分（无前缀）- 安全")
        void isSafe_eventHandlerAsWord_safe() {
            // "onload" 作为单词内子串但无危险前缀，不应误判
            assertTrue(XssFilter.isSafe("preload onload content"));
        }

        @Test
        @DisplayName("危险 HTML 标签 <iframe / <object / <embed / <form - 拒绝")
        void isSafe_dangerousTags_unsafe() {
            assertFalse(XssFilter.isSafe("<iframe src=evil>"));
            assertFalse(XssFilter.isSafe("<object data=evil>"));
            assertFalse(XssFilter.isSafe("<embed src=evil>"));
            assertFalse(XssFilter.isSafe("<form action=evil>"));
            assertFalse(XssFilter.isSafe("<input value=evil>"));
            assertFalse(XssFilter.isSafe("<meta http-equiv=refresh>"));
            assertFalse(XssFilter.isSafe("<link rel=stylesheet>"));
            assertFalse(XssFilter.isSafe("<style>*{}</style>"));
        }
    }

    // ==================== doFilterInternal 主流程 ====================

    @Nested
    @DisplayName("doFilterInternal 过滤主流程")
    class DoFilterInternalTests {

        @Test
        @DisplayName("白名单路径 /actuator/health 直接放行 - 不审计、不包装")
        void whitelistPath_passesThrough() throws ServletException, IOException {
            request.setUri("/actuator/health");
            request.setMethod("GET");

            xssFilter.doFilter(request, response, filterChain);

            // 链被调用，但传给链的应是原始 request（未包装）
            verify(filterChain).doFilter(same(request), eq(response));
            verifyNoInteractions(securityAuditLogger);
            assertEquals(200, response.getStatus());
        }

        @Test
        @DisplayName("白名单路径 /actuator/info 直接放行")
        void whitelistPathInfo_passesThrough() throws ServletException, IOException {
            request.setUri("/actuator/info");
            request.setMethod("GET");

            xssFilter.doFilter(request, response, filterChain);

            verify(filterChain).doFilter(any(), eq(response));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("白名单使用精确匹配 - /actuator/healthXYZ 不应被放行")
        void whitelistStrictMatch_notBypassed() throws ServletException, IOException {
            // P2-013 修复后移除了前缀匹配，确认仅精确匹配才放行
            request.setUri("/actuator/healthXYZ");
            request.setMethod("GET");
            // 无参数，仍应进入包装分支
            xssFilter.doFilter(request, response, filterChain);

            // 链被调用且参数被包装为 XssRequestWrapper（非原始 request）
            verify(filterChain).doFilter(isA(XssRequestWrapper.class), eq(response));
        }

        @Test
        @DisplayName("安全参数请求 - 链以 XssRequestWrapper 调用，无审计")
        void safeRequest_wrapsAndContinues() throws ServletException, IOException {
            request.setUri("/books");
            request.setMethod("GET");
            request.addParameter("q", "clean query");
            request.addParameter("page", "1");

            xssFilter.doFilter(request, response, filterChain);

            verify(filterChain).doFilter(isA(XssRequestWrapper.class), eq(response));
            verifyNoInteractions(securityAuditLogger);
            assertEquals(200, response.getStatus());
        }

        @Test
        @DisplayName("危险参数 - 返回 400、写 JSON 错误体、记录审计、链不被调用")
        void dangerousParameter_blocksAndAudits() throws ServletException, IOException {
            request.setUri("/books");
            request.setMethod("POST");
            request.addParameter("name", "<script>alert(1)</script>");

            xssFilter.doFilter(request, response, filterChain);

            assertEquals(400, response.getStatus());
            assertEquals("application/json;charset=UTF-8", response.getContentType());
            String body = response.getContentAsString();
            assertTrue(body.contains("\"code\":400"));
            assertTrue(body.contains("请求包含不安全内容"));
            // 审计日志应记录路径、参数名与原始值
            verify(securityAuditLogger).logXssDetection(eq("/books"), eq("name"),
                    eq("<script>alert(1)</script>"));
            // 链不应被调用
            verifyNoInteractions(filterChain);
        }

        @Test
        @DisplayName("多参数中仅一个危险 - 整个请求被拒绝")
        void multipleParamsOneDangerous_blocks() throws ServletException, IOException {
            request.setUri("/readers");
            request.setMethod("POST");
            request.addParameter("safe", "ok");
            request.addParameter("evil", "javascript:alert(1)");

            xssFilter.doFilter(request, response, filterChain);

            assertEquals(400, response.getStatus());
            verify(securityAuditLogger).logXssDetection(eq("/readers"), eq("evil"),
                    eq("javascript:alert(1)"));
            verifyNoInteractions(filterChain);
        }

        @Test
        @DisplayName("参数值为空字符串 - 视为安全，正常放行")
        void emptyParameterValue_passesThrough() throws ServletException, IOException {
            request.setUri("/books");
            request.setMethod("GET");
            request.addParameter("q", "");

            xssFilter.doFilter(request, response, filterChain);

            verify(filterChain).doFilter(isA(XssRequestWrapper.class), eq(response));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("参数值含事件处理器 - 拒绝并审计")
        void eventHandlerParameter_blocks() throws ServletException, IOException {
            request.setUri("/announcements");
            request.setMethod("POST");
            request.addParameter("content", "<img src=x onerror=alert(1)>");

            xssFilter.doFilter(request, response, filterChain);

            assertEquals(400, response.getStatus());
            verify(securityAuditLogger).logXssDetection(eq("/announcements"), eq("content"),
                    eq("<img src=x onerror=alert(1)>"));
            verifyNoInteractions(filterChain);
        }
    }

    // ==================== shouldNotFilter ====================

    @Nested
    @DisplayName("shouldNotFilter OPTIONS 旁路")
    class ShouldNotFilterTests {

        @Test
        @DisplayName("OPTIONS 请求跳过 XSS 过滤 - 避免预检请求被误拦")
        void optionsRequest_shouldNotFilter() {
            MockHttpServletRequest options = new MockHttpServletRequest();
            options.setMethod("OPTIONS");

            assertTrue(xssFilter.shouldNotFilter(options));
        }

        @Test
        @DisplayName("GET/POST/PUT/DELETE 等不跳过 - 需进行 XSS 过滤")
        void nonOptionsRequest_shouldFilter() {
            for (String method : new String[]{"GET", "POST", "PUT", "DELETE", "PATCH"}) {
                MockHttpServletRequest req = new MockHttpServletRequest();
                req.setMethod(method);
                assertFalse(xssFilter.shouldNotFilter(req),
                        "方法 " + method + " 应进入 XSS 过滤");
            }
        }
    }
}
