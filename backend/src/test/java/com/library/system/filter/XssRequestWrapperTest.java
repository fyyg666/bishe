package com.library.system.filter;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.library.system.base.BaseTest;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * {@link XssRequestWrapper} 单元测试。
 *
 * <p>该包装器对所有请求参数、Header、以及 JSON 请求体进行 XSS 过滤，是抵御
 * 存储型/反射型 XSS 的安全网。其核心过滤由正则驱动的 {@code removeXssPatterns}
 * 完成（移除 javascript:/data:/vbscript: 协议、on* 事件处理器、expression() 等）。
 *
 * <p>为保持测试确定性与对 Hutool 版本无关，断言所用的输入均为不含 HTML 标签的纯文本，
 * 过滤结果由此正则逻辑唯一决定；同时验证 JSON 体的递归（嵌套对象 + 数组）过滤路径。</p>
 */
@DisplayName("XssRequestWrapper XSS 过滤测试")
class XssRequestWrapperTest extends BaseTest {

    @Mock
    private HttpServletRequest request;

    /**
     * 构造包装器，将给定字节数组作为请求体。getInputStream 每次调用返回新流，
     * 避免构造期读取后流被耗尽。
     */
    private XssRequestWrapper wrapWithBody(byte[] body) throws IOException {
        when(request.getInputStream()).thenAnswer(inv -> servletInputStream(body));
        return new XssRequestWrapper(request);
    }

    private ServletInputStream servletInputStream(byte[] bytes) {
        ByteArrayInputStream bais = new ByteArrayInputStream(bytes);
        return new ServletInputStream() {
            @Override public boolean isFinished() { return bais.available() == 0; }
            @Override public boolean isReady() { return true; }
            @Override public void setReadListener(ReadListener listener) { /* no-op */ }
            @Override public int read() { return bais.read(); }
        };
    }

    // ========================================================================
    // 1. getParameter / getHeader
    // ========================================================================
    @Nested
    @DisplayName("getParameter / getHeader: 参数与头过滤")
    class ParameterAndHeaderTests {

        @Test
        @DisplayName("安全纯文本 -> 原样保留")
        void getParameter_safeTextPreserved() throws IOException {
            XssRequestWrapper wrapper = wrapWithBody(new byte[0]);
            when(request.getParameter("q")).thenReturn("hello world");

            assertEquals("hello world", wrapper.getParameter("q"));
        }

        @Test
        @DisplayName("javascript: 协议被移除")
        void getParameter_javascriptProtocolRemoved() throws IOException {
            XssRequestWrapper wrapper = wrapWithBody(new byte[0]);
            when(request.getParameter("q")).thenReturn("javascript:alert(1)");

            String filtered = wrapper.getParameter("q");
            assertFalse(filtered.toLowerCase().contains("javascript:"));
            assertEquals("alert(1)", filtered);
        }

        @Test
        @DisplayName("onerror= / onload= 事件处理器被移除")
        void getParameter_eventHandlersRemoved() throws IOException {
            XssRequestWrapper wrapper = wrapWithBody(new byte[0]);
            when(request.getParameter("q")).thenReturn("onerror=alert(1)");

            String filtered = wrapper.getParameter("q");
            assertFalse(filtered.toLowerCase().contains("onerror="));
            assertEquals("alert(1)", filtered);
        }

        @Test
        @DisplayName("data: / vbscript: 协议被移除")
        void getParameter_dataAndVbscriptRemoved() throws IOException {
            XssRequestWrapper wrapper = wrapWithBody(new byte[0]);
            when(request.getParameter("q")).thenReturn("data:text/html;base64,xxx");

            String filtered = wrapper.getParameter("q");
            assertFalse(filtered.toLowerCase().contains("data:"));
        }

        @Test
        @DisplayName("expression() 被移除")
        void getParameter_expressionRemoved() throws IOException {
            XssRequestWrapper wrapper = wrapWithBody(new byte[0]);
            when(request.getParameter("q")).thenReturn("expression(alert(1))");

            String filtered = wrapper.getParameter("q");
            assertFalse(filtered.toLowerCase().contains("expression("));
        }

        @Test
        @DisplayName("null 参数 -> 返回 null")
        void getParameter_nullReturnsNull() throws IOException {
            XssRequestWrapper wrapper = wrapWithBody(new byte[0]);
            when(request.getParameter("missing")).thenReturn(null);

            assertNull(wrapper.getParameter("missing"));
        }

        @Test
        @DisplayName("getHeader 同样进行过滤")
        void getHeader_filtered() throws IOException {
            XssRequestWrapper wrapper = wrapWithBody(new byte[0]);
            when(request.getHeader("X-Custom")).thenReturn("javascript:bad");

            assertEquals("bad", wrapper.getHeader("X-Custom"));
        }
    }

    // ========================================================================
    // 2. getParameterValues / getParameterMap
    // ========================================================================
    @Nested
    @DisplayName("getParameterValues / getParameterMap: 多值过滤")
    class MultiValueTests {

        @Test
        @DisplayName("getParameterValues 逐值过滤且顺序保留")
        void getParameterValues_filtersEach() throws IOException {
            XssRequestWrapper wrapper = wrapWithBody(new byte[0]);
            when(request.getParameterValues("tags")).thenReturn(
                    new String[]{"javascript:a", "onload=b", "safe"});

            String[] filtered = wrapper.getParameterValues("tags");

            assertArrayEquals(new String[]{"a", "b", "safe"}, filtered);
        }

        @Test
        @DisplayName("getParameterValues 原为 null -> 返回 null")
        void getParameterValues_nullReturnsNull() throws IOException {
            XssRequestWrapper wrapper = wrapWithBody(new byte[0]);
            when(request.getParameterValues("missing")).thenReturn(null);

            assertNull(wrapper.getParameterValues("missing"));
        }

        @Test
        @DisplayName("getParameterMap 对每个键值数组过滤")
        void getParameterMap_filtersAllEntries() throws IOException {
            XssRequestWrapper wrapper = wrapWithBody(new byte[0]);
            Map<String, String[]> raw = new HashMap<>();
            raw.put("q", new String[]{"javascript:a"});
            raw.put("h", new String[]{"onload=b"});
            when(request.getParameterMap()).thenReturn(raw);

            Map<String, String[]> filtered = wrapper.getParameterMap();

            assertArrayEquals(new String[]{"a"}, filtered.get("q"));
            assertArrayEquals(new String[]{"b"}, filtered.get("h"));
            // 不应修改原数组
            assertArrayEquals(new String[]{"javascript:a"}, raw.get("q"));
        }
    }

    // ========================================================================
    // 3. JSON 请求体递归过滤
    // ========================================================================
    @Nested
    @DisplayName("getInputStream: JSON body 递归过滤")
    class JsonBodyTests {

        @Test
        @DisplayName("嵌套对象与数组中的字符串值均被过滤")
        void getInputStream_filtersNestedJsonValues() throws IOException {
            String body = "{\"name\":\"javascript:alert(1)\","
                    + "\"nested\":{\"x\":\"onerror=bad\"},"
                    + "\"arr\":[\"data:leak\"]}";
            XssRequestWrapper wrapper = wrapWithBody(body.getBytes(StandardCharsets.UTF_8));
            when(request.getHeader("Content-Type")).thenReturn("application/json");

            String filteredBody = new String(wrapper.getInputStream().readAllBytes(), StandardCharsets.UTF_8);

            JSONObject json = JSONUtil.parseObj(filteredBody);
            assertEquals("alert(1)", json.getStr("name"));
            assertEquals("bad", json.getJSONObject("nested").getStr("x"));
            assertEquals("leak", json.getJSONArray("arr").getStr(0));
        }

        @Test
        @DisplayName("空 body -> 原样返回空，不抛异常")
        void getInputStream_blankBodyReturnsAsIs() throws IOException {
            XssRequestWrapper wrapper = wrapWithBody(new byte[0]);
            when(request.getHeader("Content-Type")).thenReturn("application/json");

            byte[] out = wrapper.getInputStream().readAllBytes();
            assertEquals(0, out.length);
        }

        @Test
        @DisplayName("非 JSON Content-Type -> 透传原始流，不做 JSON 解析")
        void getInputStream_nonJsonPassesThrough() throws IOException {
            XssRequestWrapper wrapper = wrapWithBody("raw text".getBytes(StandardCharsets.UTF_8));
            // Content-Type 不是 application/json

            ServletInputStream stream = wrapper.getInputStream();

            assertNotNull(stream);
            // 透传分支应直接返回 super 的流
            assertEquals("raw text", new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        }
    }
}
