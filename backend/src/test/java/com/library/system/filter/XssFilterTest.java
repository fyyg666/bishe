package com.library.system.filter;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * XssFilter 安全检查的单元测试。
 * <p>
 * 仅测试纯静态方法 {@link XssFilter#isSafe(String)},该方法决定请求参数是否被
 * 判定为含XSS攻击载荷从而直接拒绝请求。该判定是Web应用首道输入校验关口,
 * 误判会导致请求被拒,漏判会导致存储型/反射型XSS。覆盖各类危险标签、事件处理器、
 * 协议、大小写变体以及正常文本不应被误报。
 * </p>
 */
@DisplayName("XssFilter 安全检查测试")
class XssFilterTest {

    @Nested
    @DisplayName("isSafe 边界与正常输入")
    class IsSafeBasics {

        @Test
        @DisplayName("null - 安全")
        void null_safe() {
            assertTrue(XssFilter.isSafe(null));
        }

        @Test
        @DisplayName("空字符串 - 安全")
        void empty_safe() {
            assertTrue(XssFilter.isSafe(""));
        }

        @Test
        @DisplayName("纯空白 - 安全")
        void blank_safe() {
            assertTrue(XssFilter.isSafe("   "));
        }

        @Test
        @DisplayName("普通英文文本 - 安全")
        void plainEnglish_safe() {
            assertTrue(XssFilter.isSafe("Hello World"));
            assertTrue(XssFilter.isSafe("user@example.com"));
        }

        @Test
        @DisplayName("普通中文文本 - 安全")
        void plainChinese_safe() {
            assertTrue(XssFilter.isSafe("中文内容abc123"));
            assertTrue(XssFilter.isSafe("图书借阅记录"));
        }

        @Test
        @DisplayName("正常含'on'子串但非事件处理器 - 安全(避免误报)")
        void onSubwordButNotHandler_safe() {
            assertTrue(XssFilter.isSafe("onboarding"));
            assertTrue(XssFilter.isSafe("London"));
            assertTrue(XssFilter.isSafe("connection"));
            assertTrue(XssFilter.isSafe("only"));
        }
    }

    @Nested
    @DisplayName("isSafe 危险标签检测")
    class IsSafeDangerousTags {

        @Test
        @DisplayName("<script标签 - 不安全")
        void scriptTag_unsafe() {
            assertFalse(XssFilter.isSafe("<script>alert(1)</script>"));
            assertFalse(XssFilter.isSafe("<SCRIPT>"));
            assertFalse(XssFilter.isSafe("<script src='evil.js'>"));
        }

        @Test
        @DisplayName("大小写混合<script - 不安全")
        void scriptTagMixedCase_unsafe() {
            assertFalse(XssFilter.isSafe("<ScRiPt>alert(1)</ScRiPt>"));
        }

        @Test
        @DisplayName("iframe标签 - 不安全")
        void iframe_unsafe() {
            assertFalse(XssFilter.isSafe("<iframe src='evil'></iframe>"));
        }

        @Test
        @DisplayName("object标签 - 不安全")
        void object_unsafe() {
            assertFalse(XssFilter.isSafe("<object data='evil.swf'>"));
        }

        @Test
        @DisplayName("embed标签 - 不安全")
        void embed_unsafe() {
            assertFalse(XssFilter.isSafe("<embed src='evil'>"));
        }

        @Test
        @DisplayName("form/input/textarea标签 - 不安全")
        void formTags_unsafe() {
            assertFalse(XssFilter.isSafe("<form action='evil'>"));
            assertFalse(XssFilter.isSafe("<textarea>"));
        }

        @Test
        @DisplayName("link/meta/style标签 - 不安全")
        void headTags_unsafe() {
            assertFalse(XssFilter.isSafe("<link rel='stylesheet' href='evil'>"));
            assertFalse(XssFilter.isSafe("<meta http-equiv='refresh'>"));
            assertFalse(XssFilter.isSafe("<style>body{x:1}</style>"));
        }

        @Test
        @DisplayName("<expression标签 - 不安全")
        void expressionTag_unsafe() {
            assertFalse(XssFilter.isSafe("<expression>"));
        }
    }

    @Nested
    @DisplayName("isSafe 危险协议检测")
    class IsSafeDangerousProtocols {

        @Test
        @DisplayName("javascript:协议 - 不安全")
        void javascriptProtocol_unsafe() {
            assertFalse(XssFilter.isSafe("javascript:alert(1)"));
        }

        @Test
        @DisplayName("JAVASCRIPT:大写 - 不安全(大小写不敏感)")
        void javascriptProtocolUppercase_unsafe() {
            assertFalse(XssFilter.isSafe("JAVASCRIPT:alert(1)"));
        }

        @Test
        @DisplayName("vbscript:协议 - 不安全")
        void vbscriptProtocol_unsafe() {
            assertFalse(XssFilter.isSafe("vbscript:msgbox"));
        }
    }

    @Nested
    @DisplayName("isSafe 事件处理器检测")
    class IsSafeEventHandlers {

        @Test
        @DisplayName("onerror - 各变体均不安全")
        void onerror_unsafe() {
            assertFalse(XssFilter.isSafe("<img onerror=alert(1)>"));
            assertFalse(XssFilter.isSafe("\"onerror=alert(1)"));
            assertFalse(XssFilter.isSafe("'onerror='alert(1)'"));
            assertFalse(XssFilter.isSafe(" onerror=alert(1)"));
            assertFalse(XssFilter.isSafe("=onerror=alert(1)"));
        }

        @Test
        @DisplayName("onload - 不安全")
        void onload_unsafe() {
            assertFalse(XssFilter.isSafe("<body onload=alert(1)>"));
        }

        @Test
        @DisplayName("onclick - 不安全")
        void onclick_unsafe() {
            assertFalse(XssFilter.isSafe("<div onclick=alert(1)>"));
        }

        @Test
        @DisplayName("onmouseover/onfocus/onblur/onchange/onsubmit - 不安全")
        void otherHandlers_unsafe() {
            assertFalse(XssFilter.isSafe("<a onmouseover=alert(1)>"));
            assertFalse(XssFilter.isSafe("<input onfocus=alert(1)>"));
            assertFalse(XssFilter.isSafe("<input onblur=alert(1)>"));
            assertFalse(XssFilter.isSafe("<select onchange=alert(1)>"));
            assertFalse(XssFilter.isSafe("<form onsubmit=alert(1)>"));
        }

        @Test
        @DisplayName("大小写混合事件处理器 - 不安全")
        void eventHandlersMixedCase_unsafe() {
            assertFalse(XssFilter.isSafe("<IMG OnErRoR=alert(1)>"));
        }
    }
}
