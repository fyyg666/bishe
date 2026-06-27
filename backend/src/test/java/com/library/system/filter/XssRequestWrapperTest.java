package com.library.system.filter;

import com.library.system.base.BaseTest;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * XssRequestWrapper 单元测试
 * <p>
 * XssRequestWrapper 是请求体级别的 XSS 防线（SEC-005）：对 JSON body 递归过滤
 * 所有字符串值，并对 getParameter/getHeader 做过滤。其递归 JSON 过滤、迭代去标签、
 * 协议/事件处理器正则删除逻辑此前零覆盖。任何分支回归 = 存储型 XSS。
 * 本测试覆盖嵌套对象、数组、参数与请求头的过滤，确保危险内容被剥离而正常内容保留。
 */
@DisplayName("XssRequestWrapper 单元测试")
class XssRequestWrapperTest extends BaseTest {

    private HttpServletRequest mockRequest(String body, String contentType) throws IOException {
        HttpServletRequest mock = mock(HttpServletRequest.class);
        byte[] bytes = (body == null ? "" : body).getBytes(StandardCharsets.UTF_8);
        when(mock.getInputStream()).thenReturn(servletInputStream(bytes));
        if (contentType != null) {
            when(mock.getHeader("Content-Type")).thenReturn(contentType);
        }
        return mock;
    }

    private ServletInputStream servletInputStream(byte[] bytes) {
        ByteArrayInputStream bais = new ByteArrayInputStream(bytes);
        return new ServletInputStream() {
            @Override
            public boolean isFinished() { return bais.available() == 0; }

            @Override
            public boolean isReady() { return true; }

            @Override
            public void setReadListener(ReadListener listener) { }

            @Override
            public int read() { return bais.read(); }
        };
    }

    private String readBody(XssRequestWrapper wrapper) throws IOException {
        return new String(wrapper.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }

    @Nested
    @DisplayName("JSON body 递归过滤")
    class JsonBodyTests {

        @Test
        @DisplayName("顶层字符串值中的 <script> 应被剥离")
        void topLevelScript_shouldBeStripped() throws IOException {
            String body = "{\"name\":\"<script>alert(1)</script>\"}";
            XssRequestWrapper wrapper = new XssRequestWrapper(mockRequest(body, "application/json"));

            String filtered = readBody(wrapper);
            assertFalse(filtered.contains("<script>"), "过滤后不应包含 <script>");
            assertTrue(filtered.contains("alert(1)"), "非危险文本应保留");
        }

        @Test
        @DisplayName("嵌套对象中的 onerror 事件处理器应被剥离")
        void nestedObjectOnerror_shouldBeStripped() throws IOException {
            String body = "{\"outer\":{\"inner\":\"<img src=x onerror=alert(1)>\"}}";
            XssRequestWrapper wrapper = new XssRequestWrapper(mockRequest(body, "application/json"));

            String filtered = readBody(wrapper);
            // Hutool 的 HtmlUtil.filter 保留白名单内的 <img> 标签但剥离 onerror 等事件处理器；
            // XSS 真正的防护点是事件处理器被移除，使其无法触发脚本执行。
            assertFalse(filtered.contains("onerror"), "嵌套值中的 onerror 事件处理器应被剥离");
            assertFalse(filtered.contains("onerror=alert"), "onerror=alert 载荷应被中和");
        }

        @Test
        @DisplayName("数组中的字符串元素应被逐项过滤")
        void arrayElements_shouldBeFiltered() throws IOException {
            String body = "{\"list\":[\"<script>x</script>\",\"safe-value\"]}";
            XssRequestWrapper wrapper = new XssRequestWrapper(mockRequest(body, "application/json"));

            String filtered = readBody(wrapper);
            assertFalse(filtered.contains("<script>"), "数组中的 script 应被剥离");
            assertTrue(filtered.contains("safe-value"), "安全值应原样保留");
        }

        @Test
        @DisplayName("javascript: 协议应被移除")
        void javascriptProtocol_shouldBeRemoved() throws IOException {
            String body = "{\"url\":\"javascript:alert(1)\"}";
            XssRequestWrapper wrapper = new XssRequestWrapper(mockRequest(body, "application/json"));

            String filtered = readBody(wrapper);
            assertFalse(filtered.contains("javascript:"), "javascript: 协议应被移除");
        }

        @Test
        @DisplayName("非字符串值（数字/布尔）不应被破坏")
        void nonStringValues_shouldBePreserved() throws IOException {
            String body = "{\"id\":123,\"active\":true,\"name\":\"ok\"}";
            XssRequestWrapper wrapper = new XssRequestWrapper(mockRequest(body, "application/json"));

            String filtered = readBody(wrapper);
            assertTrue(filtered.contains("\"id\":123"), "数字应原样保留");
            assertTrue(filtered.contains("\"active\":true"), "布尔应原样保留");
        }
    }

    @Nested
    @DisplayName("参数与请求头过滤")
    class ParameterAndHeaderTests {

        @Test
        @DisplayName("getParameter 应对返回值做 XSS 过滤")
        void getParameter_shouldFilter() throws IOException {
            HttpServletRequest mock = mockRequest("", null);
            when(mock.getParameter("q")).thenReturn("<script>alert(1)</script>");
            XssRequestWrapper wrapper = new XssRequestWrapper(mock);

            String value = wrapper.getParameter("q");
            assertNotEquals("<script>alert(1)</script>", value, "原值不应原样返回");
            assertFalse(value.contains("<script>"));
        }

        @Test
        @DisplayName("getParameterValues 应对每个值做过滤")
        void getParameterValues_shouldFilterEach() throws IOException {
            HttpServletRequest mock = mockRequest("", null);
            when(mock.getParameterValues("tags")).thenReturn(
                    new String[]{"<script>x</script>", "normal"});
            XssRequestWrapper wrapper = new XssRequestWrapper(mock);

            String[] values = wrapper.getParameterValues("tags");
            assertNotNull(values);
            assertEquals(2, values.length);
            assertFalse(values[0].contains("<script>"));
            assertEquals("normal", values[1]);
        }

        @Test
        @DisplayName("getParameterValues 返回 null 时应保持 null")
        void getParameterValues_null_shouldReturnNull() throws IOException {
            HttpServletRequest mock = mockRequest("", null);
            when(mock.getParameterValues("missing")).thenReturn(null);
            XssRequestWrapper wrapper = new XssRequestWrapper(mock);

            assertNull(wrapper.getParameterValues("missing"));
        }

        @Test
        @DisplayName("getHeader 应对返回值做过滤")
        void getHeader_shouldFilter() throws IOException {
            HttpServletRequest mock = mockRequest("", null);
            when(mock.getHeader("X-Custom")).thenReturn("<iframe src=evil>");
            XssRequestWrapper wrapper = new XssRequestWrapper(mock);

            String value = wrapper.getHeader("X-Custom");
            assertFalse(value.contains("<iframe"), "iframe 标签应被剥离");
        }

        @Test
        @DisplayName("getParameterMap 应过滤所有参数值")
        void getParameterMap_shouldFilterAll() throws IOException {
            HttpServletRequest mock = mockRequest("", null);
            when(mock.getParameterMap()).thenReturn(
                    Map.of("q", new String[]{"<script>x</script>"}));
            XssRequestWrapper wrapper = new XssRequestWrapper(mock);

            Map<String, String[]> map = wrapper.getParameterMap();
            assertNotNull(map.get("q"));
            assertFalse(map.get("q")[0].contains("<script>"));
        }
    }
}
