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
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * {@link XssRequestWrapper} 单元测试
 * <p>
 * 该包装器是系统的 XSS 防御边界，对所有进入 Controller 的参数、Header、JSON body
 * 进行净化。任何过滤逻辑回归都可能直接导致存储型/反射型 XSS。
 * 本测试覆盖参数、Header、JSON body（含嵌套对象与数组）的过滤契约，
 * 以及 {@code javascript:}、事件处理器、{@code expression()} 等危险模式的剥离。
 * </p>
 */
@DisplayName("XssRequestWrapper XSS 过滤测试")
class XssRequestWrapperTest extends BaseTest {

    /**
     * 构造一个被 mock 的 HttpServletRequest，其 InputStream 返回给定的 body 字节，
     * Content-Type 头返回给定的 contentType（可为 null）。
     */
    private HttpServletRequest mockRequest(String body, String contentType) throws IOException {
        HttpServletRequest request = mock(HttpServletRequest.class);
        byte[] bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        when(request.getInputStream()).thenReturn(servletInputStreamFrom(bytes));
        if (contentType != null) {
            when(request.getHeader("Content-Type")).thenReturn(contentType);
        }
        return request;
    }

    private ServletInputStream servletInputStreamFrom(byte[] data) {
        ByteArrayInputStream bais = new ByteArrayInputStream(data);
        return new ServletInputStream() {
            @Override
            public boolean isFinished() {
                return bais.available() == 0;
            }

            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void setReadListener(ReadListener listener) {
                // no-op
            }

            @Override
            public int read() {
                return bais.read();
            }
        };
    }

    private static String readAll(ServletInputStream stream) throws IOException {
        return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
    }

    // ==================== getParameter ====================
    @Nested
    @DisplayName("getParameter: 单值参数过滤")
    class GetParameterTest {

        @Test
        @DisplayName("null 参数原样返回 null")
        void getParameter_nullValue_shouldReturnNull() throws IOException {
            HttpServletRequest req = mockRequest("", null);
            when(req.getParameter("name")).thenReturn(null);

            XssRequestWrapper wrapper = new XssRequestWrapper(req);
            assertNull(wrapper.getParameter("name"));
        }

        @Test
        @DisplayName("正常参数原样返回")
        void getParameter_normalValue_shouldReturnUnchanged() throws IOException {
            HttpServletRequest req = mockRequest("", null);
            when(req.getParameter("name")).thenReturn("张三");

            XssRequestWrapper wrapper = new XssRequestWrapper(req);
            assertEquals("张三", wrapper.getParameter("name"));
        }

        @Test
        @DisplayName("script 标签被剥离/转义，结果不含 <script")
        void getParameter_scriptTag_shouldBeSanitized() throws IOException {
            HttpServletRequest req = mockRequest("", null);
            when(req.getParameter("name")).thenReturn("<script>alert(1)</script>");

            XssRequestWrapper wrapper = new XssRequestWrapper(req);
            String result = wrapper.getParameter("name");
            assertFalse(result.toLowerCase().contains("<script"),
                    "过滤后不应再包含 <script 标签: " + result);
        }

        @Test
        @DisplayName("javascript: 协议被剥离")
        void getParameter_javascriptProtocol_shouldBeStripped() throws IOException {
            HttpServletRequest req = mockRequest("", null);
            when(req.getParameter("url")).thenReturn("javascript:alert(1)");

            XssRequestWrapper wrapper = new XssRequestWrapper(req);
            String result = wrapper.getParameter("url");
            assertFalse(result.toLowerCase().contains("javascript:"),
                    "过滤后不应再包含 javascript: 协议: " + result);
        }

        @Test
        @DisplayName("onerror= 事件处理器被剥离")
        void getParameter_eventHandler_shouldBeStripped() throws IOException {
            HttpServletRequest req = mockRequest("", null);
            when(req.getParameter("html")).thenReturn("<img src=x onerror=alert(1)>");

            XssRequestWrapper wrapper = new XssRequestWrapper(req);
            String result = wrapper.getParameter("html");
            assertFalse(result.toLowerCase().contains("onerror="),
                    "过滤后不应再包含 onerror= 事件处理器: " + result);
        }

        @Test
        @DisplayName("expression() CSS 表达式被剥离")
        void getParameter_cssExpression_shouldBeStripped() throws IOException {
            HttpServletRequest req = mockRequest("", null);
            when(req.getParameter("style")).thenReturn("width:expression(alert(1))");

            XssRequestWrapper wrapper = new XssRequestWrapper(req);
            String result = wrapper.getParameter("style");
            assertFalse(result.toLowerCase().contains("expression("),
                    "过滤后不应再包含 expression(: " + result);
        }
    }

    // ==================== getParameterValues / getParameterMap ====================
    @Nested
    @DisplayName("getParameterValues / getParameterMap: 多值过滤")
    class GetParameterValuesTest {

        @Test
        @DisplayName("null 数组原样返回 null")
        void getParameterValues_null_shouldReturnNull() throws IOException {
            HttpServletRequest req = mockRequest("", null);
            when(req.getParameterValues("name")).thenReturn(null);

            XssRequestWrapper wrapper = new XssRequestWrapper(req);
            assertNull(wrapper.getParameterValues("name"));
        }

        @Test
        @DisplayName("多值数组中所有元素均被过滤")
        void getParameterValues_multipleValues_allFiltered() throws IOException {
            HttpServletRequest req = mockRequest("", null);
            when(req.getParameterValues("name")).thenReturn(
                    new String[]{"javascript:a", "<script>b</script>", "normal"});

            XssRequestWrapper wrapper = new XssRequestWrapper(req);
            String[] result = wrapper.getParameterValues("name");
            assertNotNull(result);
            assertEquals(3, result.length);
            assertFalse(result[0].toLowerCase().contains("javascript:"));
            assertFalse(result[1].toLowerCase().contains("<script"));
            assertEquals("normal", result[2]);
        }

        @Test
        @DisplayName("getParameterMap 中每个值均被过滤")
        void getParameterMap_allValuesFiltered() throws IOException {
            HttpServletRequest req = mockRequest("", null);
            Map<String, String[]> paramMap = new LinkedHashMap<>();
            paramMap.put("a", new String[]{"javascript:evil"});
            paramMap.put("b", new String[]{"normal", "<script>x</script>"});
            when(req.getParameterMap()).thenReturn(Collections.unmodifiableMap(paramMap));

            XssRequestWrapper wrapper = new XssRequestWrapper(req);
            Map<String, String[]> result = wrapper.getParameterMap();
            assertFalse(result.get("a")[0].toLowerCase().contains("javascript:"));
            assertEquals("normal", result.get("b")[0]);
            assertFalse(result.get("b")[1].toLowerCase().contains("<script"));
        }
    }

    // ==================== getHeader ====================
    @Nested
    @DisplayName("getHeader: 请求头过滤")
    class GetHeaderTest {

        @Test
        @DisplayName("null 头原样返回 null")
        void getHeader_nullValue_shouldReturnNull() throws IOException {
            HttpServletRequest req = mockRequest("", null);
            when(req.getHeader("X-Custom")).thenReturn(null);

            XssRequestWrapper wrapper = new XssRequestWrapper(req);
            assertNull(wrapper.getHeader("X-Custom"));
        }

        @Test
        @DisplayName("含 javascript: 的头被过滤")
        void getHeader_javascript_shouldBeStripped() throws IOException {
            HttpServletRequest req = mockRequest("", null);
            when(req.getHeader("X-Custom")).thenReturn("javascript:alert(1)");

            XssRequestWrapper wrapper = new XssRequestWrapper(req);
            String result = wrapper.getHeader("X-Custom");
            assertFalse(result.toLowerCase().contains("javascript:"));
        }
    }

    // ==================== getInputStream (JSON body) ====================
    @Nested
    @DisplayName("getInputStream: JSON body 递归过滤")
    class GetInputStreamTest {

        @Test
        @DisplayName("顶层字符串值中的 javascript: 被剥离")
        void getInputStream_topLevelString_shouldBeFiltered() throws IOException {
            String body = "{\"name\":\"javascript:evil\",\"age\":30}";
            HttpServletRequest req = mockRequest(body, "application/json");

            XssRequestWrapper wrapper = new XssRequestWrapper(req);
            String filtered = readAll(wrapper.getInputStream());
            assertFalse(filtered.toLowerCase().contains("javascript:"),
                    "JSON body 顶层字符串中的 javascript: 应被剥离: " + filtered);
            assertTrue(filtered.contains("evil"), "非危险部分应保留: " + filtered);
            assertTrue(filtered.contains("\"age\":30"), "非字符串值应原样保留: " + filtered);
        }

        @Test
        @DisplayName("嵌套 JSON 对象中的字符串值被递归过滤")
        void getInputStream_nestedObject_shouldBeRecursivelyFiltered() throws IOException {
            String body = "{\"outer\":{\"inner\":\"javascript:bad\"}}";
            HttpServletRequest req = mockRequest(body, "application/json");

            XssRequestWrapper wrapper = new XssRequestWrapper(req);
            String filtered = readAll(wrapper.getInputStream());
            assertFalse(filtered.toLowerCase().contains("javascript:"),
                    "嵌套对象中的 javascript: 应被剥离: " + filtered);
            assertTrue(filtered.contains("bad"), "非危险部分应保留: " + filtered);
        }

        @Test
        @DisplayName("JSON 数组中的字符串元素被过滤，非字符串元素保留")
        void getInputStream_jsonArray_shouldFilterStringsOnly() throws IOException {
            String body = "{\"arr\":[\"javascript:a\",42,true,\"normal\"]}";
            HttpServletRequest req = mockRequest(body, "application/json");

            XssRequestWrapper wrapper = new XssRequestWrapper(req);
            String filtered = readAll(wrapper.getInputStream());
            assertFalse(filtered.toLowerCase().contains("javascript:"),
                    "数组中的 javascript: 应被剥离: " + filtered);
            assertTrue(filtered.contains("42"), "数字元素应保留: " + filtered);
            assertTrue(filtered.contains("true"), "布尔元素应保留: " + filtered);
            assertTrue(filtered.contains("normal"), "正常字符串应保留: " + filtered);
        }

        @Test
        @DisplayName("对象数组（数组中的 JSON 对象）中的字符串被递归过滤")
        void getInputStream_arrayOfObjects_shouldBeRecursivelyFiltered() throws IOException {
            String body = "{\"items\":[{\"k\":\"javascript:x\"},{\"k\":\"javascript:y\"}]}";
            HttpServletRequest req = mockRequest(body, "application/json");

            XssRequestWrapper wrapper = new XssRequestWrapper(req);
            String filtered = readAll(wrapper.getInputStream());
            assertFalse(filtered.toLowerCase().contains("javascript:"),
                    "对象数组中的 javascript: 应被剥离: " + filtered);
        }

        @Test
        @DisplayName("空 body 原样返回（不抛异常）")
        void getInputStream_emptyBody_shouldReturnEmpty() throws IOException {
            HttpServletRequest req = mockRequest("", "application/json");

            XssRequestWrapper wrapper = new XssRequestWrapper(req);
            String filtered = readAll(wrapper.getInputStream());
            assertNotNull(filtered);
        }
    }

    // ==================== getReader (JSON body) ====================
    @Nested
    @DisplayName("getReader: 通过 Reader 读取时同样进行过滤")
    class GetReaderTest {

        @Test
        @DisplayName("通过 getReader 读取 JSON 时 javascript: 被剥离")
        void getReader_jsonBody_shouldBeFiltered() throws IOException {
            String body = "{\"name\":\"javascript:evil\"}";
            HttpServletRequest req = mockRequest(body, "application/json");

            XssRequestWrapper wrapper = new XssRequestWrapper(req);
            String filtered;
            try (java.io.BufferedReader reader = wrapper.getReader()) {
                filtered = reader.lines().reduce("", (a, b) -> a + b);
            }
            assertFalse(filtered.toLowerCase().contains("javascript:"),
                    "getReader 也应过滤 JSON body: " + filtered);
            assertTrue(filtered.contains("evil"));
        }
    }
}
