package com.library.system.filter;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * XssFilter.isSafe 单元测试
 *
 * isSafe 是 XSS 防御的核心判定函数，被 XssFilter.doFilterInternal 用于拦截
 * 含危险脚本/事件处理器/危险标签的请求参数。此前无任何测试覆盖，一旦该判定
 * 退化（例如误判为安全），将直接绕过整个 XSS 防护层。以下用例锁定关键攻击
 * 向量的拦截行为与正常内容的放行行为。
 */
@DisplayName("XssFilter.isSafe XSS 判定测试")
class XssFilterTest extends BaseTest {

    @Test
    @DisplayName("空白内容应判定为安全")
    void isSafe_blank_shouldReturnTrue() {
        assertTrue(XssFilter.isSafe(""));
        assertTrue(XssFilter.isSafe(null));
        assertTrue(XssFilter.isSafe("   "));
    }

    @Test
    @DisplayName("普通文本应判定为安全")
    void isSafe_normalText_shouldReturnTrue() {
        assertTrue(XssFilter.isSafe("Hello World"));
        assertTrue(XssFilter.isSafe("图书管理系统"));
        assertTrue(XssFilter.isSafe("user@example.com"));
    }

    @Test
    @DisplayName("<script> 标签应被拦截")
    void isSafe_scriptTag_shouldReturnFalse() {
        assertFalse(XssFilter.isSafe("<script>alert(1)</script>"));
        assertFalse(XssFilter.isSafe("<SCRIPT src=evil.js>"));
        assertFalse(XssFilter.isSafe("text<Script>"));
    }

    @Test
    @DisplayName("javascript:/vbscript: 协议应被拦截")
    void isSafe_scriptProtocol_shouldReturnFalse() {
        assertFalse(XssFilter.isSafe("javascript:alert(1)"));
        assertFalse(XssFilter.isSafe("JAVASCRIPT:alert(1)"));
        assertFalse(XssFilter.isSafe("vbscript:msgbox"));
    }

    @Test
    @DisplayName("事件处理器（onerror/onload 等）应被拦截")
    void isSafe_eventHandler_shouldReturnFalse() {
        assertFalse(XssFilter.isSafe("<img src=x onerror=alert(1)>"));
        assertFalse(XssFilter.isSafe("<body onload=alert(1)>"));
        assertFalse(XssFilter.isSafe("\" onmouseover=\"alert(1)"));
        assertFalse(XssFilter.isSafe("' onclick='alert(1)"));
    }

    @Test
    @DisplayName("危险标签（iframe/object/embed/style 等）应被拦截")
    void isSafe_dangerousTags_shouldReturnFalse() {
        assertFalse(XssFilter.isSafe("<iframe src=evil></iframe>"));
        assertFalse(XssFilter.isSafe("<object data=evil.swf>"));
        assertFalse(XssFilter.isSafe("<embed src=evil>"));
        assertFalse(XssFilter.isSafe("<style>*{x:expression(alert(1))}</style>"));
        assertFalse(XssFilter.isSafe("<meta http-equiv=refresh>"));
    }
}
