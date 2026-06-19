package com.library.system.filter;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * XssFilter 单元测试
 * <p>
 * 重点覆盖静态方法 {@link XssFilter#isSafe(String)}，该方法是请求参数是否被拒绝的
 * 判定边界。一旦出现漏报，恶意脚本将进入业务层；一旦出现误报，正常用户请求会被拒。
 * 两种回归都会直接影响线上稳定性与安全态势。
 * </p>
 */
@DisplayName("XssFilter 单元测试")
class XssFilterTest extends BaseTest {

    @Nested
    @DisplayName("安全输入应通过")
    class SafeInputTests {

        @Test
        @DisplayName("普通文本应判定为安全")
        void plainText_shouldBeSafe() {
            assertTrue(XssFilter.isSafe("hello world"));
        }

        @Test
        @DisplayName("null 应判定为安全")
        void null_shouldBeSafe() {
            assertTrue(XssFilter.isSafe(null));
        }

        @Test
        @DisplayName("空白字符串应判定为安全")
        void blank_shouldBeSafe() {
            assertTrue(XssFilter.isSafe(""));
            assertTrue(XssFilter.isSafe("   "));
        }

        @Test
        @DisplayName("包含合法尖括号的数学表达式应判定为安全")
        void mathExpression_shouldBeSafe() {
            assertTrue(XssFilter.isSafe("a < b and b > c"));
        }

        @Test
        @DisplayName("普通英文单词即便包含 on 前缀子串也应安全")
        void normalTextWithOnSubstring_shouldBeSafe() {
            // "on" 出现在单词中间，不应被误判为事件处理器
            assertTrue(XssFilter.isSafe("London is a city"));
            assertTrue(XssFilter.isSafe("python script writer"));
        }
    }

    @Nested
    @DisplayName("script 注入应被拦截")
    class ScriptInjectionTests {

        @Test
        @DisplayName("<script> 标签应被拦截")
        void scriptTag_shouldBeBlocked() {
            assertFalse(XssFilter.isSafe("<script>alert(1)</script>"));
        }

        @Test
        @DisplayName("大小写混合的 <SCRIPT> 应被拦截")
        void scriptTagCaseInsensitive_shouldBeBlocked() {
            assertFalse(XssFilter.isSafe("<ScRiPt>alert(1)</ScRiPt>"));
        }

        @Test
        @DisplayName("javascript: 协议应被拦截")
        void javascriptProtocol_shouldBeBlocked() {
            assertFalse(XssFilter.isSafe("javascript:alert(1)"));
        }

        @Test
        @DisplayName("vbscript: 协议应被拦截")
        void vbscriptProtocol_shouldBeBlocked() {
            assertFalse(XssFilter.isSafe("vbscript:msgbox(1)"));
        }
    }

    @Nested
    @DisplayName("事件处理器注入应被拦截")
    class EventHandlerInjectionTests {

        @Test
        @DisplayName("onerror 事件应被拦截")
        void onerror_shouldBeBlocked() {
            assertFalse(XssFilter.isSafe("<img src=x onerror=alert(1)>"));
        }

        @Test
        @DisplayName("onload 事件应被拦截")
        void onload_shouldBeBlocked() {
            assertFalse(XssFilter.isSafe("<body onload=alert(1)>"));
        }

        @Test
        @DisplayName("引号包裹的 onclick 应被拦截")
        void onclickQuoted_shouldBeBlocked() {
            assertFalse(XssFilter.isSafe("\"onclick=alert(1)\""));
        }

        @Test
        @DisplayName("等号连接的 onfocus 应被拦截")
        void onfocusWithEquals_shouldBeBlocked() {
            // isSafe 仅在 onxxx 前出现 </空格/引号/= 时判定危险，
            // 这里使用真实的标签上下文以覆盖检测路径
            assertFalse(XssFilter.isSafe("<input onfocus=alert(1)>"));
        }
    }

    @Nested
    @DisplayName("危险标签注入应被拦截")
    class DangerousTagTests {

        @Test
        @DisplayName("<iframe> 应被拦截")
        void iframe_shouldBeBlocked() {
            assertFalse(XssFilter.isSafe("<iframe src=evil.com></iframe>"));
        }

        @Test
        @DisplayName("<object> 应被拦截")
        void object_shouldBeBlocked() {
            assertFalse(XssFilter.isSafe("<object data=evil.swf>"));
        }

        @Test
        @DisplayName("<embed> 应被拦截")
        void embed_shouldBeBlocked() {
            assertFalse(XssFilter.isSafe("<embed src=evil.swf>"));
        }

        @Test
        @DisplayName("<meta> 应被拦截")
        void meta_shouldBeBlocked() {
            assertFalse(XssFilter.isSafe("<meta http-equiv=refresh content=0;url=evil.com>"));
        }

        @Test
        @DisplayName("<style> 应被拦截")
        void style_shouldBeBlocked() {
            assertFalse(XssFilter.isSafe("<style>body{background:url(javascript:1)}</style>"));
        }

        @Test
        @DisplayName("<form> 应被拦截")
        void form_shouldBeBlocked() {
            assertFalse(XssFilter.isSafe("<form action=evil.com>"));
        }
    }
}
