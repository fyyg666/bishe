package com.library.system.filter;

import com.library.system.base.BaseTest;
import com.library.system.security.SecurityAuditLogger;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.BufferedReader;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * XssFilter + XssRequestWrapper 单元测试
 *
 * 覆盖风险点：
 * - XssFilter.isSafe() 是全局安全防线的第一道关卡，pattern 匹配分支多且无测试
 * - doFilterInternal 的白名单/拒绝/包装三路分支此前无测试
 * - XssRequestWrapper 对 JSON body 的递归过滤（嵌套对象/数组）此前无测试
 * - 错误的 XSS 过滤会导致攻击绕过或合法请求被拒
 */
@DisplayName("XssFilter / XssRequestWrapper XSS 安全过滤测试")
class XssFilterTest extends BaseTest {

    @Mock
    private SecurityAuditLogger securityAuditLogger;

    @InjectMocks
    private XssFilter xssFilter;

    // ========================================================================
    // isSafe 静态方法 — pattern 匹配分支覆盖
    // ========================================================================
    @Nested
    @DisplayName("isSafe 静态方法")
    class IsSafeTests {

        @Test
        @DisplayName("null 应视为安全")
        void isSafe_null_returnsTrue() {
            assertTrue(XssFilter.isSafe(null));
        }

        @Test
        @DisplayName("空字符串应视为安全")
        void isSafe_empty_returnsTrue() {
            assertTrue(XssFilter.isSafe(""));
        }

        @Test
        @DisplayName("纯空白应视为安全")
        void isSafe_blank_returnsTrue() {
            assertTrue(XssFilter.isSafe("   "));
        }

        @Test
        @DisplayName("普通文本应视为安全")
        void isSafe_plainText_returnsTrue() {
            assertTrue(XssFilter.isSafe("正常书名"));
            assertTrue(XssFilter.isSafe("hello world 123"));
        }

        @Test
        @DisplayName("<script> 标签应视为不安全")
        void isSafe_scriptTag_returnsFalse() {
            assertFalse(XssFilter.isSafe("<script>alert(1)</script>"));
        }

        @Test
        @DisplayName("javascript: 协议应视为不安全")
        void isSafe_javascriptProtocol_returnsFalse() {
            assertFalse(XssFilter.isSafe("javascript:alert(1)"));
        }

        @Test
        @DisplayName("vbscript: 协议应视为不安全")
        void isSafe_vbscriptProtocol_returnsFalse() {
            assertFalse(XssFilter.isSafe("vbscript:msgbox(1)"));
        }

        @Test
        @DisplayName("onerror 事件处理器（空格前缀）应视为不安全")
        void isSafe_onerrorWithSpace_returnsFalse() {
            assertFalse(XssFilter.isSafe("img src=x onerror=alert(1)"));
        }

        @Test
        @DisplayName("onload 事件处理器（空格前缀）应视为不安全")
        void isSafe_onloadWithSpace_returnsFalse() {
            assertFalse(XssFilter.isSafe("<body onload=alert(1)>"));
        }

        @Test
        @DisplayName("<iframe> 标签应视为不安全")
        void isSafe_iframeTag_returnsFalse() {
            assertFalse(XssFilter.isSafe("<iframe src='evil.com'>"));
        }

        @Test
        @DisplayName("<meta> 标签应视为不安全")
        void isSafe_metaTag_returnsFalse() {
            assertFalse(XssFilter.isSafe("<meta http-equiv='refresh'>"));
        }

        @Test
        @DisplayName("<style> 标签应视为不安全")
        void isSafe_styleTag_returnsFalse() {
            assertFalse(XssFilter.isSafe("<style>body{}</style>"));
        }

        @Test
        @DisplayName("<form> 标签应视为不安全")
        void isSafe_formTag_returnsFalse() {
            assertFalse(XssFilter.isSafe("<form action='evil'>"));
        }

        @Test
        @DisplayName("<input> 标签应视为不安全")
        void isSafe_inputTag_returnsFalse() {
            assertFalse(XssFilter.isSafe("<input type='text'>"));
        }

        @Test
        @DisplayName("<object> 标签应视为不安全")
        void isSafe_objectTag_returnsFalse() {
            assertFalse(XssFilter.isSafe("<object data='evil'>"));
        }

        @Test
        @DisplayName("<embed> 标签应视为不安全")
        void isSafe_embedTag_returnsFalse() {
            assertFalse(XssFilter.isSafe("<embed src='evil'>"));
        }

        @Test
        @DisplayName("<textarea> 标签应视为不安全")
        void isSafe_textareaTag_returnsFalse() {
            assertFalse(XssFilter.isSafe("<textarea>content</textarea>"));
        }

        @Test
        @DisplayName("<link> 标签应视为不安全")
        void isSafe_linkTag_returnsFalse() {
            assertFalse(XssFilter.isSafe("<link rel='stylesheet' href='evil'>"));
        }

        @Test
        @DisplayName("大写 SCRIPT 标签也应被检测（大小写不敏感）")
        void isSafe_uppercaseScript_returnsFalse() {
            assertFalse(XssFilter.isSafe("<SCRIPT>alert(1)</SCRIPT>"));
        }
    }

    // ========================================================================
    // doFilterInternal — 过滤器主流程
    // ========================================================================
    @Nested
    @DisplayName("doFilterInternal 过滤器主流程")
    class DoFilterInternalTests {

        @Test
        @DisplayName("白名单路径应跳过过滤，直接放行原始请求")
        void doFilter_whitelistPath_skipsFilter() throws Exception {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setRequestURI("/api/v1/actuator/health");
            request.setContextPath("/api/v1");
            request.setMethod("GET");
            MockHttpServletResponse response = new MockHttpServletResponse();
            FilterChain filterChain = mock(FilterChain.class);

            xssFilter.doFilterInternal(request, response, filterChain);

            verify(filterChain).doFilter(same(request), same(response));
            assertNotEquals(400, response.getStatus());
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("包含script标签的参数应返回400并记录审计日志")
        void doFilter_unsafeScriptParam_returns400() throws Exception {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setRequestURI("/api/v1/books");
            request.setContextPath("/api/v1");
            request.setMethod("POST");
            request.setParameter("name", "<script>alert(1)</script>");
            MockHttpServletResponse response = new MockHttpServletResponse();
            FilterChain filterChain = mock(FilterChain.class);

            xssFilter.doFilterInternal(request, response, filterChain);

            assertEquals(400, response.getStatus());
            verify(filterChain, never()).doFilter(any(), any());
            verify(securityAuditLogger)
                    .logXssDetection(eq("/api/v1/books"), eq("name"), anyString());
        }

        @Test
        @DisplayName("安全参数应通过过滤并包装为 XssRequestWrapper")
        void doFilter_safeParam_wrapsAndForwards() throws Exception {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setRequestURI("/api/v1/books");
            request.setContextPath("/api/v1");
            request.setMethod("POST");
            request.setParameter("name", "正常书名");
            MockHttpServletResponse response = new MockHttpServletResponse();
            FilterChain filterChain = mock(FilterChain.class);

            xssFilter.doFilterInternal(request, response, filterChain);

            assertNotEquals(400, response.getStatus());
            // filterChain 应被调用，且参数应为 XssRequestWrapper（而非原始 request）
            verify(filterChain).doFilter(argThat(req -> req instanceof XssRequestWrapper), eq(response));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("多个参数中有一个不安全应整体拒绝")
        void doFilter_oneUnsafeAmongMultiple_returns400() throws Exception {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setRequestURI("/api/v1/books");
            request.setContextPath("/api/v1");
            request.setMethod("POST");
            request.setParameter("title", "正常标题");
            request.setParameter("desc", "<iframe src='evil'>");
            MockHttpServletResponse response = new MockHttpServletResponse();
            FilterChain filterChain = mock(FilterChain.class);

            xssFilter.doFilterInternal(request, response, filterChain);

            assertEquals(400, response.getStatus());
            verify(filterChain, never()).doFilter(any(), any());
        }
    }

    // ========================================================================
    // XssRequestWrapper — JSON body 递归过滤
    // ========================================================================
    @Nested
    @DisplayName("XssRequestWrapper JSON body 过滤")
    class XssRequestWrapperTests {

        @Test
        @DisplayName("JSON body 中的 script 标签应被过滤")
        void getReader_jsonBody_filtersScriptTag() throws Exception {
            String body = "{\"name\":\"<script>alert(1)</script>\"}";
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setContent(body.getBytes(StandardCharsets.UTF_8));
            request.setContentType("application/json");

            XssRequestWrapper wrapper = new XssRequestWrapper(request);
            String filteredBody;
            try (BufferedReader reader = wrapper.getReader()) {
                filteredBody = reader.lines().collect(Collectors.joining());
            }

            assertFalse(filteredBody.contains("<script"),
                    "过滤后不应包含 <script 标签: " + filteredBody);
        }

        @Test
        @DisplayName("嵌套 JSON 对象中的 script 应被递归过滤")
        void getReader_nestedJson_filtersScript() throws Exception {
            String body = "{\"outer\":{\"inner\":\"<script>bad</script>\"}}";
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setContent(body.getBytes(StandardCharsets.UTF_8));
            request.setContentType("application/json");

            XssRequestWrapper wrapper = new XssRequestWrapper(request);
            String filteredBody;
            try (BufferedReader reader = wrapper.getReader()) {
                filteredBody = reader.lines().collect(Collectors.joining());
            }

            assertFalse(filteredBody.contains("<script"),
                    "嵌套对象中的 <script 也应被过滤: " + filteredBody);
        }

        @Test
        @DisplayName("JSON 数组中的 script 应被过滤")
        void getReader_jsonArray_filtersScript() throws Exception {
            String body = "{\"tags\":[\"<script>x</script>\",\"normal\"]}";
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setContent(body.getBytes(StandardCharsets.UTF_8));
            request.setContentType("application/json");

            XssRequestWrapper wrapper = new XssRequestWrapper(request);
            String filteredBody;
            try (BufferedReader reader = wrapper.getReader()) {
                filteredBody = reader.lines().collect(Collectors.joining());
            }

            assertFalse(filteredBody.contains("<script"),
                    "数组中的 <script 也应被过滤: " + filteredBody);
        }

        @Test
        @DisplayName("javascript: 协议应被移除")
        void getReader_javascriptProtocol_removed() throws Exception {
            String body = "{\"url\":\"javascript:alert(1)\"}";
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setContent(body.getBytes(StandardCharsets.UTF_8));
            request.setContentType("application/json");

            XssRequestWrapper wrapper = new XssRequestWrapper(request);
            String filteredBody;
            try (BufferedReader reader = wrapper.getReader()) {
                filteredBody = reader.lines().collect(Collectors.joining());
            }

            assertFalse(filteredBody.toLowerCase().contains("javascript:"),
                    "javascript: 协议应被移除: " + filteredBody);
        }

        @Test
        @DisplayName("【缺陷确认】非 JSON 请求体调用 getReader() 抛 IllegalStateException")
        void getReader_nonJson_throwsDueToInputStreamAlreadyCalled() throws Exception {
            // 构造 XssRequestWrapper 时会调用 request.getInputStream() 缓存 body。
            // 当 contentType 非 JSON 时，getReader() 走 super.getReader() 分支，
            // 委托给原始 request.getReader()，但 ServletRequest 规范不允许
            // 在 getInputStream() 之后再调用 getReader()，因此抛 IllegalStateException。
            //
            // 影响：任何非 JSON POST/PUT 请求（如 multipart、text/plain）若下游调用
            // getReader()，将直接 500。当前控制器多用 @RequestBody + JSON，未触发；
            // 一旦引入其他内容类型控制器即暴露该缺陷。
            //
            // 修复建议：构造期不要直接调用 request.getInputStream()，或在 getReader()
            // 非 JSON 分支返回 new BufferedReader(new InputStreamReader(
            //     new ByteArrayInputStream(cachedBody), StandardCharsets.UTF_8))。
            String body = "plain text content";
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setContent(body.getBytes(StandardCharsets.UTF_8));
            request.setContentType("text/plain");

            XssRequestWrapper wrapper = new XssRequestWrapper(request);

            IllegalStateException ex = assertThrows(IllegalStateException.class,
                    wrapper::getReader);
            assertTrue(ex.getMessage().contains("getInputStream"),
                    "异常信息应指向 getInputStream 已被调用: " + ex.getMessage());
        }

        @Test
        @DisplayName("getParameter 应对 javascript: 协议进行过滤")
        void getParameter_filtersJavascriptProtocol() throws Exception {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setParameter("url", "javascript:alert(1)");

            XssRequestWrapper wrapper = new XssRequestWrapper(request);
            String result = wrapper.getParameter("url");

            assertNotNull(result);
            assertFalse(result.toLowerCase().contains("javascript:"),
                    "getParameter 应过滤 javascript: 协议: " + result);
        }

        @Test
        @DisplayName("getParameter 为 null 时应返回 null")
        void getParameter_nullValue_returnsNull() throws Exception {
            MockHttpServletRequest request = new MockHttpServletRequest();

            XssRequestWrapper wrapper = new XssRequestWrapper(request);
            assertNull(wrapper.getParameter("nonexistent"));
        }

        @Test
        @DisplayName("getHeader 应对危险内容进行过滤")
        void getHeader_filtersDangerousContent() throws Exception {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.addHeader("X-Custom", "javascript:alert(1)");

            XssRequestWrapper wrapper = new XssRequestWrapper(request);
            String result = wrapper.getHeader("X-Custom");

            assertNotNull(result);
            assertFalse(result.toLowerCase().contains("javascript:"),
                    "getHeader 应过滤 javascript: 协议: " + result);
        }

        @Test
        @DisplayName("getParameterValues 应对数组中每个值进行过滤")
        void getParameterValues_filtersEachValue() throws Exception {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.addParameter("tags", "normal");
            request.addParameter("tags", "javascript:alert(1)");

            XssRequestWrapper wrapper = new XssRequestWrapper(request);
            String[] values = wrapper.getParameterValues("tags");

            assertNotNull(values);
            assertEquals(2, values.length);
            assertFalse(values[0].toLowerCase().contains("javascript:"));
            assertFalse(values[1].toLowerCase().contains("javascript:"));
        }

        @Test
        @DisplayName("getParameterValues 不存在的参数应返回 null")
        void getParameterValues_nonexistent_returnsNull() throws Exception {
            MockHttpServletRequest request = new MockHttpServletRequest();

            XssRequestWrapper wrapper = new XssRequestWrapper(request);
            assertNull(wrapper.getParameterValues("nonexistent"));
        }
    }
}
