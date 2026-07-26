package com.library.system.filter;

import com.library.system.base.BaseTest;
import jakarta.servlet.ServletInputStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.io.BufferedReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link XssRequestWrapper} 单元测试。
 * <p>
 * 该 Wrapper 是 XSS 防御的第二道防线：在 {@link XssFilter} 首检放行后，
 * 对所有参数、请求头、以及 application/json 请求体进行递归 XSS 过滤。
 * 关键回归风险包括：① JSON body 过滤路径被绕过（SEC-005 修复点）；② 嵌套对象/数组
 * 未递归过滤导致深层 payload 进入业务；③ Content-Type 判断错误导致非 JSON 请求被破坏。
 * </p>
 */
@DisplayName("XssRequestWrapper - 请求参数/头/JSON Body 过滤")
class XssRequestWrapperTest extends BaseTest {

    private static final String JSON_CONTENT_TYPE = "application/json;charset=UTF-8";

    private XssRequestWrapper wrap(MockHttpServletRequest request) throws Exception {
        return new XssRequestWrapper(request);
    }

    private MockHttpServletRequest jsonRequest(String body) {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setContentType(JSON_CONTENT_TYPE);
        req.setContent(body.getBytes(StandardCharsets.UTF_8));
        return req;
    }

    // ==================== 参数过滤 ====================
    @Nested
    @DisplayName("getParameter / getParameterValues / getParameterMap")
    class ParameterFilteringTest {

        @Test
        void shouldStripScriptTagFromParameter() throws Exception {
            MockHttpServletRequest req = new MockHttpServletRequest();
            req.addParameter("q", "<script>alert(1)</script>");
            XssRequestWrapper wrapper = wrap(req);

            String value = wrapper.getParameter("q");
            assertNotNull(value);
            assertFalse(value.toLowerCase().contains("<script"),
                    () -> "过滤后不应包含 <script: " + value);
        }

        @Test
        void shouldStripEventHandlersFromParameter() throws Exception {
            MockHttpServletRequest req = new MockHttpServletRequest();
            req.addParameter("name", "x onload=alert(1)");
            XssRequestWrapper wrapper = wrap(req);

            String value = wrapper.getParameter("name");
            assertFalse(value.toLowerCase().contains("onload="),
                    () -> "过滤后不应包含 onload= 事件处理器: " + value);
        }

        @Test
        void shouldStripJavascriptProtocol() throws Exception {
            MockHttpServletRequest req = new MockHttpServletRequest();
            req.addParameter("url", "javascript:alert(1)");
            XssRequestWrapper wrapper = wrap(req);

            String value = wrapper.getParameter("url");
            assertFalse(value.toLowerCase().contains("javascript:"),
                    () -> "过滤后不应包含 javascript: 协议: " + value);
        }

        @Test
        void shouldPreserveSafeParameterValue() throws Exception {
            MockHttpServletRequest req = new MockHttpServletRequest();
            req.addParameter("title", "平凡的世界");
            XssRequestWrapper wrapper = wrap(req);

            assertEquals("平凡的世界", wrapper.getParameter("title"));
        }

        @Test
        void shouldHandleNullParameter() throws Exception {
            MockHttpServletRequest req = new MockHttpServletRequest();
            XssRequestWrapper wrapper = wrap(req);
            assertNull(wrapper.getParameter("not-exist"));
        }

        @Test
        void shouldFilterAllValuesInMultiValuedParameter() throws Exception {
            MockHttpServletRequest req = new MockHttpServletRequest();
            req.addParameter("tags", "<script>evil</script>");
            req.addParameter("tags", "safe-tag");
            req.addParameter("tags", "javascript:alert(1)");
            XssRequestWrapper wrapper = wrap(req);

            String[] values = wrapper.getParameterValues("tags");
            assertNotNull(values);
            assertEquals(3, values.length);
            for (String v : values) {
                assertNotNull(v);
                assertFalse(v.toLowerCase().contains("<script"));
                assertFalse(v.toLowerCase().contains("javascript:"));
            }
        }

        @Test
        void shouldReturnNullWhenParameterValuesNotPresent() throws Exception {
            MockHttpServletRequest req = new MockHttpServletRequest();
            XssRequestWrapper wrapper = wrap(req);
            assertNull(wrapper.getParameterValues("absent"));
        }

        @Test
        void shouldFilterEntriesInParameterMap() throws Exception {
            MockHttpServletRequest req = new MockHttpServletRequest();
            req.addParameter("a", "<script>x</script>");
            req.addParameter("b", "normal");
            XssRequestWrapper wrapper = wrap(req);

            Map<String, String[]> map = wrapper.getParameterMap();
            assertNotNull(map);
            assertFalse(map.get("a")[0].toLowerCase().contains("<script"));
            assertEquals("normal", map.get("b")[0]);
        }

        @Test
        void shouldReturnNewMapInstanceNotBackingOriginal() throws Exception {
            // getParameterMap 应返回过滤后的新 Map，不应是底层不可变 map
            MockHttpServletRequest req = new MockHttpServletRequest();
            req.addParameter("x", "y");
            XssRequestWrapper wrapper = wrap(req);

            Map<String, String[]> map1 = wrapper.getParameterMap();
            Map<String, String[]> map2 = wrapper.getParameterMap();
            assertNotSame(map1, map2, "每次应返回新的可变 Map 实例，避免外部修改污染");
        }
    }

    // ==================== 请求头过滤 ====================
    @Nested
    @DisplayName("getHeader")
    class HeaderFilteringTest {

        @Test
        void shouldStripScriptTagFromHeader() throws Exception {
            MockHttpServletRequest req = new MockHttpServletRequest();
            req.addHeader("X-Custom", "<script>alert(1)</script>");
            XssRequestWrapper wrapper = wrap(req);

            String value = wrapper.getHeader("X-Custom");
            assertNotNull(value);
            assertFalse(value.toLowerCase().contains("<script"));
        }

        @Test
        void shouldPreserveSafeHeaderValue() throws Exception {
            MockHttpServletRequest req = new MockHttpServletRequest();
            req.addHeader("X-Request-Id", "abc-123-xyz");
            XssRequestWrapper wrapper = wrap(req);
            assertEquals("abc-123-xyz", wrapper.getHeader("X-Request-Id"));
        }

        @Test
        void shouldReturnNullForAbsentHeader() throws Exception {
            MockHttpServletRequest req = new MockHttpServletRequest();
            XssRequestWrapper wrapper = wrap(req);
            assertNull(wrapper.getHeader("X-Absent"));
        }
    }

    // ==================== JSON Body 过滤（SEC-005 修复点） ====================
    @Nested
    @DisplayName("JSON Body 过滤")
    class JsonBodyFilteringTest {

        @Test
        void shouldFilterTopLevelStringValueInJsonObject() throws Exception {
            String body = "{\"name\":\"<script>alert(1)</script>\",\"age\":18}";
            XssRequestWrapper wrapper = wrap(jsonRequest(body));
            String filtered = readAll(wrapper.getReader());

            assertFalse(filtered.toLowerCase().contains("<script"),
                    () -> "JSON body 顶层字符串值应被过滤: " + filtered);
            assertTrue(filtered.contains("\"age\":18"),
                    "非字符串值应原样保留: " + filtered);
        }

        @Test
        void shouldFilterNestedJsonObjectRecursively() throws Exception {
            String body = "{\"user\":{\"profile\":{\"bio\":\"<script>x</script>\"}}}";
            XssRequestWrapper wrapper = wrap(jsonRequest(body));
            String filtered = readAll(wrapper.getReader());

            assertFalse(filtered.toLowerCase().contains("<script"),
                    () -> "嵌套 JSON 对象的字符串值应递归过滤: " + filtered);
        }

        @Test
        void shouldFilterStringItemsInJsonArray() throws Exception {
            String body = "{\"tags\":[\"<script>evil</script>\",\"safe\",\"javascript:alert(1)\"]}";
            XssRequestWrapper wrapper = wrap(jsonRequest(body));
            String filtered = readAll(wrapper.getReader());

            assertFalse(filtered.toLowerCase().contains("<script"));
            assertFalse(filtered.toLowerCase().contains("javascript:"),
                    () -> "数组中的 javascript: 协议应被移除: " + filtered);
        }

        @Test
        void shouldFilterJsonArrayOfNestedObjects() throws Exception {
            String body = "[{\"name\":\"<script>a</script>\"},{\"name\":\"<script>b</script>\"}]";
            XssRequestWrapper wrapper = wrap(jsonRequest(body));
            String filtered = readAll(wrapper.getReader());

            assertFalse(filtered.toLowerCase().contains("<script"),
                    () -> "对象数组中的字符串值应递归过滤: " + filtered);
        }

        @Test
        void shouldHandleBlankJsonBodyGracefully() throws Exception {
            XssRequestWrapper wrapper = wrap(jsonRequest(""));
            // 空 body 不应抛异常
            assertDoesNotThrow(() -> wrapper.getReader());
        }

        @Test
        void shouldPreserveNonStringJsonValues() throws Exception {
            String body = "{\"count\":42,\"active\":true,\"ratio\":3.14}";
            XssRequestWrapper wrapper = wrap(jsonRequest(body));
            String filtered = readAll(wrapper.getReader());

            // 数字、布尔不应被破坏（注意：null 值字段会被 Hutool 丢弃，见 shouldDropNullValuedKeys）
            assertTrue(filtered.contains("\"count\":42"),
                    () -> "数字应原样保留: " + filtered);
            assertTrue(filtered.contains("\"active\":true"),
                    () -> "布尔应原样保留: " + filtered);
            assertTrue(filtered.contains("\"ratio\":3.14"),
                    () -> "浮点数应原样保留: " + filtered);
        }

        @Test
        @DisplayName("已知行为：null 值字段会被 Hutool 重新序列化时丢弃（记录以防误判为回归）")
        void shouldDropNullValuedKeysDueToHutoolDefaults() throws Exception {
            // Hutool JSONObject 默认不输出 null 值字段；这会影响 PATCH 语义（显式置 null）
            // 这里锁定当前行为，便于未来如启用 NullWriteBehavior 等配置时及时发现差异
            String body = "{\"keep\":\"ok\",\"drop\":null}";
            XssRequestWrapper wrapper = wrap(jsonRequest(body));
            String filtered = readAll(wrapper.getReader());

            assertTrue(filtered.contains("\"keep\":\"ok\""));
            assertFalse(filtered.contains("\"drop\""),
                    "Hutool 默认会丢弃 null 值字段；如未来变更需同步更新本测试: " + filtered);
        }

        @Test
        void getInputStreamShouldReturnFilteredJsonBytes() throws Exception {
            String body = "{\"html\":\"<script>alert(1)</script>\"}";
            XssRequestWrapper wrapper = wrap(jsonRequest(body));

            ServletInputStream is = wrapper.getInputStream();
            assertNotNull(is);
            byte[] buffer = is.readAllBytes();
            String filtered = new String(buffer, StandardCharsets.UTF_8);
            assertFalse(filtered.toLowerCase().contains("<script"));
        }
    }

    // ==================== 非 JSON 请求不应破坏 body ====================
    @Nested
    @DisplayName("Content-Type 分流")
    class ContentTypeRoutingTest {

        @Test
        void shouldNotFilterBodyForMultipartFormRequest() throws Exception {
            // 非 application/json 的请求体应原样透传给底层 request，不应被解析为 JSON
            MockHttpServletRequest req = new MockHttpServletRequest();
            req.setContentType("multipart/form-data; boundary=xyz");
            req.setContent("raw-binary-content".getBytes(StandardCharsets.UTF_8));
            XssRequestWrapper wrapper = wrap(req);

            // 多次读取应一致（super.getInputStream 委托给原 request，MockHttpServletRequest 会重置）
            // 这里仅断言不抛异常且不为空
            assertDoesNotThrow(() -> wrapper.getInputStream());
        }

        @Test
        void shouldNotFilterBodyForPlainTextRequest() throws Exception {
            MockHttpServletRequest req = new MockHttpServletRequest();
            req.setContentType("text/plain");
            req.setContent("hello <not-a-tag> world".getBytes(StandardCharsets.UTF_8));
            XssRequestWrapper wrapper = wrap(req);

            // text/plain 走 super 分支；MockHttpServletRequest.getInputStream 每次返回新流
            ServletInputStream is = wrapper.getInputStream();
            assertNotNull(is);
        }
    }

    // ==================== 辅助方法 ====================
    private static String readAll(BufferedReader reader) throws Exception {
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) {
            sb.append(line);
        }
        return sb.toString();
    }
}
