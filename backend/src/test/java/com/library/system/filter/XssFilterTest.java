package com.library.system.filter;

import com.library.system.base.BaseTest;
import com.library.system.security.SecurityAuditLogger;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * XssFilter / XssRequestWrapper 单元测试
 * <p>
 * XSS 过滤是入口层关键安全控制：参数、Header、JSON Body 均需被覆盖。
 * 此前 P2-013 修复将白名单从前缀匹配收紧为精确匹配，且 SEC-005 新增 JSON Body
 * 递归过滤逻辑，二者均为高敏感回归点，必须有测试守护。
 * </p>
 */
@DisplayName("XssFilter / XssRequestWrapper 单元测试")
class XssFilterTest extends BaseTest {

    // ==================== isSafe 静态方法 ====================

    @Nested
    @DisplayName("XssFilter.isSafe 静态安全检测")
    class IsSafeTests {

        @Test
        void isSafe_blank_shouldReturnTrue() {
            assertTrue(XssFilter.isSafe(null));
            assertTrue(XssFilter.isSafe(""));
            assertTrue(XssFilter.isSafe("   "));
        }

        @Test
        void isSafe_normalText_shouldReturnTrue() {
            assertTrue(XssFilter.isSafe("hello world"));
            assertTrue(XssFilter.isSafe("《红楼梦》第三回 - 曹雪芹"));
            assertTrue(XssFilter.isSafe("isbn=9787111111111"));
        }

        @Test
        void isSafe_scriptTag_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("<script>alert(1)</script>"));
        }

        @Test
        void isSafe_javascriptProtocol_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("javascript:alert(document.cookie)"));
        }

        @Test
        void isSafe_vbscriptProtocol_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("vbscript:msgbox('x')"));
        }

        @Test
        void isSafe_dangerousTagIframe_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("<iframe src='evil.com'>"));
        }

        @Test
        void isSafe_eventHandlerInAttribute_shouldReturnFalse() {
            // 事件处理器模式：onerror= 检测
            assertFalse(XssFilter.isSafe("<img src=x onerror=alert(1)>"));
        }

        @Test
        void isSafe_caseInsensitive_shouldDetectUppercaseScript() {
            // 关键回归点：大小写不敏感
            assertFalse(XssFilter.isSafe("<SCRIPT>alert(1)</SCRIPT>"));
            assertFalse(XssFilter.isSafe("JAVASCRIPT:alert(1)"));
        }
    }

    // ==================== doFilterInternal 流程 ====================

    @Nested
    @DisplayName("doFilterInternal 过滤流程")
    class DoFilterInternalTests {

        private XssFilter xssFilter;
        private SecurityAuditLogger securityAuditLogger;
        private HttpServletRequest request;
        private HttpServletResponse response;
        private FilterChain filterChain;

        @BeforeEach
        void setUp() {
            securityAuditLogger = mock(SecurityAuditLogger.class);
            xssFilter = new XssFilter(securityAuditLogger);
            request = mock(HttpServletRequest.class);
            response = new MockHttpServletResponse();
            filterChain = mock(FilterChain.class);

            // 默认非 OPTIONS、contextPath 为空
            lenient().when(request.getMethod()).thenReturn("GET");
            lenient().when(request.getContextPath()).thenReturn("");
            lenient().when(request.getRequestURI()).thenReturn("/api/books");
        }

        @Test
        void doFilter_whitelistedActuatorHealth_shouldBypassFiltering() throws Exception {
            when(request.getRequestURI()).thenReturn("/actuator/health");
            when(request.getParameterMap()).thenReturn(Map.of());

            xssFilter.doFilterInternal(request, response, filterChain);

            // 关键回归点：白名单仅精确匹配，必须 NOT 经过 XssRequestWrapper 包装
            verify(filterChain).doFilter(same(request), any());
            verify(securityAuditLogger, never()).logXssDetection(anyString(), anyString(), anyString());
        }

        @Test
        void doFilter_whitelistShouldNotMatchByPrefix_regressionGuard() throws Exception {
            // P2-013：移除前缀匹配，避免 /actuator/health/anything 也被放过
            when(request.getRequestURI()).thenReturn("/actuator/health/extra");
            when(request.getParameterMap()).thenReturn(Map.of());
            // 非白名单：应进入包装路径
            when(request.getInputStream()).thenReturn(
                    newDelegatingServletInputStream(new byte[0]));

            xssFilter.doFilterInternal(request, response, filterChain);

            // 应当包装请求（而非原请求直接放行）
            verify(filterChain).doFilter(isA(XssRequestWrapper.class), any());
        }

        @Test
        void doFilter_optionsRequest_shouldStillProcessIfInvoked() throws Exception {
            // 关键回归点：shouldNotFilter 才负责跳过 OPTIONS，doFilterInternal 自身不感知 method
            // 这里验证 doFilterInternal 在 GET 等普通请求下能正常处理空参数列表
            when(request.getMethod()).thenReturn("OPTIONS");
            when(request.getParameterMap()).thenReturn(Map.of());
            when(request.getInputStream()).thenReturn(emptyInputStream());

            xssFilter.doFilterInternal(request, response, filterChain);

            verify(filterChain).doFilter(isA(XssRequestWrapper.class), any());
        }

        @Test
        void shouldNotFilter_optionsMethod_shouldReturnTrue() {
            when(request.getMethod()).thenReturn("OPTIONS");
            assertTrue(xssFilter.shouldNotFilter(request));
        }

        @Test
        void shouldNotFilter_getMethod_shouldReturnFalse() {
            when(request.getMethod()).thenReturn("GET");
            assertFalse(xssFilter.shouldNotFilter(request));
        }

        @Test
        void doFilter_unsafeParam_shouldReturn400AndLog() throws Exception {
            Map<String, String[]> params = new HashMap<>();
            params.put("q", new String[]{"<script>alert(1)</script>"});
            when(request.getParameterMap()).thenReturn(params);

            xssFilter.doFilterInternal(request, response, filterChain);

            assertEquals(400, response.getStatus());
            verify(securityAuditLogger).logXssDetection(eq("/api/books"), eq("q"),
                    contains("<script>"));
            verify(filterChain, never()).doFilter(any(), any());
        }

        @Test
        void doFilter_safeParam_shouldWrapRequestAndContinueChain() throws Exception {
            Map<String, String[]> params = new HashMap<>();
            params.put("q", new String[]{"红楼梦"});
            when(request.getParameterMap()).thenReturn(params);
            when(request.getInputStream()).thenReturn(
                    newDelegatingServletInputStream(new byte[0]));

            xssFilter.doFilterInternal(request, response, filterChain);

            verify(filterChain).doFilter(isA(XssRequestWrapper.class), any());
            verify(securityAuditLogger, never()).logXssDetection(anyString(), anyString(), anyString());
        }

        @Test
        void doFilter_multipleParamValues_partialUnsafe_shouldBlock() throws Exception {
            Map<String, String[]> params = new HashMap<>();
            params.put("tags", new String[]{"safe", "<iframe src=evil>"});
            when(request.getParameterMap()).thenReturn(params);

            xssFilter.doFilterInternal(request, response, filterChain);

            assertEquals(400, response.getStatus());
            verify(securityAuditLogger).logXssDetection(eq("/api/books"), eq("tags"),
                    contains("<iframe"));
        }
    }

    // ==================== XssRequestWrapper 过滤行为 ====================

    @Nested
    @DisplayName("XssRequestWrapper 参数与 Body 过滤")
    class WrapperFilteringTests {

        private HttpServletRequest mockRequest;

        @BeforeEach
        void setUp() {
            mockRequest = mock(HttpServletRequest.class);
            lenient().when(mockRequest.getContextPath()).thenReturn("");
            lenient().when(mockRequest.getRequestURI()).thenReturn("/api/books");
        }

        @Test
        void getParameter_shouldStripScriptTag() throws Exception {
            when(mockRequest.getParameter("comment")).thenReturn("<script>alert('xss')</script>");
            when(mockRequest.getInputStream()).thenReturn(emptyInputStream());

            XssRequestWrapper wrapper = new XssRequestWrapper(mockRequest);

            String filtered = wrapper.getParameter("comment");
            assertNotNull(filtered);
            assertFalse(filtered.toLowerCase().contains("<script"));
            assertFalse(filtered.toLowerCase().contains("javascript"));
        }

        @Test
        void getParameter_nullValue_shouldReturnNull() throws Exception {
            when(mockRequest.getParameter("absent")).thenReturn(null);
            when(mockRequest.getInputStream()).thenReturn(emptyInputStream());

            XssRequestWrapper wrapper = new XssRequestWrapper(mockRequest);
            assertNull(wrapper.getParameter("absent"));
        }

        @Test
        void getParameterValues_shouldFilterEachValue() throws Exception {
            when(mockRequest.getParameterValues("tags"))
                    .thenReturn(new String[]{"<script>1</script>", "safe-tag", "javascript:bad()"});
            when(mockRequest.getInputStream()).thenReturn(emptyInputStream());

            XssRequestWrapper wrapper = new XssRequestWrapper(mockRequest);

            String[] filtered = wrapper.getParameterValues("tags");
            assertNotNull(filtered);
            assertEquals(3, filtered.length);
            for (String v : filtered) {
                assertNotNull(v);
                assertFalse(v.toLowerCase().contains("<script"));
                assertFalse(v.toLowerCase().contains("javascript"));
            }
        }

        @Test
        void getParameterValues_nullArray_shouldReturnNull() throws Exception {
            when(mockRequest.getParameterValues("missing")).thenReturn(null);
            when(mockRequest.getInputStream()).thenReturn(emptyInputStream());

            XssRequestWrapper wrapper = new XssRequestWrapper(mockRequest);
            assertNull(wrapper.getParameterValues("missing"));
        }

        @Test
        void getHeader_shouldFilterDangerousContent() throws Exception {
            when(mockRequest.getHeader("X-Custom")).thenReturn("<img src=x onerror=alert(1)>");
            when(mockRequest.getInputStream()).thenReturn(emptyInputStream());

            XssRequestWrapper wrapper = new XssRequestWrapper(mockRequest);
            String filtered = wrapper.getHeader("X-Custom");
            assertNotNull(filtered);
            assertFalse(filtered.toLowerCase().contains("onerror"));
        }

        @Test
        void getParameterMap_shouldFilterAllValues() throws Exception {
            Map<String, String[]> original = new HashMap<>();
            original.put("a", new String[]{"<script>1</script>"});
            original.put("b", new String[]{"normal"});
            when(mockRequest.getParameterMap()).thenReturn(original);
            when(mockRequest.getInputStream()).thenReturn(emptyInputStream());

            XssRequestWrapper wrapper = new XssRequestWrapper(mockRequest);
            Map<String, String[]> filtered = wrapper.getParameterMap();

            assertEquals(2, filtered.size());
            assertNotNull(filtered.get("a")[0]);
            assertFalse(filtered.get("a")[0].toLowerCase().contains("<script"));
            assertEquals("normal", filtered.get("b")[0]);
        }
    }

    // ==================== JSON Body 过滤（SEC-005 关键回归点） ====================

    @Nested
    @DisplayName("JSON Body 过滤（SEC-005 回归守护）")
    class JsonBodyFilteringTests {

        @Test
        void jsonBody_flatStringValues_shouldBeFiltered() throws Exception {
            String body = "{\"name\":\"<script>alert(1)</script>\",\"age\":18}";
            XssRequestWrapper wrapper = buildJsonWrapper(body);

            String filtered = readBody(wrapper);
            assertFalse(filtered.toLowerCase().contains("<script"));
            // 数值类型不应被破坏
            assertTrue(filtered.contains("\"age\":18"));
        }

        @Test
        void jsonBody_nestedObject_shouldRecursivelyFilter() throws Exception {
            String body = "{\"outer\":{\"inner\":\"<iframe src=evil>\"}}";
            XssRequestWrapper wrapper = buildJsonWrapper(body);

            String filtered = readBody(wrapper);
            assertFalse(filtered.toLowerCase().contains("<iframe"));
        }

        @Test
        void jsonBody_arrayWithStrings_shouldFilterEachElement() throws Exception {
            String body = "{\"tags\":[\"<script>1</script>\",\"safe\"]}";
            XssRequestWrapper wrapper = buildJsonWrapper(body);

            String filtered = readBody(wrapper);
            assertFalse(filtered.toLowerCase().contains("<script"));
            assertTrue(filtered.contains("\"safe\""));
        }

        @Test
        void jsonBody_malformedJson_shouldFallbackToStringFilter() throws Exception {
            // 非法 JSON：filterJsonBody 应捕获异常并退化为字符串过滤
            String body = "{not valid json <script>alert(1)</script>}";
            XssRequestWrapper wrapper = buildJsonWrapper(body);

            String filtered = readBody(wrapper);
            assertFalse(filtered.toLowerCase().contains("<script"));
        }

        @Test
        void jsonBody_emptyOrNullContent_shouldNotThrow() throws Exception {
            // 空白 body 不应崩溃
            XssRequestWrapper wrapper = buildJsonWrapper("");
            assertDoesNotThrow(() -> readBody(wrapper));
        }

        @Test
        void getInputStream_nonJsonRequest_shouldUseSuperStream() throws Exception {
            // 非 application/json 请求体不走 JSON 过滤分支
            HttpServletRequest mockRequest = mock(HttpServletRequest.class);
            when(mockRequest.getHeader("Content-Type")).thenReturn("application/x-www-form-urlencoded");
            when(mockRequest.getInputStream()).thenReturn(emptyInputStream());

            XssRequestWrapper wrapper = new XssRequestWrapper(mockRequest);
            // 应当直接调用 super.getInputStream()，不抛异常即可
            assertNotNull(wrapper.getInputStream());
        }
    }

    // ==================== 辅助方法 ====================

    private static jakarta.servlet.ServletInputStream emptyInputStream() {
        return newDelegatingServletInputStream(new byte[0]);
    }

    private static jakarta.servlet.ServletInputStream newDelegatingServletInputStream(byte[] bytes) {
        ByteArrayInputStream bais = new ByteArrayInputStream(bytes);
        return new jakarta.servlet.ServletInputStream() {
            @Override public boolean isFinished() { return bais.available() == 0; }
            @Override public boolean isReady() { return true; }
            @Override public void setReadListener(jakarta.servlet.ReadListener l) { }
            @Override public int read() throws IOException { return bais.read(); }
        };
    }

    private static XssRequestWrapper buildJsonWrapper(String body) throws IOException {
        HttpServletRequest mockRequest = mock(HttpServletRequest.class);
        when(mockRequest.getHeader("Content-Type")).thenReturn("application/json");
        when(mockRequest.getInputStream()).thenReturn(
                newDelegatingServletInputStream(body.getBytes(StandardCharsets.UTF_8)));
        return new XssRequestWrapper(mockRequest);
    }

    private static String readBody(XssRequestWrapper wrapper) throws IOException {
        byte[] buffer = new byte[4096];
        int total = 0;
        var is = wrapper.getInputStream();
        int n;
        while ((n = is.read()) != -1) {
            if (total >= buffer.length) break;
            buffer[total++] = (byte) n;
        }
        return new String(buffer, 0, total, StandardCharsets.UTF_8);
    }
}
