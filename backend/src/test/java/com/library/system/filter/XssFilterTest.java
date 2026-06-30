package com.library.system.filter;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * XssFilter 静态安全检查单元测试
 * <p>
 * {@link XssFilter#isSafe(String)} 是请求参数的安全边界判定方法，
 * 被过滤器用于在请求进入业务前拦截危险输入。
 * 该方法对应历史修复 P2-013（白名单收紧），任何回归都会直接打开 XSS 入口。
 * </p>
 * <p>
 * 仅测试纯静态方法 {@code isSafe}，避免引入 Servlet 容器依赖，确保确定性、可隔离运行。
 * </p>
 */
@DisplayName("XssFilter 静态安全检查单元测试")
class XssFilterTest extends BaseTest {

    @Nested
    @DisplayName("空值与安全输入")
    class SafeInputsTest {

        @Test
        @DisplayName("null 输入应判定为安全")
        void nullInput_shouldBeSafe() {
            assertTrue(XssFilter.isSafe(null));
        }

        @Test
        @DisplayName("空白字符串应判定为安全")
        void blankInput_shouldBeSafe() {
            assertTrue(XssFilter.isSafe(""));
            assertTrue(XssFilter.isSafe("   "));
        }

        @Test
        @DisplayName("纯文本应判定为安全")
        void plainText_shouldBeSafe() {
            assertTrue(XssFilter.isSafe("Hello World"));
            assertTrue(XssFilter.isSafe("图书馆管理系统"));
            assertTrue(XssFilter.isSafe("a-b-c_123@example.com"));
        }

        @Test
        @DisplayName("大小写混合的安全文本应判定为安全")
        void mixedCaseSafeText_shouldBeSafe() {
            assertTrue(XssFilter.isSafe("JavaScript Patterns Book"));
            assertTrue(XssFilter.isSafe("Oncology Research")); // 含 "onco" 但不是事件处理器
        }
    }

    @Nested
    @DisplayName("script 标签与脚本协议")
    class ScriptDetectionTest {

        @Test
        @DisplayName("<script 开头标签应判定为不安全")
        void scriptTag_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<script>alert(1)</script>"));
            assertFalse(XssFilter.isSafe("<script src=x.js>"));
        }

        @Test
        @DisplayName("大写 SCRIPT 标签同样应被识别")
        void uppercaseScriptTag_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<SCRIPT>alert(1)</SCRIPT>"));
        }

        @Test
        @DisplayName("javascript: 协议应判定为不安全")
        void javascriptProtocol_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("javascript:alert(1)"));
            assertFalse(XssFilter.isSafe("JavaScript:alert(1)"));
        }

        @Test
        @DisplayName("vbscript: 协议应判定为不安全")
        void vbscriptProtocol_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("vbscript:msgbox(1)"));
            assertFalse(XssFilter.isSafe("VBScript:msgbox(1)"));
        }

        @Test
        @DisplayName("纯文本中的 'script' 单词（无 < 前缀）应判定为安全")
        void scriptWordAlone_shouldBeSafe() {
            // 仅 <script 或 javascript:/vbscript: 才视为危险
            assertTrue(XssFilter.isSafe("this is a script for testing"));
            assertTrue(XssFilter.isSafe("transcription"));
        }
    }

    @Nested
    @DisplayName("事件处理器 onXXX")
    class EventHandlerDetectionTest {

        @Test
        @DisplayName("<onerror 形式应判定为不安全")
        void onerrorAsTag_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<onerror=x>"));
        }

        @Test
        @DisplayName(" onerror= 形式（前置空格）应判定为不安全")
        void onerrorWithSpace_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe(" onerror=alert(1)"));
        }

        @Test
        @DisplayName("引号包裹的 onclick= 应判定为不安全")
        void onclickWithQuote_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("\"onclick=alert(1)"));
            assertFalse(XssFilter.isSafe("'onclick=alert(1)"));
        }

        @Test
        @DisplayName("=onload 形式应判定为不安全")
        void onloadWithEquals_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("=onload=alert(1)"));
        }

        @Test
        @DisplayName("合法单词 'onload' 与 'onerror' 单独出现（无前置符）应判定为安全")
        void onloadWordAlone_shouldBeSafe() {
            // 不含 < 空格 " ' = 前缀的 on* 单词不在拦截范围
            assertTrue(XssFilter.isSafe("onload"));
            assertTrue(XssFilter.isSafe("onerror"));
        }
    }

    @Nested
    @DisplayName("危险 HTML 标签")
    class DangerousTagDetectionTest {

        @Test
        @DisplayName("<iframe 标签应判定为不安全")
        void iframeTag_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<iframe src=evil.com></iframe>"));
        }

        @Test
        @DisplayName("<object 标签应判定为不安全")
        void objectTag_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<object data=evil.swf>"));
        }

        @Test
        @DisplayName("<embed 标签应判定为不安全")
        void embedTag_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<embed src=evil.swf>"));
        }

        @Test
        @DisplayName("<form 标签应判定为不安全")
        void formTag_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<form action=evil.com>"));
        }

        @Test
        @DisplayName("<meta 标签应判定为不安全")
        void metaTag_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<meta http-equiv=refresh>"));
        }

        @Test
        @DisplayName("<style 标签应判定为不安全")
        void styleTag_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<style>body{}</style>"));
        }

        @Test
        @DisplayName("大写 <IFRAME 标签同样应被识别")
        void uppercaseIframe_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<IFRAME src=evil.com>"));
        }
    }

    @Nested
    @DisplayName("边界情况")
    class EdgeCaseTest {

        @Test
        @DisplayName("单独的 '<' 字符应判定为安全（无后续危险标签名）")
        void loneAngleBracket_shouldBeSafe() {
            assertTrue(XssFilter.isSafe("<"));
            assertTrue(XssFilter.isSafe("a < b"));
        }

        @Test
        @DisplayName("仅含 expression 关键字但无 '<' 前缀应判定为安全")
        void expressionWordAlone_shouldBeSafe() {
            // expression 不在 on* 分支，需 '<' 前缀才视为危险
            assertTrue(XssFilter.isSafe("regular expression"));
            assertFalse(XssFilter.isSafe("<expression>")); // <expression 命中 else 分支
        }
    }
}
