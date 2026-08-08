package com.library.system.filter;

import com.library.system.base.BaseTest;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * XssRequestWrapper 单元测试
 * <p>
 * 该包装器对所有请求参数、请求头以及 JSON 请求体进行 XSS 清洗
 * (SEC-005 修复)，是输入侧核心安全防线。其 {@code filterXss} 采用
 * 多轮迭代清洗，{@code filterJsonBody} 递归处理嵌套 JSON，分支复杂，
 * 一旦退化将直接导致存储型/反射型 XSS，此前无任何测试覆盖。
 */
@DisplayName("XssRequestWrapper XSS 清洗测试")
class XssRequestWrapperTest extends BaseTest {

    @Mock
    private HttpServletRequest request;

    private ServletInputStream streamOf(byte[] bytes) {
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
                // no-op
            }

            @Override
            public int read() {
                return bais.read();
            }
        };
    }

    private XssRequestWrapper wrapWithBody(String body, String contentType) throws IOException {
        // 每次调用返回新的流，避免构造期已读尽后 getInputStream() 再读返回空
        when(request.getInputStream()).thenAnswer(inv -> streamOf(body.getBytes(StandardCharsets.UTF_8)));
        when(request.getHeader("Content-Type")).thenReturn(contentType);
        return new XssRequestWrapper(request);
    }

    @BeforeEach
    void defaultStubs() throws IOException {
        // 默认空 body、无 Content-Type，供仅测试参数/请求头的用例使用。
        // 使用 lenient：JSON 用例会在 wrapWithBody 中重新 stub getInputStream。
        lenient().when(request.getInputStream()).thenAnswer(inv -> streamOf(new byte[0]));
    }

    // ========================================================================
    // 参数 / 请求头过滤
    // ========================================================================
    @Nested
    @DisplayName("参数与请求头过滤")
    class ParameterAndHeader {

        @Test
        @DisplayName("getParameter：剥离 <script> 标签")
        void shouldStripScriptTagFromParameter() throws IOException {
            when(request.getParameter("q")).thenReturn("<script>alert(1)</script>");
            XssRequestWrapper wrapper = new XssRequestWrapper(request);

            String result = wrapper.getParameter("q");

            assertFalse(result.toLowerCase().contains("<script"), "script 标签应被剥离");
        }

        @Test
        @DisplayName("getParameter：普通文本保持原样")
        void shouldKeepPlainTextParameter() throws IOException {
            when(request.getParameter("q")).thenReturn("normal-value-123");
            XssRequestWrapper wrapper = new XssRequestWrapper(request);

            assertEquals("normal-value-123", wrapper.getParameter("q"));
        }

        @Test
        @DisplayName("getParameter：null 值原样返回")
        void shouldReturnNullParameter() throws IOException {
            when(request.getParameter("missing")).thenReturn(null);
            XssRequestWrapper wrapper = new XssRequestWrapper(request);

            assertNull(wrapper.getParameter("missing"));
        }

        @Test
        @DisplayName("getHeader：移除 javascript: 协议")
        void shouldRemoveJavascriptProtocolFromHeader() throws IOException {
            when(request.getHeader("X-Redirect")).thenReturn("javascript:alert(1)");
            XssRequestWrapper wrapper = new XssRequestWrapper(request);

            String result = wrapper.getHeader("X-Redirect");
            assertFalse(result.toLowerCase().contains("javascript:"), "javascript: 协议应被移除");
        }

        @Test
        @DisplayName("getParameterValues：数组逐项过滤")
        void shouldFilterParameterValuesArray() throws IOException {
            when(request.getParameterValues("tags"))
                    .thenReturn(new String[]{"<script>a</script>", "safe"});
            XssRequestWrapper wrapper = new XssRequestWrapper(request);

            String[] values = wrapper.getParameterValues("tags");

            assertNotNull(values);
            assertEquals(2, values.length);
            assertFalse(values[0].toLowerCase().contains("<script"));
            assertEquals("safe", values[1]);
        }

        @Test
        @DisplayName("getParameterValues：null 原样返回")
        void shouldReturnNullParameterValues() throws IOException {
            when(request.getParameterValues("none")).thenReturn(null);
            XssRequestWrapper wrapper = new XssRequestWrapper(request);

            assertNull(wrapper.getParameterValues("none"));
        }

        @Test
        @DisplayName("getParameterMap：对每个值进行过滤")
        void shouldFilterParameterMapValues() throws IOException {
            when(request.getParameterMap()).thenReturn(Map.of(
                    "name", new String[]{"<img src=x onerror=alert(1)>"},
                    "ok", new String[]{"fine"}));
            XssRequestWrapper wrapper = new XssRequestWrapper(request);

            Map<String, String[]> map = wrapper.getParameterMap();

            assertFalse(map.get("name")[0].toLowerCase().contains("onerror"), "事件处理器应被移除");
            assertEquals("fine", map.get("ok")[0]);
        }
    }

    // ========================================================================
    // JSON 请求体过滤
    // ========================================================================
    @Nested
    @DisplayName("JSON 请求体过滤 (SEC-005)")
    class JsonBody {

        @Test
        @DisplayName("application/json：递归清洗嵌套 JSON 中的字符串值")
        void shouldFilterJsonBodyStringValues() throws IOException {
            String body = "{\"username\":\"<script>alert(1)</script>\","
                    + "\"profile\":{\"bio\":\"<img src=x onerror=bad()>\"},"
                    + "\"tags\":[\"<b>safe</b>\"]}";
            XssRequestWrapper wrapper = wrapWithBody(body, "application/json");

            String filtered = new String(wrapper.getInputStream().readAllBytes(), StandardCharsets.UTF_8);

            assertFalse(filtered.toLowerCase().contains("<script"), "script 标签应被清洗");
            assertFalse(filtered.toLowerCase().contains("onerror"), "事件处理器应被清洗");
            // 非危险内容应保留
            assertTrue(filtered.contains("\"bio\""), "JSON 结构应保持完整");
            // 输出仍是合法 JSON
            assertTrue(cn.hutool.json.JSONUtil.isTypeJSON(filtered), "清洗后应仍为合法 JSON");
        }

        @Test
        @DisplayName("非 JSON 请求体：不进行过滤(原样透传)")
        void shouldNotFilterNonJsonBody() throws IOException {
            String body = "<script>alert(1)</script>";
            XssRequestWrapper wrapper = wrapWithBody(body, "text/plain");

            String result = new String(wrapper.getInputStream().readAllBytes(), StandardCharsets.UTF_8);

            // 非 JSON 不走过滤分支，保持原样
            assertEquals(body, result);
        }

        @Test
        @DisplayName("非法 JSON 体：降级为通用 XSS 过滤而不抛异常")
        void shouldFallbackForInvalidJson() throws IOException {
            // 既非合法 JSON 又含 script 标签
            String body = "<script>alert('x')</script> not json {";
            XssRequestWrapper wrapper = wrapWithBody(body, "application/json");

            String result = new String(wrapper.getInputStream().readAllBytes(), StandardCharsets.UTF_8);

            assertFalse(result.toLowerCase().contains("<script"), "降级过滤应剥离 script");
        }

        @Test
        @DisplayName("空 body：原样返回")
        void shouldHandleEmptyBody() throws IOException {
            XssRequestWrapper wrapper = wrapWithBody("", "application/json");

            String result = new String(wrapper.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertEquals("", result);
        }

        @Test
        @DisplayName("getReader：返回过滤后的 Reader，内容与 getInputStream 一致")
        void shouldReturnConsistentFilteredReader() throws IOException {
            String body = "{\"name\":\"<script>x</script>\"}";
            XssRequestWrapper wrapper = wrapWithBody(body, "application/json");

            String fromReader;
            try (java.io.BufferedReader reader = wrapper.getReader()) {
                fromReader = reader.lines().reduce("", (a, b) -> a + b);
            }

            assertFalse(fromReader.toLowerCase().contains("<script"));
        }
    }
}
