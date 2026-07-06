package com.library.system.filter;

import com.library.system.base.BaseTest;
import jakarta.servlet.ServletInputStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.io.BufferedReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * XssRequestWrapper 单元测试
 * <p>
 * 重点覆盖 SEC-005 修复点：JSON 请求体的递归 XSS 过滤。
 * 任何回归都可能允许 stored-XSS 或反射型 XSS 注入。覆盖以下风险行为：
 * <ul>
 *   <li>getParameter / getParameterValues / getParameterMap / getHeader 过滤参数与头</li>
 *   <li>JSON body（含嵌套对象与数组）的递归过滤</li>
 *   <li>非 JSON 请求体走 super.getInputStream() 不破坏原行为</li>
 *   <li>javascript: / data: / vbscript: 协议被移除</li>
 *   <li>onxxx 事件处理器被移除</li>
 *   <li>null / 空入参不抛异常</li>
 * </ul>
 */
@DisplayName("XssRequestWrapper XSS 过滤测试")
class XssRequestWrapperTest extends BaseTest {

    /** 构造一个带 JSON body 的 MockHttpServletRequest */
    private XssRequestWrapper buildJsonWrapper(String body) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setContentType("application/json;charset=UTF-8");
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        return new XssRequestWrapper(request);
    }

    private String readAll(ServletInputStream in) throws Exception {
        StringBuilder sb = new StringBuilder();
        int b;
        while ((b = in.read()) != -1) {
            sb.append((char) b);
        }
        return sb.toString();
    }

    @Nested
    @DisplayName("参数与请求头过滤")
    class ParameterAndHeaderTests {
        @Test
        @DisplayName("getParameter 过滤 script 标签")
        void getParameter_filtersScript() throws Exception {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.addParameter("q", "<script>alert(1)</script>");
            XssRequestWrapper wrapper = new XssRequestWrapper(request);

            String value = wrapper.getParameter("q");
            assertNotNull(value);
            assertFalse(value.toLowerCase().contains("<script>"),
                    "script 标签应被移除，实际: " + value);
            assertFalse(value.toLowerCase().contains("</script>"));
        }

        @Test
        @DisplayName("getParameterValues 对 null 返回 null")
        void getParameterValues_nullReturnsNull() throws Exception {
            MockHttpServletRequest request = new MockHttpServletRequest();
            XssRequestWrapper wrapper = new XssRequestWrapper(request);
            assertNull(wrapper.getParameterValues("nonexistent"));
        }

        @Test
        @DisplayName("getParameterValues 过滤每个值")
        void getParameterValues_filtersAll() throws Exception {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.addParameter("tags", "<script>a</script>", "safe");
            XssRequestWrapper wrapper = new XssRequestWrapper(request);

            String[] values = wrapper.getParameterValues("tags");
            assertNotNull(values);
            assertEquals(2, values.length);
            assertFalse(values[0].toLowerCase().contains("<script>"));
            assertEquals("safe", values[1]);
        }

        @Test
        @DisplayName("getParameterMap 过滤所有参数值")
        void getParameterMap_filtersAll() throws Exception {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.addParameter("a", "<script>x</script>");
            request.addParameter("b", "normal");
            XssRequestWrapper wrapper = new XssRequestWrapper(request);

            Map<String, String[]> map = wrapper.getParameterMap();
            assertFalse(map.get("a")[0].toLowerCase().contains("<script>"));
            assertEquals("normal", map.get("b")[0]);
        }

        @Test
        @DisplayName("getHeader 过滤危险协议与事件处理器")
        void getHeader_filtersDangerousProtocols() throws Exception {
            Map<String, String> headers = new HashMap<>();
            headers.put("X-Custom", "javascript:alert(1)");
            MockHttpServletRequest request = new MockHttpServletRequest();
            headers.forEach(request::addHeader);
            XssRequestWrapper wrapper = new XssRequestWrapper(request);

            String value = wrapper.getHeader("X-Custom");
            assertNotNull(value);
            assertFalse(value.toLowerCase().contains("javascript:"),
                    "javascript: 协议应被移除，实际: " + value);
        }

        @Test
        @DisplayName("null 参数与空字符串入参不抛异常")
        void nullAndEmpty_safe() throws Exception {
            MockHttpServletRequest request = new MockHttpServletRequest();
            XssRequestWrapper wrapper = new XssRequestWrapper(request);

            assertNull(wrapper.getParameter("missing"));
            assertNull(wrapper.getHeader("missing"));
        }
    }

    @Nested
    @DisplayName("SEC-005: JSON 请求体递归过滤")
    class JsonBodyFilterTests {

        @Test
        @DisplayName("顶层字符串值的 script 标签被移除")
        void topLevelString_filtered() throws Exception {
            String body = "{\"name\":\"<script>alert(1)</script>\"}";
            XssRequestWrapper wrapper = buildJsonWrapper(body);

            String filtered = readAll(wrapper.getInputStream());
            assertFalse(filtered.toLowerCase().contains("<script>"),
                    "JSON body 中的 script 标签应被移除，实际: " + filtered);
            // 关键字段名应保留
            assertTrue(filtered.contains("\"name\""));
        }

        @Test
        @DisplayName("嵌套 JSON 对象中的字符串被递归过滤")
        void nestedObject_recursivelyFiltered() throws Exception {
            String body = "{\"outer\":{\"inner\":\"<img src=x onerror=alert(1)>\"}}";
            XssRequestWrapper wrapper = buildJsonWrapper(body);

            String filtered = readAll(wrapper.getInputStream());
            assertFalse(filtered.toLowerCase().contains("onerror="),
                    "嵌套对象中的 onerror= 应被移除，实际: " + filtered);
            assertFalse(filtered.toLowerCase().contains("<img"),
                    "嵌套对象中的 <img 标签应被移除，实际: " + filtered);
        }

        @Test
        @DisplayName("JSON 数组中的字符串元素被过滤")
        void arrayStringElements_filtered() throws Exception {
            String body = "{\"list\":[\"<script>x</script>\",\"safe\"]}";
            XssRequestWrapper wrapper = buildJsonWrapper(body);

            String filtered = readAll(wrapper.getInputStream());
            assertFalse(filtered.toLowerCase().contains("<script>"),
                    "数组中的 script 标签应被移除，实际: " + filtered);
            // 安全元素保留
            assertTrue(filtered.contains("safe"));
        }

        @Test
        @DisplayName("javascript: 协议被移除")
        void javascriptProtocol_removed() throws Exception {
            String body = "{\"url\":\"javascript:alert(1)\"}";
            XssRequestWrapper wrapper = buildJsonWrapper(body);

            String filtered = readAll(wrapper.getInputStream());
            assertFalse(filtered.toLowerCase().contains("javascript:"),
                    "javascript: 协议应被移除，实际: " + filtered);
        }

        @Test
        @DisplayName("vbscript: / data: 协议被移除")
        void otherDangerousProtocols_removed() throws Exception {
            String body = "{\"a\":\"vbscript:msgbox(1)\",\"b\":\"data:text/html,<script>\"}";
            XssRequestWrapper wrapper = buildJsonWrapper(body);

            String filtered = readAll(wrapper.getInputStream());
            assertFalse(filtered.toLowerCase().contains("vbscript:"),
                    "vbscript: 协议应被移除，实际: " + filtered);
            assertFalse(filtered.toLowerCase().contains("data:"),
                    "data: 协议应被移除，实际: " + filtered);
        }

        @Test
        @DisplayName("事件处理器 onclick/onload 等被移除")
        void eventHandlers_removed() throws Exception {
            String body = "{\"html\":\"<div onclick=alert(1) onload=alert(2)>x</div>\"}";
            XssRequestWrapper wrapper = buildJsonWrapper(body);

            String filtered = readAll(wrapper.getInputStream());
            assertFalse(filtered.toLowerCase().contains("onclick="),
                    "onclick= 应被移除，实际: " + filtered);
            assertFalse(filtered.toLowerCase().contains("onload="),
                    "onload= 应被移除，实际: " + filtered);
        }

        @Test
        @DisplayName("正常 JSON 字符串保留原值（无破坏性过滤）")
        void safeJson_preserved() throws Exception {
            String body = "{\"name\":\"Alice\",\"age\":30,\"active\":true}";
            XssRequestWrapper wrapper = buildJsonWrapper(body);

            String filtered = readAll(wrapper.getInputStream());
            assertTrue(filtered.contains("\"Alice\""));
            assertTrue(filtered.contains("30"));
            assertTrue(filtered.contains("true"));
        }

        @Test
        @DisplayName("空 body 不抛异常")
        void emptyBody_safe() throws Exception {
            XssRequestWrapper wrapper = buildJsonWrapper("");
            String filtered = readAll(wrapper.getInputStream());
            assertNotNull(filtered);
        }
    }

    @Nested
    @DisplayName("getReader 与非 JSON 请求")
    class ReaderAndNonJsonTests {
        @Test
        @DisplayName("getReader 返回过滤后的 JSON body")
        void getReader_filtersJsonBody() throws Exception {
            String body = "{\"name\":\"<script>alert(1)</script>\"}";
            XssRequestWrapper wrapper = buildJsonWrapper(body);

            BufferedReader reader = wrapper.getReader();
            String line = reader.readLine();
            assertNotNull(line);
            assertFalse(line.toLowerCase().contains("<script>"));
        }

        @Test
        @DisplayName("非 JSON 请求的 getInputStream 委托到父类（不破坏原行为）")
        void nonJsonRequest_delegatesToSuper() throws Exception {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setContentType("text/plain");
            request.setContent("plain content".getBytes(StandardCharsets.UTF_8));
            XssRequestWrapper wrapper = new XssRequestWrapper(request);

            // 非 JSON：getInputStream 走 super 分支
            String result = readAll(wrapper.getInputStream());
            assertEquals("plain content", result);
        }
    }
}
