package com.library.system.filter;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.library.system.base.BaseTest;
import jakarta.servlet.ServletInputStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link XssRequestWrapper} 单元测试。
 * <p>
 * 该包装器对所有请求参数、Header 及 JSON Body 执行 XSS 过滤，是请求入口的安全防线
 * （FIXED: SEC-005）。涉及 HTML 标签剥离、危险协议/事件处理器清除、JSON 递归过滤与
 * 非法 JSON 兜底处理，逻辑复杂且属安全关键路径，此前无任何直接测试覆盖。
 * 本测试以"危险子串必须被移除"为安全不变量，覆盖各入口与边界。
 * </p>
 */
@DisplayName("XssRequestWrapper XSS 过滤测试")
class XssRequestWrapperTest extends BaseTest {

    // ==================== 参数 / Header 过滤 ====================

    @Nested
    @DisplayName("参数与 Header XSS 过滤")
    class ParameterAndHeaderTests {

        @Test
        @DisplayName("getParameter 对普通文本原样返回")
        void getParameter_normalText_unchanged() throws IOException {
            MockHttpServletRequest mock = new MockHttpServletRequest();
            mock.addParameter("name", "normal text");
            XssRequestWrapper wrapper = new XssRequestWrapper(mock);

            assertEquals("normal text", wrapper.getParameter("name"));
        }

        @Test
        @DisplayName("getParameter 剥离 script 标签")
        void getParameter_scriptTag_stripped() throws IOException {
            MockHttpServletRequest mock = new MockHttpServletRequest();
            mock.addParameter("q", "<script>alert('xss')</script>");
            XssRequestWrapper wrapper = new XssRequestWrapper(mock);

            String filtered = wrapper.getParameter("q");
            assertNotNull(filtered);
            assertFalse(filtered.toLowerCase().contains("<script"), "应剥离 <script 标签");
            assertFalse(filtered.toLowerCase().contains("</script"), "应剥离 </script 闭合标签");
        }

        @Test
        @DisplayName("getParameter 移除 javascript: 协议")
        void getParameter_javascriptProtocol_removed() throws IOException {
            MockHttpServletRequest mock = new MockHttpServletRequest();
            mock.addParameter("url", "javascript:alert(document.cookie)");
            XssRequestWrapper wrapper = new XssRequestWrapper(mock);

            String filtered = wrapper.getParameter("url");
            assertFalse(filtered.toLowerCase().contains("javascript:"));
        }

        @Test
        @DisplayName("getParameter 移除事件处理器 onerror/onload")
        void getParameter_eventHandlers_removed() throws IOException {
            MockHttpServletRequest mock = new MockHttpServletRequest();
            mock.addParameter("payload", "<img src=x onerror=alert(1)>");
            XssRequestWrapper wrapper = new XssRequestWrapper(mock);

            String filtered = wrapper.getParameter("payload");
            assertFalse(filtered.toLowerCase().contains("onerror"), "应移除 onerror 事件处理器");
            assertFalse(filtered.toLowerCase().contains("<img"), "应剥离 <img 标签");
        }

        @Test
        @DisplayName("getParameter 对不存在的参数返回 null")
        void getParameter_missing_returnsNull() throws IOException {
            MockHttpServletRequest mock = new MockHttpServletRequest();
            XssRequestWrapper wrapper = new XssRequestWrapper(mock);

            assertNull(wrapper.getParameter("doesNotExist"));
        }

        @Test
        @DisplayName("getParameterValues 对多值数组逐项过滤，null 输入返回 null")
        void getParameterValues_filtersEach() throws IOException {
            MockHttpServletRequest mock = new MockHttpServletRequest();
            mock.addParameter("tags", new String[]{"safe", "<script>bad()</script>", "javascript:evil()"});
            XssRequestWrapper wrapper = new XssRequestWrapper(mock);

            String[] values = wrapper.getParameterValues("tags");
            assertNotNull(values);
            assertEquals(3, values.length);
            assertEquals("safe", values[0]);
            assertFalse(values[1].toLowerCase().contains("<script"));
            assertFalse(values[2].toLowerCase().contains("javascript:"));
            assertNull(wrapper.getParameterValues("nope"));
        }

        @Test
        @DisplayName("getParameterMap 对所有参数值过滤")
        void getParameterMap_filtersAll() throws IOException {
            MockHttpServletRequest mock = new MockHttpServletRequest();
            mock.addParameter("a", "<script>x</script>");
            mock.addParameter("b", "ok");
            XssRequestWrapper wrapper = new XssRequestWrapper(mock);

            Map<String, String[]> map = wrapper.getParameterMap();
            assertNotNull(map.get("a"));
            assertNotNull(map.get("b"));
            assertFalse(map.get("a")[0].toLowerCase().contains("<script"));
            assertEquals("ok", map.get("b")[0]);
        }

        @Test
        @DisplayName("getHeader 对请求头执行过滤")
        void getHeader_filters() throws IOException {
            MockHttpServletRequest mock = new MockHttpServletRequest();
            mock.addHeader("X-Custom", "<img src=x onerror=alert(1)>");
            XssRequestWrapper wrapper = new XssRequestWrapper(mock);

            String filtered = wrapper.getHeader("X-Custom");
            assertNotNull(filtered);
            assertFalse(filtered.toLowerCase().contains("onerror"));
            assertFalse(filtered.toLowerCase().contains("<img"));
        }

        @Test
        @DisplayName("getHeader 对不存在的 Header 返回 null")
        void getHeader_missing_returnsNull() throws IOException {
            MockHttpServletRequest mock = new MockHttpServletRequest();
            XssRequestWrapper wrapper = new XssRequestWrapper(mock);
            assertNull(wrapper.getHeader("X-Missing"));
        }
    }

    // ==================== JSON Body 过滤（SEC-005 核心） ====================

    @Nested
    @DisplayName("JSON Body XSS 过滤（SEC-005）")
    class JsonBodyTests {

        @Test
        @DisplayName("JSON 请求体顶层字符串值被过滤")
        void jsonBody_topLevelStringFiltered() throws IOException {
            String body = "{\"name\":\"<script>alert(1)</script>\",\"email\":\"a@b.com\"}";
            XssRequestWrapper wrapper = wrapJson(body);

            String result = readAll(wrapper.getInputStream());

            assertTrue(JSONUtil.isTypeJSON(result), "过滤后应仍为合法 JSON");
            JSONObject json = JSONUtil.parseObj(result);
            assertFalse(json.getStr("name").toLowerCase().contains("<script"));
            assertEquals("a@b.com", json.getStr("email"));
        }

        @Test
        @DisplayName("JSON 嵌套对象的字符串值递归过滤")
        void jsonBody_nestedObjectFiltered() throws IOException {
            String body = "{\"outer\":{\"inner\":\"javascript:evil()\"}}";
            XssRequestWrapper wrapper = wrapJson(body);

            String result = readAll(wrapper.getInputStream());

            JSONObject json = JSONUtil.parseObj(result);
            String inner = json.getJSONObject("outer").getStr("inner");
            assertFalse(inner.toLowerCase().contains("javascript:"));
        }

        @Test
        @DisplayName("JSON 数组中的字符串元素递归过滤")
        void jsonBody_arrayElementsFiltered() throws IOException {
            String body = "{\"list\":[\"<img onerror=alert(1)>\",\"safe\"]}";
            XssRequestWrapper wrapper = wrapJson(body);

            String result = readAll(wrapper.getInputStream());

            JSONObject json = JSONUtil.parseObj(result);
            String first = json.getJSONArray("list").getStr(0);
            String second = json.getJSONArray("list").getStr(1);
            assertFalse(first.toLowerCase().contains("onerror"), "数组元素应被过滤");
            assertFalse(first.toLowerCase().contains("<img"));
            assertEquals("safe", second);
        }

        @Test
        @DisplayName("JSON 数组中的嵌套对象递归过滤")
        void jsonBody_arrayOfObjectsFiltered() throws IOException {
            String body = "{\"items\":[{\"v\":\"<script>x</script>\"}]}";
            XssRequestWrapper wrapper = wrapJson(body);

            String result = readAll(wrapper.getInputStream());

            JSONObject json = JSONUtil.parseObj(result);
            String v = json.getJSONArray("items").getJSONObject(0).getStr("v");
            assertFalse(v.toLowerCase().contains("<script"));
        }

        @Test
        @DisplayName("非 JSON Content-Type 的请求体原样透传，不走 JSON 过滤")
        void nonJsonBody_passesThrough() throws IOException {
            String body = "plain text body <script>not filtered here</script>";
            MockHttpServletRequest mock = new MockHttpServletRequest();
            mock.setContentType("text/plain");
            mock.setContent(body.getBytes(StandardCharsets.UTF_8));
            XssRequestWrapper wrapper = new XssRequestWrapper(mock);

            String result = readAll(wrapper.getInputStream());
            // 非 JSON 请求直接透传 super.getInputStream()，内容不被 filterJsonBody 处理
            assertEquals(body, result);
        }

        @Test
        @DisplayName("JSON Content-Type 但 body 非法 - 兜底走通用 XSS 过滤，不抛异常")
        void jsonBody_malformed_fallsBackToFilterXss() throws IOException {
            String body = "<script>alert(1)</script> not valid json {";
            XssRequestWrapper wrapper = wrapJson(body);

            String result = readAll(wrapper.getInputStream());
            // 兜底分支应不抛异常，并至少剥离 script 标签
            assertFalse(result.toLowerCase().contains("<script"));
        }

        @Test
        @DisplayName("空 JSON body 原样返回，不抛异常")
        void jsonBody_blank_returnedAsIs() throws IOException {
            XssRequestWrapper wrapper = wrapJson("");
            String result = readAll(wrapper.getInputStream());
            assertEquals("", result);
        }

        @Test
        @DisplayName("getReader 与 getInputStream 对 JSON body 输出一致")
        void getReader_consistentWithInputStream() throws IOException {
            String body = "{\"name\":\"<script>x</script>\"}";
            XssRequestWrapper wrapper = wrapJson(body);

            String fromStream = readAll(wrapper.getInputStream());
            String fromReader = readAll(wrapper.getReader());
            assertEquals(fromStream, fromReader);
            assertFalse(fromReader.toLowerCase().contains("<script"));
        }
    }

    // ==================== 工具方法 ====================

    private XssRequestWrapper wrapJson(String body) throws IOException {
        MockHttpServletRequest mock = new MockHttpServletRequest();
        mock.setContentType("application/json;charset=UTF-8");
        mock.setContent(body.getBytes(StandardCharsets.UTF_8));
        return new XssRequestWrapper(mock);
    }

    private String readAll(ServletInputStream is) throws IOException {
        return new String(is.readAllBytes(), StandardCharsets.UTF_8);
    }

    private String readAll(BufferedReader reader) throws IOException {
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) {
            if (sb.length() > 0) sb.append("\n");
            sb.append(line);
        }
        return sb.toString();
    }
}
