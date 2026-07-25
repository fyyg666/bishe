package com.library.system.filter;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

/**
 * XSS 过滤器核心检测逻辑测试
 * <p>
 * {@link XssFilter#isSafe(String)} 是请求参数白名单/黑名单检测的第一道防线，
 * 涵盖 21 种危险模式与上下文敏感匹配（事件处理器需前缀触发）。
 * 白名单此前曾因前缀匹配被过度放宽（P2-013），现回归为精确匹配。
 * 本测试锁定各危险模式的检测行为与正常文本的放行行为。
 * </p>
 */
@DisplayName("XssFilter 单元测试")
class XssFilterTest extends BaseTest {

    @Nested
    @DisplayName("isSafe - 空白输入放行")
    class BlankInputTests {
        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   ", "\t", "\n"})
        void isSafe_blankOrNull_shouldReturnTrue(String input) {
            assertTrue(XssFilter.isSafe(input));
        }
    }

    @Nested
    @DisplayName("isSafe - 正常文本放行")
    class SafeContentTests {
        @ParameterizedTest
        @ValueSource(strings = {
                "普通文本",
                "hello world",
                "用户名: 张三",
                "1234567890",
                "test@example.com",
                "description of the book",
                "iframe discussion topic",
                "style and fashion",
                "expression of interest"
        })
        void isSafe_normalText_shouldReturnTrue(String input) {
            assertTrue(XssFilter.isSafe(input));
        }
    }

    @Nested
    @DisplayName("isSafe - script 标签与脚本协议")
    class ScriptPatternTests {
        @ParameterizedTest
        @ValueSource(strings = {
                "<script>alert(1)</script>",
                "<SCRIPT src=evil.js>",
                "<script/",
                "javascript:alert(1)",
                "JavaScript:prompt(1)",
                "vbscript:msgbox",
                "VBScript:msgbox"
        })
        void isSafe_scriptRelated_shouldReturnFalse(String input) {
            assertFalse(XssFilter.isSafe(input));
        }

        @Test
        void isSafe_wordScriptWithoutTagOrProtocol_shouldReturnTrue() {
            // "script" 作为普通单词（无 < 前缀、非 javascript: 协议）应放行
            assertTrue(XssFilter.isSafe("transcription of the script"));
        }
    }

    @Nested
    @DisplayName("isSafe - 事件处理器 (on* 模式)")
    class EventHandlerTests {
        @ParameterizedTest
        @ValueSource(strings = {
                "<img onerror=alert(1)>",      // <onerror
                "x onerror=alert(1)",          //  onerror (空格前缀)
                "\"onfocus=alert(1)",          // "onfocus (双引号前缀)
                "'onclick=alert(1)",           // 'onclick (单引号前缀)
                "=onload=alert(1)"             // =onload (= 前缀)
        })
        void isSafe_eventHandlerWithTriggerPrefix_shouldReturnFalse(String input) {
            assertFalse(XssFilter.isSafe(input));
        }

        @Test
        void isSafe_eventHandlerWithoutTriggerPrefix_shouldReturnTrue() {
            // "onerror=alert(1)" 无触发前缀时按当前规则放行 — 锁定当前行为
            assertTrue(XssFilter.isSafe("onerror=alert(1)"));
        }
    }

    @Nested
    @DisplayName("isSafe - 危险 HTML 标签 (<tag 模式)")
    class DangerousTagTests {
        @ParameterizedTest
        @ValueSource(strings = {
                "<iframe src=evil>",
                "<object data=evil>",
                "<embed src=evil>",
                "<form>",
                "<input>",
                "<textarea>",
                "<link rel=stylesheet>",
                "<meta http-equiv=refresh>",
                "<style>body{color:red}"
        })
        void isSafe_dangerousTag_shouldReturnFalse(String input) {
            assertFalse(XssFilter.isSafe(input));
        }

        @Test
        void isSafe_tagWordWithoutOpenBracket_shouldReturnTrue() {
            // "iframe" 等单词无 "<" 前缀时应放行
            assertTrue(XssFilter.isSafe("the iframe element is deprecated"));
        }
    }

    @Nested
    @DisplayName("isSafe - 大小写归一化")
    class CaseInsensitiveTests {
        @ParameterizedTest
        @CsvSource({
                "<SCRIPT>alert(1), false",
                "<ScRiPt>payload, false",
                "<Img OnErRoR=alert(1)>, false",
                "<IFRAME src=x>, false",
                "<STYLE>body{}, false"
        })
        void isSafe_mixedCase_shouldBeDetected(String input, boolean expected) {
            assertEquals(expected, XssFilter.isSafe(input));
        }
    }
}
