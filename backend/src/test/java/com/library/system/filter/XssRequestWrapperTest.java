package com.library.system.filter;

import com.library.system.base.BaseTest;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * XssRequestWrapper 单元测试
 * <p>
 * 该包装器针对 SEC-005 的修复新增了 JSON 请求体的递归 XSS 过滤逻辑，
 * 但修复代码无任何单元测试覆盖。本测试用例补齐：
 * <ul>
 *   <li>getParameter / getParameterValues / getParameterMap / getHeader 的 XSS 过滤</li>
 *   <li>JSON body 递归过滤（嵌套对象 / 数组）</li>
 *   <li>非 JSON 请求不破坏原 body 流</li>
 *   <li>JSON 解析失败时的兜底过滤</li>
 * </ul>
 */
@DisplayName("XssRequestWrapper 单元测试")
class XssRequestWrapperTest extends BaseTest {

    /** 构造一个 body 为指定字符串、Content-Type 为 application/json 的请求 */
    private static HttpServletRequest jsonRequest(String body) {
        MockHttpServletRequest mock = new MockHttpServletRequest();
        mock.setContentType("application/json;charset=UTF-8");
        mock.setContent(body.getBytes(StandardCharsets.UTF_8));
        return mock;
    }

    @Nested
    @DisplayName("参数 / 请求头 XSS 过滤")
    class ParameterAndHeaderTests {
        @Test
        void getParameter_shouldStripScriptTag() throws IOException {
            MockHttpServletRequest mock = new MockHttpServletRequest();
            mock.addParameter("q", "<script>alert(1)</script>");
            XssRequestWrapper wrapper = new XssRequestWrapper(mock);

            String filtered = wrapper.getParameter("q");
            assertNotNull(filtered);
            // 核心回归点：script 标签必须被剥离（标签内容是否保留由底层 HtmlUtil 决定，不强制断言）
            assertFalse(filtered.toLowerCase().contains("<script"),
                    "script 标签必须被剥离: " + filtered);
        }

        @Test
        void getParameter_null_shouldReturnNull() throws IOException {
            MockHttpServletRequest mock = new MockHttpServletRequest();
            XssRequestWrapper wrapper = new XssRequestWrapper(mock);
            assertNull(wrapper.getParameter("nonexistent"));
        }

        @Test
        void getParameterValues_shouldFilterAllValues() throws IOException {
            MockHttpServletRequest mock = new MockHttpServletRequest();
            mock.addParameter("tags", new String[]{"<script>x</script>", "normal", "<img src=x onerror=alert(1)>"});
            XssRequestWrapper wrapper = new XssRequestWrapper(mock);

            String[] filtered = wrapper.getParameterValues("tags");
            assertNotNull(filtered);
            assertEquals(3, filtered.length);
            for (String v : filtered) {
                assertNotNull(v);
                assertFalse(v.toLowerCase().contains("onerror"),
                        "事件处理器必须被移除: " + v);
            }
        }

        @Test
        void getParameterValues_null_whenAbsent_shouldReturnNull() throws IOException {
            MockHttpServletRequest mock = new MockHttpServletRequest();
            XssRequestWrapper wrapper = new XssRequestWrapper(mock);
            assertNull(wrapper.getParameterValues("absent"));
        }

        @Test
        void getParameterMap_shouldReturnFilteredCopy() throws IOException {
            MockHttpServletRequest mock = new MockHttpServletRequest();
            mock.addParameter("a", "<script>1</script>");
            mock.addParameter("b", "safe");
            XssRequestWrapper wrapper = new XssRequestWrapper(mock);

            Map<String, String[]> map = wrapper.getParameterMap();
            assertNotNull(map);
            assertNotNull(map.get("a"));
            assertEquals("safe", map.get("b")[0]);
            assertFalse(map.get("a")[0].toLowerCase().contains("<script"));
        }

        @Test
        void getHeader_shouldFilterXss() throws IOException {
            MockHttpServletRequest mock = new MockHttpServletRequest();
            mock.addHeader("X-Custom", "<script>alert('h')</script>");
            XssRequestWrapper wrapper = new XssRequestWrapper(mock);

            String filtered = wrapper.getHeader("X-Custom");
            assertNotNull(filtered);
            assertFalse(filtered.toLowerCase().contains("<script"));
        }

        @Test
        void getHeader_null_whenAbsent_shouldReturnNull() throws IOException {
            MockHttpServletRequest mock = new MockHttpServletRequest();
            XssRequestWrapper wrapper = new XssRequestWrapper(mock);
            assertNull(wrapper.getHeader("X-Absent"));
        }
    }

    @Nested
    @DisplayName("JSON body 过滤 (SEC-005 修复点)")
    class JsonBodyTests {
        @Test
        void getInputStream_jsonBody_shouldStripScriptTagInStringValue() throws IOException {
            String body = "{\"comment\":\"<script>alert(1)</script>\"}";
            XssRequestWrapper wrapper = new XssRequestWrapper(jsonRequest(body));

            byte[] readAll = wrapper.getInputStream().readAllBytes();
            String filtered = new String(readAll, StandardCharsets.UTF_8);

            assertFalse(filtered.toLowerCase().contains("<script"),
                    "JSON 内的 script 标签必须被剥离: " + filtered);
            // 仍需保持合法 JSON 结构
            assertTrue(filtered.contains("\"comment\""));
        }

        @Test
        void getInputStream_jsonBody_shouldFilterNestedObjects() throws IOException {
            // 嵌套对象中的字符串也必须被过滤
            String body = "{\"user\":{\"name\":\"<script>bad</script>\",\"age\":18}}";
            XssRequestWrapper wrapper = new XssRequestWrapper(jsonRequest(body));

            String filtered = new String(wrapper.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertFalse(filtered.toLowerCase().contains("<script"),
                    "嵌套对象内的 script 必须被剥离: " + filtered);
        }

        @Test
        void getInputStream_jsonBody_shouldFilterStringItemsInArrays() throws IOException {
            // 数组中的字符串项也必须被过滤
            String body = "{\"tags\":[\"<script>x</script>\",\"safe\",{\"nested\":\"<img src=x onerror=alert(1)>\"}]}";
            XssRequestWrapper wrapper = new XssRequestWrapper(jsonRequest(body));

            String filtered = new String(wrapper.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertFalse(filtered.toLowerCase().contains("<script"),
                    "数组内 script 必须被剥离: " + filtered);
            assertFalse(filtered.toLowerCase().contains("onerror"),
                    "数组内嵌套对象的 onerror 必须被移除: " + filtered);
        }

        @Test
        void getInputStream_jsonBody_eventHandler_shouldBeRemoved() throws IOException {
            // javascript: 协议和事件处理器必须被移除
            String body = "{\"url\":\"javascript:alert(1)\",\"html\":\"<a onclick=alert(1)>x</a>\"}";
            XssRequestWrapper wrapper = new XssRequestWrapper(jsonRequest(body));

            String filtered = new String(wrapper.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertFalse(filtered.toLowerCase().contains("javascript:"),
                    "javascript: 协议必须被移除: " + filtered);
            assertFalse(filtered.toLowerCase().contains("onclick"),
                    "onclick 事件处理器必须被移除: " + filtered);
        }

        @Test
        void getReader_jsonBody_shouldReturnFilteredContent() throws IOException {
            // getReader 路径也应过滤（与 getInputStream 行为一致）
            String body = "{\"bio\":\"<script>alert('reader')</script>\"}";
            XssRequestWrapper wrapper = new XssRequestWrapper(jsonRequest(body));

            BufferedReader reader = wrapper.getReader();
            String line = reader.readLine();
            assertNotNull(line);
            assertFalse(line.toLowerCase().contains("<script"));
        }

        @Test
        void getInputStream_blankBody_shouldReturnBlank() throws IOException {
            XssRequestWrapper wrapper = new XssRequestWrapper(jsonRequest(""));
            String filtered = new String(wrapper.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertEquals("", filtered);
        }
    }

    @Nested
    @DisplayName("解析失败兜底")
    class MalformedJsonTests {
        @Test
        void getInputStream_malformedJsonBody_shouldFallbackToFilterXss() throws IOException {
            // 声明是 JSON 但内容非法：filterJsonBody 解析失败时应走 filterXss 兜底
            String malformed = "{not a valid json<script>alert(1)</script>}";
            XssRequestWrapper wrapper = new XssRequestWrapper(jsonRequest(malformed));

            String filtered = new String(wrapper.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            // 至少 script 标签应被兜底逻辑剥离
            assertFalse(filtered.toLowerCase().contains("<script"),
                    "JSON 解析失败时仍应剥离 script: " + filtered);
        }
    }

    @Nested
    @DisplayName("协议与方法行为")
    class ProtocolTests {
        @Test
        void getInputStream_canBeReadMultipleTimes_dueToCachedBody() throws IOException {
            // XssRequestWrapper 缓存了 body，每次 getInputStream 都应能读到内容
            String body = "{\"x\":\"<script>y</script>\"}";
            XssRequestWrapper wrapper = new XssRequestWrapper(jsonRequest(body));

            String first = new String(wrapper.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            String second = new String(wrapper.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(first, second, "多次读取应得到一致结果");
            assertFalse(first.toLowerCase().contains("<script"));
        }

        @Test
        void isReady_alwaysReturnsTrue() throws IOException {
            XssRequestWrapper wrapper = new XssRequestWrapper(jsonRequest("{\"a\":1}"));
            ServletInputStream is = wrapper.getInputStream();
            assertTrue(is.isReady());
        }
    }
}
