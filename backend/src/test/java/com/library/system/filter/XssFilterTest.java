package com.library.system.filter;

import com.library.system.base.BaseTest;
import com.library.system.security.SecurityAuditLogger;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link XssFilter} 单元测试。
 * <p>
 * 该过滤器是请求入口的第一道 XSS 防线：在参数进入 {@link XssRequestWrapper} 之前，
 * 由 {@link XssFilter#isSafe(String)} 决定是否直接拒绝请求。该方法包含针对 script、
 * 事件处理器 (on*) 及危险标签的多分支检测，是安全关键且行为复杂的纯逻辑，此前仅
 * 有 {@code XssRequestWrapperTest} 覆盖包装器层，过滤决策本身无任何直接测试覆盖。
 * 本测试锁定 isSafe 的判定不变量与 doFilterInternal 的拒绝/放行/白名单分支。
 * </p>
 * <p>
 * 实现说明：为避免在 JDK 25 上对 SecurityAuditLogger 等具体类做 Mockito 内联 mock
 * 的限制，本测试使用手写记录型 Stub（RecordingSecurityAuditLogger / RecordingFilterChain）
 * 替代 Mock，行为完全确定、无外部依赖。
 * </p>
 */
@DisplayName("XssFilter 安全过滤测试")
class XssFilterTest extends BaseTest {

    /** 记录 logXssDetection 调用，便于断言审计副作用而无需 Mockito。 */
    private static class RecordingSecurityAuditLogger extends SecurityAuditLogger {
        final List<String[]> xssCalls = new ArrayList<>();

        @Override
        public void logXssDetection(String path, String param, String value) {
            xssCalls.add(new String[]{path, param, value});
        }
    }

    /** 记录 doFilter 调用次数与下游收到的 request/response。 */
    private static class RecordingFilterChain implements FilterChain {
        int invokeCount = 0;
        ServletRequest capturedRequest;
        ServletResponse capturedResponse;

        @Override
        public void doFilter(ServletRequest request, ServletResponse response) {
            invokeCount++;
            capturedRequest = request;
            capturedResponse = response;
        }
    }

    private RecordingSecurityAuditLogger auditLogger;
    private XssFilter xssFilter;

    @BeforeEach
    void setUp() {
        auditLogger = new RecordingSecurityAuditLogger();
        xssFilter = new XssFilter(auditLogger);
    }

    // ==================== isSafe 静态方法（安全不变量核心） ====================

    @Nested
    @DisplayName("isSafe 危险内容判定")
    class IsSafeTests {

        @Test
        @DisplayName("null 输入视为安全 - 不抛异常")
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
        @DisplayName("普通文本与中文内容安全")
        void isSafe_plainText_safe() {
            assertTrue(XssFilter.isSafe("hello world"));
            assertTrue(XssFilter.isSafe("读者姓名 张三"));
            assertTrue(XssFilter.isSafe("book id=123"));
        }

        @Test
        @DisplayName("<script 标签 - 检出危险")
        void isSafe_scriptTag_dangerous() {
            assertFalse(XssFilter.isSafe("<script>alert(1)</script>"));
            assertFalse(XssFilter.isSafe("<SCRIPT>bad</SCRIPT>"), "大写也应检出");
        }

        @Test
        @DisplayName("javascript: 协议 - 检出危险")
        void isSafe_javascriptProtocol_dangerous() {
            assertFalse(XssFilter.isSafe("javascript:alert(document.cookie)"));
            assertFalse(XssFilter.isSafe("JAVASCRIPT:alert(1)"));
        }

        @Test
        @DisplayName("vbscript: 协议 - 检出危险")
        void isSafe_vbscriptProtocol_dangerous() {
            assertFalse(XssFilter.isSafe("vbscript:msgbox('x')"));
        }

        @Test
        @DisplayName("onerror 等事件处理器 - 多种定界符均检出")
        void isSafe_eventHandlers_dangerous() {
            // <on... 前缀
            assertFalse(XssFilter.isSafe("<img src=x onerror=alert(1)>"));
            // 空格前缀
            assertFalse(XssFilter.isSafe("text onload=evil()"));
            // 双引号前缀
            assertFalse(XssFilter.isSafe("\"onclick=alert(1)"));
            // 单引号前缀
            assertFalse(XssFilter.isSafe("'onfocus=alert(1)"));
            // 等号前缀
            assertFalse(XssFilter.isSafe("x=onmouseover=alert(1)"));
        }

        @Test
        @DisplayName("事件处理器大小写不敏感 - ONERROR 也应检出")
        void isSafe_eventHandler_caseInsensitive() {
            assertFalse(XssFilter.isSafe("<img ONERROR=alert(1)>"));
        }

        @Test
        @DisplayName("危险标签 iframe/object/embed/form/input/textarea/link/meta/style - 检出")
        void isSafe_dangerousTags_dangerous() {
            assertFalse(XssFilter.isSafe("<iframe src=evil></iframe>"));
            assertFalse(XssFilter.isSafe("<object data=evil>"));
            assertFalse(XssFilter.isSafe("<embed src=evil>"));
            assertFalse(XssFilter.isSafe("<form action=evil>"));
            assertFalse(XssFilter.isSafe("<input onfocus=evil>"));
            assertFalse(XssFilter.isSafe("<textarea>bad</textarea>"));
            assertFalse(XssFilter.isSafe("<link rel=stylesheet href=evil>"));
            assertFalse(XssFilter.isSafe("<meta http-equiv=refresh>"));
            assertFalse(XssFilter.isSafe("<style>@import url(evil)</style>"));
        }

        @Test
        @DisplayName("仅含标签名但不以 < 开头 - 不视为危险（当前实现行为锁定）")
        void isSafe_tagNameWithoutAngleBracket_safe() {
            // 当前实现：非 on* / script 的模式仅匹配 "<" + pattern
            // 因此裸 "iframe" 文本（如单词讨论）不会被误判
            assertTrue(XssFilter.isSafe("discuss iframe usage here"));
            assertTrue(XssFilter.isSafe("form validation logic"));
        }

        @Test
        @DisplayName("合法含 on 子串的单词不被误判 - 安全不变量")
        void isSafe_legitimateOnSubstring_safe() {
            // "ondon" 含 "on" 但不以危险定界符 + on 开头
            assertTrue(XssFilter.isSafe("London bridge"));
            assertTrue(XssFilter.isSafe("polygon"));
            assertTrue(XssFilter.isSafe("conference"));
        }
    }

    // ==================== doFilterInternal 过滤行为 ====================

    @Nested
    @DisplayName("doFilterInternal 请求过滤分支")
    class DoFilterInternalTests {

        private MockHttpServletRequest request;
        private MockHttpServletResponse response;
        private RecordingFilterChain filterChain;

        @BeforeEach
        void setUpRequest() {
            request = new MockHttpServletRequest();
            response = new MockHttpServletResponse();
            filterChain = new RecordingFilterChain();
        }

        @Test
        @DisplayName("白名单路径 /actuator/health - 直接放行原始请求，不检查参数")
        void doFilter_whitelistedPath_passesThrough() throws Exception {
            request.setRequestURI("/actuator/health");
            request.addParameter("q", "<script>alert(1)</script>");

            xssFilter.doFilterInternal(request, response, filterChain);

            assertEquals(1, filterChain.invokeCount);
            assertSame(request, filterChain.capturedRequest, "白名单应放行原始 request 而非包装");
            assertFalse(filterChain.capturedRequest instanceof XssRequestWrapper);
            assertTrue(auditLogger.xssCalls.isEmpty(), "白名单不应触发 XSS 审计");
            assertEquals(200, response.getStatus());
        }

        @Test
        @DisplayName("白名单路径 /actuator/info - 放行")
        void doFilter_whitelistedInfo_passesThrough() throws Exception {
            request.setRequestURI("/actuator/info");

            xssFilter.doFilterInternal(request, response, filterChain);

            assertEquals(1, filterChain.invokeCount);
            assertSame(request, filterChain.capturedRequest);
        }

        @Test
        @DisplayName("安全参数 - 放行并经 XssRequestWrapper 包装下游")
        void doFilter_safeParams_passesThroughWrapped() throws Exception {
            request.setRequestURI("/books");
            request.addParameter("title", "clean title");

            xssFilter.doFilterInternal(request, response, filterChain);

            assertEquals(1, filterChain.invokeCount);
            assertTrue(filterChain.capturedRequest instanceof XssRequestWrapper,
                    "应经 XssRequestWrapper 包装后传给下游");
            assertEquals(200, response.getStatus());
            assertTrue(auditLogger.xssCalls.isEmpty());
        }

        @Test
        @DisplayName("危险参数 - 返回 400、写入 JSON 错误体、记录审计、不放行下游")
        void doFilter_unsafeParam_rejectedAndAudited() throws Exception {
            request.setRequestURI("/books/search");
            request.addParameter("q", "<script>alert(1)</script>");

            xssFilter.doFilterInternal(request, response, filterChain);

            assertEquals(400, response.getStatus());
            String body = response.getContentAsString();
            assertTrue(body.contains("请求包含不安全内容"), "应写入中文错误提示");
            assertTrue(body.contains("\"code\":400"));
            assertEquals(1, auditLogger.xssCalls.size());
            assertEquals("/books/search", auditLogger.xssCalls.get(0)[0]);
            assertEquals("q", auditLogger.xssCalls.get(0)[1]);
            assertTrue(auditLogger.xssCalls.get(0)[2].contains("<script"));
            assertEquals(0, filterChain.invokeCount, "下游不应被调用");
        }

        @Test
        @DisplayName("多参数中存在一个危险值 - 整体拒绝")
        void doFilter_oneUnsafeValueAmongMany_rejectsAll() throws Exception {
            request.setRequestURI("/books");
            request.addParameter("safe1", "ok");
            request.addParameter("evil", "<img src=x onerror=alert(1)>");
            request.addParameter("safe2", "also ok");

            xssFilter.doFilterInternal(request, response, filterChain);

            assertEquals(400, response.getStatus());
            assertEquals(1, auditLogger.xssCalls.size());
            assertEquals("/books", auditLogger.xssCalls.get(0)[0]);
            assertEquals("evil", auditLogger.xssCalls.get(0)[1]);
            assertEquals(0, filterChain.invokeCount);
        }

        @Test
        @DisplayName("多值参数中存在一个危险值 - 拒绝")
        void doFilter_multiValueOneUnsafe_rejects() throws Exception {
            request.setRequestURI("/books");
            request.addParameter("tags", new String[]{"safe", "<script>bad()</script>"});

            xssFilter.doFilterInternal(request, response, filterChain);

            assertEquals(400, response.getStatus());
            assertEquals(1, auditLogger.xssCalls.size());
            assertEquals("tags", auditLogger.xssCalls.get(0)[1]);
            assertTrue(auditLogger.xssCalls.get(0)[2].contains("<script"));
            assertEquals(0, filterChain.invokeCount);
        }

        @Test
        @DisplayName("无参数请求 - 放行包装后的下游")
        void doFilter_noParams_passesThrough() throws Exception {
            request.setRequestURI("/books");

            xssFilter.doFilterInternal(request, response, filterChain);

            assertEquals(1, filterChain.invokeCount);
            assertTrue(filterChain.capturedRequest instanceof XssRequestWrapper);
        }
    }

    // ==================== shouldNotFilter ====================

    @Nested
    @DisplayName("shouldNotFilter 方法豁免")
    class ShouldNotFilterTests {

        private MockHttpServletRequest request;

        @BeforeEach
        void setUpRequest() {
            request = new MockHttpServletRequest();
        }

        @Test
        @DisplayName("OPTIONS 请求 - 跳过 XSS 过滤")
        void shouldNotFilter_options_skipped() {
            request.setMethod("OPTIONS");
            assertTrue(xssFilter.shouldNotFilter(request));
        }

        @Test
        @DisplayName("GET 请求 - 不跳过")
        void shouldNotFilter_get_notSkipped() {
            request.setMethod("GET");
            assertFalse(xssFilter.shouldNotFilter(request));
        }

        @Test
        @DisplayName("POST 请求 - 不跳过")
        void shouldNotFilter_post_notSkipped() {
            request.setMethod("POST");
            assertFalse(xssFilter.shouldNotFilter(request));
        }
    }
}
