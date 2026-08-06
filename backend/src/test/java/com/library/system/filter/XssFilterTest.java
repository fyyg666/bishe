package com.library.system.filter;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * XssFilter.isSafe 单元测试
 *
 * isSafe 是 XssFilter 的核心数据验证逻辑，对全部请求参数进行 XSS 危险标签检测，
 * 决定请求是直接拒绝（400）还是放行进入过滤包装器。该函数下游被所有非白名单接口使用，
 * 一旦漏判会导致存储型/反射型 XSS，一旦误判会拒绝正常请求。原先无任何测试覆盖。
 *
 * 注：近期 XssFilter 修复移除了 ContentCachingResponseWrapper（避免截断响应体），
 * 本测试聚焦于 isSafe 的检测逻辑（数据验证维度），响应体完整性的验证留给集成测试。
 */
@DisplayName("XssFilter.isSafe 单元测试 — XSS 危险标签检测覆盖")
class XssFilterTest extends BaseTest {

    @Nested
    @DisplayName("安全内容 - 应放行")
    class SafeContentTests {

        @Test
        @DisplayName("null 内容应判为安全")
        void isSafe_null_shouldReturnTrue() {
            assertTrue(XssFilter.isSafe(null));
        }

        @Test
        @DisplayName("空字符串应判为安全")
        void isSafe_empty_shouldReturnTrue() {
            assertTrue(XssFilter.isSafe(""));
        }

        @Test
        @DisplayName("纯空白应判为安全")
        void isSafe_blank_shouldReturnTrue() {
            assertTrue(XssFilter.isSafe("   "));
        }

        @Test
        @DisplayName("正常英文文本应判为安全")
        void isSafe_normalText_shouldReturnTrue() {
            assertTrue(XssFilter.isSafe("hello world"));
            assertTrue(XssFilter.isSafe("a normal book title"));
        }

        @Test
        @DisplayName("正常中文文本应判为安全")
        void isSafe_chineseText_shouldReturnTrue() {
            assertTrue(XssFilter.isSafe("测试图书标题"));
            assertTrue(XssFilter.isSafe("作者：张三，出版社：清华"));
        }

        @Test
        @DisplayName("含合法 HTML 实体的正常内容应判为安全")
        void isSafe_htmlEntities_shouldReturnTrue() {
            assertTrue(XssFilter.isSafe("a < b && b > c"));
            assertTrue(XssFilter.isSafe("price: 39.00"));
        }
    }

    @Nested
    @DisplayName("script 标签与脚本协议 - 应拒绝")
    class ScriptTests {

        @Test
        @DisplayName("<script> 标签应判为不安全")
        void isSafe_scriptTag_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("<script>alert(1)</script>"));
        }

        @Test
        @DisplayName("大小写混合 <ScRiPt> 应判为不安全")
        void isSafe_mixedCaseScript_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("<ScRiPt>alert(1)</ScRiPt>"));
        }

        @Test
        @DisplayName("javascript: 协议应判为不安全")
        void isSafe_javascriptProtocol_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("javascript:alert(1)"));
        }

        @Test
        @DisplayName("vbscript: 协议应判为不安全")
        void isSafe_vbscriptProtocol_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("vbscript:msgbox(1)"));
        }

        @Test
        @DisplayName("<script src=...> 应判为不安全")
        void isSafe_scriptWithSrc_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("<script src=https://evil.com/x.js></script>"));
        }
    }

    @Nested
    @DisplayName("事件处理器 - 应拒绝")
    class EventHandlerTests {

        @Test
        @DisplayName("<img onerror=...> 应判为不安全")
        void isSafe_imgOnerror_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("<img src=x onerror=alert(1)>"));
        }

        @Test
        @DisplayName("<body onload=...> 应判为不安全")
        void isSafe_bodyOnload_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("<body onload=alert(1)>"));
        }

        @Test
        @DisplayName("onclick 事件应判为不安全")
        void isSafe_onclick_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("<div onclick=alert(1)>click</div>"));
        }

        @Test
        @DisplayName("引号包裹的事件处理器应判为不安全")
        void isSafe_quotedEventHandler_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("<a href=\"#\" onclick=\"alert(1)\">"));
        }
    }

    @Nested
    @DisplayName("危险嵌套标签 - 应拒绝")
    class DangerousTagTests {

        @Test
        @DisplayName("<iframe> 应判为不安全")
        void isSafe_iframe_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("<iframe src=evil></iframe>"));
        }

        @Test
        @DisplayName("<style> 应判为不安全")
        void isSafe_style_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("<style>body{color:red}</style>"));
        }

        @Test
        @DisplayName("<object> 应判为不安全")
        void isSafe_object_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("<object data=evil></object>"));
        }

        @Test
        @DisplayName("<embed> 应判为不安全")
        void isSafe_embed_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("<embed src=evil>"));
        }

        @Test
        @DisplayName("<meta http-equiv=refresh> 应判为不安全")
        void isSafe_metaRefresh_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("<meta http-equiv=refresh content=0;url=evil>"));
        }

        @Test
        @DisplayName("<form> 应判为不安全")
        void isSafe_form_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("<form action=evil></form>"));
        }

        @Test
        @DisplayName("<input> 应判为不安全")
        void isSafe_input_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("<input type=text name=x>"));
        }

        @Test
        @DisplayName("<link> 应判为不安全")
        void isSafe_link_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("<link rel=stylesheet href=evil>"));
        }
    }

    @Nested
    @DisplayName("混淆与变体 - 应拒绝")
    class ObfuscationTests {

        @Test
        @DisplayName("大小写混合 <IFRAME> 应判为不安全")
        void isSafe_uppercaseIframe_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("<IFRAME SRC=evil></IFRAME>"));
        }

        @Test
        @DisplayName("混合大小写 <Style> 应判为不安全")
        void isSafe_mixedCaseStyle_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("<Style>body{}</Style>"));
        }

        @Test
        @DisplayName("JAVASCRIPT: 大写协议应判为不安全")
        void isSafe_uppercaseJavascriptProtocol_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("JAVASCRIPT:alert(1)"));
        }
    }
}
