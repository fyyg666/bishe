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
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * XssRequestWrapper 单元测试
 * <p>
 * 该包装器由全局 {@link XssFilter} 应用于所有非白名单请求，负责对参数、请求头
 * 以及 JSON 请求体进行 XSS 过滤。任何过滤逻辑回归都会直接引入存储型/反射型 XSS 风险，
 * 因此覆盖参数、头部、JSON 请求体（含嵌套对象与数组）的过滤路径。
 * </p>
 */
@DisplayName("XssRequestWrapper 输入过滤单元测试")
class XssRequestWrapperTest extends BaseTest {

    /** 构造一个绑定指定请求体与 Content-Type 的包装器（lenient 避免严格存根报错） */
    private XssRequestWrapper newWrapper(String body, String contentType) throws Exception {
        HttpServletRequest request = mock(HttpServletRequest.class);
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        lenient().when(request.getInputStream()).thenAnswer(inv -> createStream(bytes));
        lenient().when(request.getHeader("Content-Type")).thenReturn(contentType);
        return new XssRequestWrapper(request);
    }

    private ServletInputStream createStream(byte[] bytes) {
        ByteArrayInputStream bais = new ByteArrayInputStream(bytes);
        return new ServletInputStream() {
            @Override public boolean isFinished() { return bais.available() == 0; }
            @Override public boolean isReady() { return true; }
            @Override public void setReadListener(ReadListener listener) { }
            @Override public int read() { return bais.read(); }
        };
    }

    private String readStream(ServletInputStream is) throws Exception {
        byte[] buffer = is.readAllBytes();
        return new String(buffer, StandardCharsets.UTF_8);
    }

    @Nested
    @DisplayName("getParameter / getParameterValues / getParameterMap 参数过滤")
    class ParameterFilterTests {

        @Test
        @DisplayName("null 参数值应原样返回 null")
        void getParameter_nullValue_shouldReturnNull() throws Exception {
            XssRequestWrapper wrapper = newWrapper("", null);
            // Mockito 默认对未存根的 String 调用返回 null
            assertNull(wrapper.getParameter("missing"));
        }

        @Test
        @DisplayName("安全参数值应原样保留")
        void getParameter_safeValue_shouldReturnAsIs() throws Exception {
            HttpServletRequest request = mock(HttpServletRequest.class);
            lenient().when(request.getInputStream()).thenAnswer(inv -> createStream(new byte[0]));
            when(request.getParameter("name")).thenReturn("张三");
            XssRequestWrapper wrapper = new XssRequestWrapper(request);

            assertEquals("张三", wrapper.getParameter("name"));
        }

        @Test
        @DisplayName("javascript: 协议应被移除")
        void getParameter_javascriptProtocol_shouldBeStripped() throws Exception {
            HttpServletRequest request = mock(HttpServletRequest.class);
            lenient().when(request.getInputStream()).thenAnswer(inv -> createStream(new byte[0]));
            when(request.getParameter("url")).thenReturn("javascript:alert(1)");
            XssRequestWrapper wrapper = new XssRequestWrapper(request);

            String result = wrapper.getParameter("url");
            assertTrue(result.toLowerCase().indexOf("javascript:") < 0,
                    "javascript: 协议必须被移除，实际: " + result);
            assertTrue(result.contains("alert(1)"), "非危险文本应保留");
        }

        @Test
        @DisplayName("onerror= 事件处理器应被移除")
        void getParameter_eventHandler_shouldBeStripped() throws Exception {
            HttpServletRequest request = mock(HttpServletRequest.class);
            lenient().when(request.getInputStream()).thenAnswer(inv -> createStream(new byte[0]));
            when(request.getParameter("q")).thenReturn("onerror=alert(1)");
            XssRequestWrapper wrapper = new XssRequestWrapper(request);

            String result = wrapper.getParameter("q");
            assertTrue(result.toLowerCase().indexOf("onerror=") < 0,
                    "onerror= 必须被移除，实际: " + result);
        }

        @Test
        @DisplayName("getParameterValues 为 null 时应返回 null")
        void getParameterValues_null_shouldReturnNull() throws Exception {
            XssRequestWrapper wrapper = newWrapper("", null);
            assertNull(wrapper.getParameterValues("missing"));
        }

        @Test
        @DisplayName("getParameterValues 应对每个值进行过滤")
        void getParameterValues_multipleValues_shouldFilterEach() throws Exception {
            HttpServletRequest request = mock(HttpServletRequest.class);
            lenient().when(request.getInputStream()).thenAnswer(inv -> createStream(new byte[0]));
            when(request.getParameterValues("tags")).thenReturn(
                    new String[]{"safe", "javascript:alert(1)"});
            XssRequestWrapper wrapper = new XssRequestWrapper(request);

            String[] result = wrapper.getParameterValues("tags");
            assertNotNull(result);
            assertEquals(2, result.length);
            assertEquals("safe", result[0]);
            assertTrue(result[1].toLowerCase().indexOf("javascript:") < 0);
        }

        @Test
        @DisplayName("getParameterMap 应对所有参数值进行过滤")
        void getParameterMap_shouldFilterAllValues() throws Exception {
            HttpServletRequest request = mock(HttpServletRequest.class);
            lenient().when(request.getInputStream()).thenAnswer(inv -> createStream(new byte[0]));
            when(request.getParameterMap()).thenReturn(Map.of(
                    "a", new String[]{"safe"},
                    "b", new String[]{"javascript:alert(1)"}));
            XssRequestWrapper wrapper = new XssRequestWrapper(request);

            Map<String, String[]> result = wrapper.getParameterMap();
            assertEquals("safe", result.get("a")[0]);
            assertTrue(result.get("b")[0].toLowerCase().indexOf("javascript:") < 0);
        }
    }

    @Nested
    @DisplayName("getHeader 请求头过滤")
    class HeaderFilterTests {

        @Test
        @DisplayName("安全请求头应原样保留")
        void getHeader_safeValue_shouldReturnAsIs() throws Exception {
            HttpServletRequest request = mock(HttpServletRequest.class);
            lenient().when(request.getInputStream()).thenAnswer(inv -> createStream(new byte[0]));
            // 注意：getHeader("X-Name") 不会被 isJsonRequest 触发，Content-Type 无需存根
            when(request.getHeader("X-Name")).thenReturn("normal-value");
            XssRequestWrapper wrapper = new XssRequestWrapper(request);

            assertEquals("normal-value", wrapper.getHeader("X-Name"));
        }

        @Test
        @DisplayName("请求头中的 javascript: 协议应被移除")
        void getHeader_dangerousProtocol_shouldBeStripped() throws Exception {
            HttpServletRequest request = mock(HttpServletRequest.class);
            lenient().when(request.getInputStream()).thenAnswer(inv -> createStream(new byte[0]));
            when(request.getHeader("X-Url")).thenReturn("javascript:alert(1)");
            XssRequestWrapper wrapper = new XssRequestWrapper(request);

            String result = wrapper.getHeader("X-Url");
            assertTrue(result.toLowerCase().indexOf("javascript:") < 0);
        }
    }

    @Nested
    @DisplayName("JSON 请求体过滤")
    class JsonBodyFilterTests {

        @Test
        @DisplayName("JSON 请求体中顶层字符串值的 javascript: 协议应被移除")
        void getInputStream_jsonTopLevelString_shouldFilterProtocol() throws Exception {
            String body = "{\"name\":\"javascript:alert(1)\"}";
            XssRequestWrapper wrapper = newWrapper(body, "application/json");

            String result = readStream(wrapper.getInputStream());

            assertTrue(result.toLowerCase().indexOf("javascript:") < 0,
                    "JSON 顶层值 javascript: 必须被移除，实际: " + result);
            assertTrue(result.contains("alert(1)"), "非危险文本应保留");
        }

        @Test
        @DisplayName("JSON 请求体中嵌套对象的字符串值应被递归过滤")
        void getInputStream_jsonNestedObject_shouldFilterRecursively() throws Exception {
            String body = "{\"outer\":{\"inner\":\"vbscript:alert(2)\"}}";
            XssRequestWrapper wrapper = newWrapper(body, "application/json");

            String result = readStream(wrapper.getInputStream());

            assertTrue(result.toLowerCase().indexOf("vbscript:") < 0,
                    "嵌套对象中 vbscript: 必须被移除，实际: " + result);
        }

        @Test
        @DisplayName("JSON 请求体中数组元素的字符串值应被过滤")
        void getInputStream_jsonArrayElements_shouldBeFiltered() throws Exception {
            String body = "{\"tags\":[\"safe\",\"onerror=alert(3)\"]}";
            XssRequestWrapper wrapper = newWrapper(body, "application/json");

            String result = readStream(wrapper.getInputStream());

            assertTrue(result.toLowerCase().indexOf("onerror=") < 0,
                    "数组元素 onerror= 必须被移除，实际: " + result);
            assertTrue(result.contains("safe"), "安全元素应保留");
        }

        @Test
        @DisplayName("getReader 对 JSON 请求体应返回过滤后的内容")
        void getReader_jsonBody_shouldReturnFilteredContent() throws Exception {
            String body = "{\"url\":\"javascript:alert(1)\"}";
            XssRequestWrapper wrapper = newWrapper(body, "application/json");

            BufferedReader reader = wrapper.getReader();
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            String result = sb.toString();

            assertTrue(result.toLowerCase().indexOf("javascript:") < 0);
        }

        @Test
        @DisplayName("非 JSON 请求的 getInputStream 应委托给原始请求")
        void getInputStream_nonJson_shouldDelegateToSuper() throws Exception {
            String body = "raw-text-payload";
            XssRequestWrapper wrapper = newWrapper(body, "text/plain");

            String result = readStream(wrapper.getInputStream());

            assertEquals("raw-text-payload", result);
        }

        @Test
        @DisplayName("无 Content-Type 的请求应按非 JSON 处理（委托给原始请求）")
        void getInputStream_noContentType_shouldDelegateToSuper() throws Exception {
            String body = "plain";
            XssRequestWrapper wrapper = newWrapper(body, null);

            String result = readStream(wrapper.getInputStream());

            assertEquals("plain", result);
        }
    }

    @Nested
    @DisplayName("边界条件")
    class BoundaryTests {

        @Test
        @DisplayName("空请求体不应导致异常")
        void getInputStream_emptyBody_shouldNotThrow() throws Exception {
            XssRequestWrapper wrapper = newWrapper("", "application/json");

            String result = readStream(wrapper.getInputStream());
            // 空白 body 走 filterXss 通用分支，返回空白
            assertNotNull(result);
        }
    }
}
