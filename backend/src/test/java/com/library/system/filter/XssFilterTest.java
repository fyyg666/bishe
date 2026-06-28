package com.library.system.filter;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * XssFilter.isSafe() 单元测试
 *
 * 覆盖 XSS 过滤器的核心解析逻辑。isSafe() 是被所有非白名单请求参数调用的安全工具函数，
 * 解析规则复杂（事件处理器 / script / 危险标签 分支判断），且为 P2 修复后仅保留精确匹配白名单。
 * 本测试聚焦于：危险模式必须被拦截、正常文本不得误杀、边界输入安全处理。
 */
@DisplayName("XssFilter 安全检测测试")
class XssFilterTest extends BaseTest {

    @Nested
    @DisplayName("空白与正常输入 - 应判定为安全")
    class SafeInputTests {

        @Test
        @DisplayName("null 输入应安全")
        void isSafe_null_shouldBeSafe() {
            assertTrue(XssFilter.isSafe(null));
        }

        @Test
        @DisplayName("空字符串应安全")
        void isSafe_empty_shouldBeSafe() {
            assertTrue(XssFilter.isSafe(""));
        }

        @Test
        @DisplayName("纯空白字符串应安全")
        void isSafe_blank_shouldBeSafe() {
            assertTrue(XssFilter.isSafe("   "));
        }

        @Test
        @DisplayName("普通中文/英文文本应安全")
        void isSafe_normalText_shouldBeSafe() {
            assertTrue(XssFilter.isSafe("Hello World 你好世界"));
        }

        @Test
        @DisplayName("包含 on 子串但非事件处理器的单词应安全（避免误杀）")
        void isSafe_wordsContainingOnSubstring_shouldBeSafe() {
            // "on" 子串常见于正常单词，不应被误判为事件处理器
            assertTrue(XssFilter.isSafe("London is the capital"));
            assertTrue(XssFilter.isSafe("ontology concept"));
            assertTrue(XssFilter.isSafe("beyond python"));
        }

        @Test
        @DisplayName("合法书名/描述含 script 子串但非标签应安全")
        void isSafe_scriptSubstringNotAsTag_shouldBeSafe() {
            // "script" 作为单词一部分（无 "<" 前缀）不应被误杀
            assertTrue(XssFilter.isSafe("transcript of the meeting"));
            assertTrue(XssFilter.isSafe("description about postscript"));
        }
    }

    @Nested
    @DisplayName("script 与脚本协议 - 应判定为危险")
    class ScriptDetectionTests {

        @Test
        @DisplayName("<script> 标签应被拦截")
        void isSafe_scriptTag_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<script>alert(1)</script>"));
        }

        @Test
        @DisplayName("大写 <SCRIPT> 标签应被拦截（大小写不敏感）")
        void isSafe_uppercaseScriptTag_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<SCRIPT SRC=evil.js></SCRIPT>"));
        }

        @Test
        @DisplayName("<script 残片（未闭合）应被拦截")
        void isSafe_scriptFragment_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<script src=x"));
        }

        @Test
        @DisplayName("javascript: 协议应被拦截")
        void isSafe_javascriptProtocol_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("javascript:alert(document.cookie)"));
        }

        @Test
        @DisplayName("vbscript: 协议应被拦截")
        void isSafe_vbscriptProtocol_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("vbscript:msgbox(\"xss\")"));
        }

        @Test
        @DisplayName("大小写混合 JAVASCRIPT: 协议应被拦截")
        void isSafe_mixedCaseJavascriptProtocol_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("JaVaScRiPt:alert(1)"));
        }
    }

    @Nested
    @DisplayName("事件处理器注入 - 应判定为危险")
    class EventHandlerDetectionTests {

        @Test
        @DisplayName("空格前缀的 onerror 事件应被拦截")
        void isSafe_onerrorWithSpace_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<img src=x onerror=alert(1)>"));
        }

        @Test
        @DisplayName("双引号前缀的 onload 事件应被拦截")
        void isSafe_onloadAfterQuote_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<body \"onload=alert(1)>"));
        }

        @Test
        @DisplayName("单引号前缀的 onclick 事件应被拦截")
        void isSafe_onclickAfterSingleQuote_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("x'onclick='alert(1)"));
        }

        @Test
        @DisplayName("尖括号前缀的 onmouseover 事件应被拦截")
        void isSafe_onmouseoverAfterAngleBracket_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<onmouseover=test"));
        }

        @Test
        @DisplayName("等号前缀的 onfocus 事件应被拦截")
        void isSafe_onfocusAfterEquals_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("x=onfocus=alert(1)"));
        }

        @Test
        @DisplayName("onsubmit 事件应被拦截")
        void isSafe_onsubmit_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<form onsubmit=alert(1)>"));
        }
    }

    @Nested
    @DisplayName("危险 HTML 标签 - 应判定为危险")
    class DangerousTagTests {

        @Test
        @DisplayName("<iframe> 标签应被拦截")
        void isSafe_iframeTag_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<iframe src=evil.com>"));
        }

        @Test
        @DisplayName("<object> 标签应被拦截")
        void isSafe_objectTag_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<object data=evil.swf>"));
        }

        @Test
        @DisplayName("<embed> 标签应被拦截")
        void isSafe_embedTag_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<embed src=evil.swf>"));
        }

        @Test
        @DisplayName("<form> 标签应被拦截")
        void isSafe_formTag_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<form action=evil.com>"));
        }

        @Test
        @DisplayName("<input> 标签应被拦截")
        void isSafe_inputTag_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<input type=text>"));
        }

        @Test
        @DisplayName("<meta> 标签应被拦截")
        void isSafe_metaTag_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<meta http-equiv=refresh>"));
        }

        @Test
        @DisplayName("<style> 标签应被拦截")
        void isSafe_styleTag_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<style>body{color:red}</style>"));
        }

        @Test
        @DisplayName("<link> 标签应被拦截")
        void isSafe_linkTag_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<link rel=stylesheet href=evil.css>"));
        }
    }

    @Nested
    @DisplayName("边界与极端输入")
    class EdgeCaseTests {

        @Test
        @DisplayName("仅 < 字符应安全（无完整危险模式）")
        void isSafe_loneAngleBracket_shouldBeSafe() {
            assertTrue(XssFilter.isSafe("<"));
        }

        @Test
        @DisplayName("混合大小写 <ScRiPt> 应被拦截")
        void isSafe_mixedCaseScriptTag_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<ScRiPt>alert(1)</ScRiPt>"));
        }

        @Test
        @DisplayName("嵌套在其他文本中的 <iframe> 应被拦截")
        void isSafe_iframeEmbeddedInText_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("click here <iframe src=evil> now"));
        }
    }
}
