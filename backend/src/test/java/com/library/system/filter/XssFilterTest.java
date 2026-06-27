package com.library.system.filter;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * XssFilter.isSafe 单元测试
 * <p>
 * isSafe 是所有 HTTP 请求参数级别的 XSS 第一道防线（静态方法，每个请求都跑），
 * 按危险模式分为三类：on* 事件处理器、script/javascript:/vbscript:、以及
 * iframe/object/embed 等标签。此前零覆盖，任何分支漏判都会直接导致存储型 XSS。
 * 本测试覆盖每个分支的命中与未命中、大小写不敏感、以及空白输入兜底。
 * <p>
 * 注意：仅测试静态 isSafe（参数级检测逻辑），doFilter 是薄胶水层（调用 isSafe
 * 后写 400 响应），其行为由 isSafe 决定，不单独重复测试。
 */
@DisplayName("XssFilter.isSafe 单元测试")
class XssFilterTest extends BaseTest {

    @Nested
    @DisplayName("安全输入应返回 true")
    class SafeInputsTests {

        @Test
        @DisplayName("null 应视为安全")
        void null_shouldBeSafe() {
            assertTrue(XssFilter.isSafe(null));
        }

        @Test
        @DisplayName("空字符串与纯空白应视为安全")
        void blank_shouldBeSafe() {
            assertTrue(XssFilter.isSafe(""));
            assertTrue(XssFilter.isSafe("   "));
        }

        @Test
        @DisplayName("普通文本应视为安全")
        void normalText_shouldBeSafe() {
            assertTrue(XssFilter.isSafe("hello world 123"));
            assertTrue(XssFilter.isSafe("读者姓名：张三"));
        }

        @Test
        @DisplayName("不含危险标签的尖括号文本应视为安全")
        void plainAngleBrackets_shouldBeSafe() {
            assertTrue(XssFilter.isSafe("1 < 2 && 3 > 1"));
        }
    }

    @Nested
    @DisplayName("script / javascript: / vbscript: 分支")
    class ScriptBranchTests {

        @Test
        @DisplayName("<script> 标签应判定为不安全")
        void scriptTag_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<script>alert(1)</script>"));
        }

        @Test
        @DisplayName("大小写不敏感：<SCRIPT> 也应判定为不安全")
        void scriptTagCaseInsensitive_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<SCRIPT>alert(1)</SCRIPT>"));
        }

        @Test
        @DisplayName("javascript: 协议应判定为不安全")
        void javascriptProtocol_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("javascript:alert(1)"));
            assertFalse(XssFilter.isSafe("<a href=\"javascript:alert(1)\">x</a>"));
        }

        @Test
        @DisplayName("vbscript: 协议应判定为不安全")
        void vbscriptProtocol_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("vbscript:msgbox('x')"));
        }
    }

    @Nested
    @DisplayName("on* 事件处理器分支")
    class EventHandlerBranchTests {

        @Test
        @DisplayName("带空格前缀的 onerror= 应判定为不安全")
        void onerrorWithSpace_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<img src=x onerror=alert(1)>"));
        }

        @Test
        @DisplayName("带空格前缀的 onload= 应判定为不安全")
        void onloadWithSpace_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<svg onload=alert(1)>"));
        }

        @Test
        @DisplayName("双引号包裹的 on处理器 应判定为不安全")
        void onHandlerQuoted_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("\"onerror=alert(1)"));
        }

        @Test
        @DisplayName("单词 onload 本身（无危险前缀）不应误判——记录实际行为")
        void bareOnWord_shouldBeSafeByCurrentLogic() {
            // 当前实现仅匹配 <on / 空格on / "on / 'on / =on，裸 "onload" 不触发
            assertTrue(XssFilter.isSafe("onload"));
        }
    }

    @Nested
    @DisplayName("iframe/object/embed 等标签分支")
    class TagBranchTests {

        @Test
        @DisplayName("<iframe> 应判定为不安全")
        void iframe_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<iframe src=evil.com>"));
        }

        @Test
        @DisplayName("<object> 应判定为不安全")
        void object_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<object data=evil.swf>"));
        }

        @Test
        @DisplayName("<embed> 应判定为不安全")
        void embed_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<embed src=evil.swf>"));
        }

        @Test
        @DisplayName("<style> 应判定为不安全")
        void style_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<style>body{color:red}</style>"));
        }
    }
}
