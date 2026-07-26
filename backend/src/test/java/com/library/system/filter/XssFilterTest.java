package com.library.system.filter;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link XssFilter#isSafe(String)} 单元测试。
 * <p>
 * 该静态方法是请求参数白名单/黑名单检测的核心入口，被 {@code XssFilter.doFilterInternal}
 * 用于决定是直接拒绝请求（返回 400）还是放行进入 {@link XssRequestWrapper} 二次过滤。
 * 一旦回归将导致：① XSS 攻击payload 绕过首道防线进入业务层；② 正常请求被误判为攻击而 400。
 * </p>
 */
@DisplayName("XssFilter - 请求参数安全检测")
class XssFilterTest extends BaseTest {

    // ==================== 安全输入应放行 ====================
    @Nested
    @DisplayName("安全输入")
    class SafeInputTest {

        @Test
        void shouldAcceptBlankString() {
            assertTrue(XssFilter.isSafe(""));
        }

        @Test
        void shouldAcceptNull() {
            // null 在生产中不会传入（调用前已 isBlank 检查），但行为应保持稳健
            assertTrue(XssFilter.isSafe(null));
        }

        @Test
        void shouldAcceptPlainChineseText() {
            assertTrue(XssFilter.isSafe("你好，世界"));
        }

        @Test
        void shouldAcceptPlainAlphanumeric() {
            assertTrue(XssFilter.isSafe("book123-456"));
        }

        @Test
        void shouldAcceptNormalEmail() {
            assertTrue(XssFilter.isSafe("reader@example.com"));
        }

        @Test
        void shouldAcceptNormalJsonLikeText() {
            // 纯文本字段中包含 'script' 字面词但无 '<'，不应误报
            assertTrue(XssFilter.isSafe("transcript of lecture"));
        }
    }

    // ==================== 危险标签应拒绝 ====================
    @Nested
    @DisplayName("危险标签检测")
    class DangerousTagTest {

        @ParameterizedTest
        @ValueSource(strings = {
                "<script>alert(1)</script>",
                "<script src='https://evil.com/x.js'></script>",
                "<SCRIPT>alert(1)</SCRIPT>",
                "<iframe src='javascript:alert(1)'></iframe>",
                "<object data='evil.swf'></object>",
                "<embed src='evil.swf'>",
                "<form action='evil.com'>",
                "<input onfocus='alert(1)'>",
                "<textarea>",
                "<link rel='stylesheet' href='evil.css'>",
                "<meta http-equiv='refresh' content='0;url=evil.com'>",
                "<style>body{background:url(javascript:alert(1))}</style>"
        })
        void shouldRejectDangerousTags(String payload) {
            assertFalse(XssFilter.isSafe(payload),
                    () -> "应拒绝危险 payload: " + payload);
        }

        @Test
        void shouldRejectScriptTagCaseInsensitive() {
            assertFalse(XssFilter.isSafe("<ScRiPt>alert(1)</ScRiPt>"));
        }

        @Test
        void shouldRejectJavascriptProtocol() {
            // javascript: 协议是 script 模式分支专门检测的
            assertFalse(XssFilter.isSafe("href=javascript:alert(1)"));
        }

        @Test
        void shouldRejectVbscriptProtocol() {
            assertFalse(XssFilter.isSafe("href=vbscript:msgbox(1)"));
        }
    }

    // ==================== 事件处理器检测 ====================
    @Nested
    @DisplayName("事件处理器检测")
    class EventHandlerTest {

        @ParameterizedTest
        @ValueSource(strings = {
                " onload=alert(1)",
                "\"onerror=alert(1)",
                "'onclick=alert(1)",
                "=onmouseover=alert(1)",
                "<img src=x onerror=alert(1)>"
        })
        void shouldRejectEventHandlers(String payload) {
            assertFalse(XssFilter.isSafe(payload),
                    () -> "应拒绝含事件处理器的 payload: " + payload);
        }

        @Test
        void shouldRejectOnloadWithLeadingSpace() {
            // 空格 + onload= 的常见变种
            assertFalse(XssFilter.isSafe(" data=x onload=alert(1)"));
        }

        @Test
        void shouldNotFalsePositiveOnBenignOnPrefix() {
            // "on" 出现在普通单词中，但前面没有 <、空格、引号、=，不应误报
            assertTrue(XssFilter.isSafe("onboarding flow"));
            assertTrue(XssFilter.isSafe("protocolontology"));
        }
    }

    // ==================== 边界与回归保护 ====================
    @Test
    @DisplayName("混合大小写仍可被检测")
    void shouldDetectMixedCasePayload() {
        assertFalse(XssFilter.isSafe("<ScRiPt Src=//evil.com>"));
        assertFalse(XssFilter.isSafe(" OnErRoR=alert(1)"));
    }

    @Test
    @DisplayName("带前导空白的 payload 仍可被检测")
    void shouldDetectPayloadWithLeadingWhitespace() {
        assertFalse(XssFilter.isSafe("   <script>alert(1)</script>"));
    }
}
