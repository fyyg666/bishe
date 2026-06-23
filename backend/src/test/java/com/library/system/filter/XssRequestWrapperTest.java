package com.library.system.filter;

import com.library.system.base.BaseTest;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * XssRequestWrapper 单元测试
 * <p>
 * 该包装器对所有请求参数、请求头以及 JSON 请求体执行 XSS 过滤，是抵御存储型/反射型
 * XSS 的核心防线。过滤逻辑涉及递归 JSON 解析、危险协议清除、事件处理器剥离等复杂路径，
 * 一旦回归将直接导致恶意脚本入库或被执行。本测试覆盖参数/头/JSON 体三条过滤通道及
 * 嵌套结构、危险协议、事件处理器等关键攻击向量。
 * </p>
 */
@DisplayName("XssRequestWrapper XSS过滤测试")
class XssRequestWrapperTest extends BaseTest {

    /**
     * 构造一个返回指定字节的 ServletInputStream，用于模拟请求体。
     */
    private ServletInputStream servletInputStream(byte[] bytes) {
        ByteArrayInputStream bais = new ByteArrayInputStream(bytes);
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
                // 不支持异步读取
            }

            @Override
            public int read() {
                return bais.read();
            }
        };
    }

    private XssRequestWrapper wrapWithBody(HttpServletRequest request, String body) throws IOException {
        when(request.getInputStream()).thenReturn(
                servletInputStream(body.getBytes(StandardCharsets.UTF_8)));
        return new XssRequestWrapper(request);
    }

    @Nested
    @DisplayName("参数与请求头过滤")
    class ParameterAndHeaderTests {

        @Test
        @DisplayName("getParameter - 危险协议 javascript: 应被移除")
        void getParameter_javascriptProtocol_shouldBeStripped() throws IOException {
            HttpServletRequest request = mock(HttpServletRequest.class);
            when(request.getParameter("url")).thenReturn("javascript:alert(1)");
            XssRequestWrapper wrapper = wrapWithBody(request, "");

            String result = wrapper.getParameter("url");

            assertEquals("alert(1)", result);
        }

        @Test
        @DisplayName("getParameter - 事件处理器 onerror= 应被移除")
        void getParameter_eventHandler_shouldBeStripped() throws IOException {
            HttpServletRequest request = mock(HttpServletRequest.class);
            when(request.getParameter("payload")).thenReturn("onerror=alert(1)");
            XssRequestWrapper wrapper = wrapWithBody(request, "");

            String result = wrapper.getParameter("payload");

            assertEquals("alert(1)", result);
        }

        @Test
        @DisplayName("getParameter - script 标签应被中和，不可执行")
        void getParameter_scriptTag_shouldBeNeutralized() throws IOException {
            HttpServletRequest request = mock(HttpServletRequest.class);
            when(request.getParameter("html")).thenReturn("<script>alert(1)</script>");
            XssRequestWrapper wrapper = wrapWithBody(request, "");

            String result = wrapper.getParameter("html");

            // 不应再包含可执行的 <script> 标签
            assertFalse(result.toLowerCase().contains("<script"),
                    "过滤后仍包含 <script 标签: " + result);
        }

        @Test
        @DisplayName("getParameter - null 值原样返回，避免NPE")
        void getParameter_null_shouldReturnNull() throws IOException {
            HttpServletRequest request = mock(HttpServletRequest.class);
            when(request.getParameter("absent")).thenReturn(null);
            XssRequestWrapper wrapper = wrapWithBody(request, "");

            assertNull(wrapper.getParameter("absent"));
        }

        @Test
        @DisplayName("getParameterValues - 多值数组逐一过滤")
        void getParameterValues_multipleValues_shouldFilterEach() throws IOException {
            HttpServletRequest request = mock(HttpServletRequest.class);
            when(request.getParameterValues("tags")).thenReturn(
                    new String[]{"javascript:alert(1)", "normal", "onclick=foo"});
            XssRequestWrapper wrapper = wrapWithBody(request, "");

            String[] result = wrapper.getParameterValues("tags");

            assertNotNull(result);
            assertEquals(3, result.length);
            assertEquals("alert(1)", result[0]);
            assertEquals("normal", result[1]);
            assertEquals("foo", result[2]);
        }

        @Test
        @DisplayName("getParameterValues - null 原样返回")
        void getParameterValues_null_shouldReturnNull() throws IOException {
            HttpServletRequest request = mock(HttpServletRequest.class);
            when(request.getParameterValues("absent")).thenReturn(null);
            XssRequestWrapper wrapper = wrapWithBody(request, "");

            assertNull(wrapper.getParameterValues("absent"));
        }

        @Test
        @DisplayName("getParameterMap - 所有参数值均被过滤")
        void getParameterMap_shouldFilterAllValues() throws IOException {
            HttpServletRequest request = mock(HttpServletRequest.class);
            when(request.getParameterMap()).thenReturn(Map.of(
                    "a", new String[]{"javascript:alert(1)"},
                    "b", new String[]{"safe"}));
            XssRequestWrapper wrapper = wrapWithBody(request, "");

            Map<String, String[]> result = wrapper.getParameterMap();

            assertEquals("alert(1)", result.get("a")[0]);
            assertEquals("safe", result.get("b")[0]);
        }

        @Test
        @DisplayName("getHeader - 危险协议应被过滤")
        void getHeader_shouldFilterDangerousProtocol() throws IOException {
            HttpServletRequest request = mock(HttpServletRequest.class);
            when(request.getHeader("X-Custom")).thenReturn("javascript:alert(1)");
            XssRequestWrapper wrapper = wrapWithBody(request, "");

            assertEquals("alert(1)", wrapper.getHeader("X-Custom"));
        }
    }

    @Nested
    @DisplayName("JSON 请求体过滤")
    class JsonBodyTests {

        @Test
        @DisplayName("JSON对象中的字符串值 - 危险协议应被过滤")
        void getInputStream_jsonObject_shouldFilterStringValues() throws IOException {
            HttpServletRequest request = mock(HttpServletRequest.class);
            when(request.getHeader("Content-Type")).thenReturn("application/json");
            String body = "{\"name\":\"javascript:alert(1)\",\"age\":18}";
            XssRequestWrapper wrapper = wrapWithBody(request, body);

            String filtered = new String(wrapper.getInputStream().readAllBytes(), StandardCharsets.UTF_8);

            assertFalse(filtered.contains("javascript:"), "JSON体仍含 javascript: 协议: " + filtered);
            assertTrue(filtered.contains("alert(1)"), "合法部分不应被误删: " + filtered);
        }

        @Test
        @DisplayName("嵌套JSON对象 - 递归过滤内层字符串值")
        void getInputStream_nestedJsonObject_shouldFilterRecursively() throws IOException {
            HttpServletRequest request = mock(HttpServletRequest.class);
            when(request.getHeader("Content-Type")).thenReturn("application/json");
            String body = "{\"outer\":{\"inner\":\"javascript:alert(1)\"}}";
            XssRequestWrapper wrapper = wrapWithBody(request, body);

            String filtered = new String(wrapper.getInputStream().readAllBytes(), StandardCharsets.UTF_8);

            assertFalse(filtered.contains("javascript:"), "嵌套JSON仍含危险协议: " + filtered);
        }

        @Test
        @DisplayName("JSON数组中的字符串值 - 应被过滤")
        void getInputStream_jsonArrayInObject_shouldFilterArrayStrings() throws IOException {
            HttpServletRequest request = mock(HttpServletRequest.class);
            when(request.getHeader("Content-Type")).thenReturn("application/json");
            String body = "{\"items\":[\"javascript:alert(1)\",\"safe\"]}";
            XssRequestWrapper wrapper = wrapWithBody(request, body);

            String filtered = new String(wrapper.getInputStream().readAllBytes(), StandardCharsets.UTF_8);

            assertFalse(filtered.contains("javascript:"), "JSON数组仍含危险协议: " + filtered);
        }

        @Test
        @DisplayName("getReader - 与getInputStream一致的JSON过滤")
        void getReader_jsonBody_shouldFilterConsistently() throws IOException {
            HttpServletRequest request = mock(HttpServletRequest.class);
            when(request.getHeader("Content-Type")).thenReturn("application/json");
            String body = "{\"name\":\"javascript:alert(1)\"}";
            XssRequestWrapper wrapper = wrapWithBody(request, body);

            BufferedReader reader = wrapper.getReader();
            String filtered = reader.readLine();

            assertNotNull(filtered);
            assertFalse(filtered.contains("javascript:"));
        }

        @Test
        @DisplayName("空JSON体 - 原样返回不报错")
        void getInputStream_emptyBody_shouldReturnEmpty() throws IOException {
            HttpServletRequest request = mock(HttpServletRequest.class);
            when(request.getHeader("Content-Type")).thenReturn("application/json");
            XssRequestWrapper wrapper = wrapWithBody(request, "");

            byte[] result = wrapper.getInputStream().readAllBytes();
            assertEquals(0, result.length);
        }

        @Test
        @DisplayName("非法JSON体 - 降级为通用XSS过滤，不抛异常")
        void getInputStream_malformedJson_shouldFallbackToGenericFilter() throws IOException {
            HttpServletRequest request = mock(HttpServletRequest.class);
            when(request.getHeader("Content-Type")).thenReturn("application/json");
            // 非法JSON但含危险协议
            String body = "not-json-but-javascript:alert(1)";
            XssRequestWrapper wrapper = wrapWithBody(request, body);

            String filtered = new String(wrapper.getInputStream().readAllBytes(), StandardCharsets.UTF_8);

            assertFalse(filtered.contains("javascript:"),
                    "非法JSON降级过滤后仍含危险协议: " + filtered);
        }
    }
}
