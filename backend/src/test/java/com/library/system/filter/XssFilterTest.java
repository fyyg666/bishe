package com.library.system.filter;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link XssFilter#isSafe(String)} 单元测试
 * <p>
 * 该静态方法是 XSS 入口过滤器的核心判定逻辑，被 {@code XssFilter.doFilterInternal} 用于
 * 在请求进入业务层之前拦截危险参数。若 isSafe 误判（漏报），将直接放行 XSS 攻击载荷；
 * 若误报，则会阻断合法请求。本测试覆盖两类典型攻击向量与合法输入，锁定判定边界。
 * <p>
 * 仅测试纯静态方法，不涉及 Servlet 容器或 Spring 上下文，确保 deterministic 与隔离。
 */
@DisplayName("XssFilter.isSafe — XSS 载荷检测与合法输入放行")
class XssFilterTest extends BaseTest {

    // ==================== 安全输入应放行 ====================
    @Nested
    @DisplayName("安全输入：应返回 true")
    class SafeInputs {

        @Test
        @DisplayName("null 视为安全")
        void isSafe_null_safe() {
            assertTrue(XssFilter.isSafe(null));
        }

        @Test
        @DisplayName("空字符串视为安全")
        void isSafe_empty_safe() {
            assertTrue(XssFilter.isSafe(""));
        }

        @Test
        @DisplayName("纯空白字符串视为安全")
        void isSafe_blank_safe() {
            assertTrue(XssFilter.isSafe("   "));
        }

        @Test
        @DisplayName("普通文本应放行")
        void isSafe_plainText_safe() {
            assertTrue(XssFilter.isSafe("hello world"));
        }

        @Test
        @DisplayName("含中文与数字的正常查询参数应放行")
        void isSafe_chineseAndNumber_safe() {
            assertTrue(XssFilter.isSafe("三体 978-7-111-11111-1"));
        }

        @Test
        @DisplayName("普通 URL 查询参数应放行")
        void isSafe_urlQuery_safe() {
            assertTrue(XssFilter.isSafe("page=1&size=10&keyword=java"));
        }
    }

    // ==================== script 相关攻击应拦截 ====================
    @Nested
    @DisplayName("script 载荷：应返回 false")
    class ScriptPayloads {

        @Test
        @DisplayName("<script> 标签应拦截")
        void isSafe_scriptTag_blocked() {
            assertFalse(XssFilter.isSafe("<script>alert(1)</script>"));
        }

        @Test
        @DisplayName("javascript: 协议应拦截")
        void isSafe_javascriptProtocol_blocked() {
            assertFalse(XssFilter.isSafe("javascript:alert(1)"));
        }

        @Test
        @DisplayName("vbscript: 协议应拦截")
        void isSafe_vbscriptProtocol_blocked() {
            assertFalse(XssFilter.isSafe("vbscript:msgbox(1)"));
        }

        @Test
        @DisplayName("href 中的 javascript: 应拦截")
        void isSafe_hrefJavascript_blocked() {
            assertFalse(XssFilter.isSafe("<a href=\"javascript:alert(1)\">click</a>"));
        }

        @Test
        @DisplayName("大写 SCRIPT 标签应拦截（大小写不敏感）")
        void isSafe_uppercaseScript_blocked() {
            assertFalse(XssFilter.isSafe("<SCRIPT>alert(1)</SCRIPT>"));
        }
    }

    // ==================== 事件处理器攻击应拦截 ====================
    @Nested
    @DisplayName("事件处理器载荷：应返回 false")
    class EventHandlerPayloads {

        @Test
        @DisplayName("onerror 事件应拦截")
        void isSafe_onerror_blocked() {
            assertFalse(XssFilter.isSafe("<img src=x onerror=alert(1)>"));
        }

        @Test
        @DisplayName("onload 事件应拦截")
        void isSafe_onload_blocked() {
            assertFalse(XssFilter.isSafe("<body onload=alert(1)>"));
        }

        @Test
        @DisplayName("onclick 事件应拦截")
        void isSafe_onclick_blocked() {
            assertFalse(XssFilter.isSafe("<div onclick=alert(1)>x</div>"));
        }

        @Test
        @DisplayName("双引号包裹的事件处理器应拦截")
        void isSafe_quotedHandler_blocked() {
            assertFalse(XssFilter.isSafe("\"onfocus=alert(1)"));
        }
    }

    // ==================== 危险标签攻击应拦截 ====================
    @Nested
    @DisplayName("危险标签载荷：应返回 false")
    class DangerousTagPayloads {

        @Test
        @DisplayName("<iframe> 标签应拦截")
        void isSafe_iframe_blocked() {
            assertFalse(XssFilter.isSafe("<iframe src=evil></iframe>"));
        }

        @Test
        @DisplayName("<object> 标签应拦截")
        void isSafe_object_blocked() {
            assertFalse(XssFilter.isSafe("<object data=evil></object>"));
        }

        @Test
        @DisplayName("<embed> 标签应拦截")
        void isSafe_embed_blocked() {
            assertFalse(XssFilter.isSafe("<embed src=evil>"));
        }

        @Test
        @DisplayName("<style> 标签应拦截")
        void isSafe_style_blocked() {
            assertFalse(XssFilter.isSafe("<style>body{color:red}</style>"));
        }

        @Test
        @DisplayName("<meta> 标签应拦截")
        void isSafe_meta_blocked() {
            assertFalse(XssFilter.isSafe("<meta http-equiv=refresh content=0>"));
        }
    }
}
