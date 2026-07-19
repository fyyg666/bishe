package com.library.system.filter;

import com.library.system.base.BaseTest;
import com.library.system.security.SecurityAuditLogger;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * XssFilter 单元测试
 *
 * 覆盖缺口：P2-013 修复将白名单从前缀匹配改为精确匹配，移除了/books、/seats等
 * 业务接口的白名单豁免；同时 {@link XssFilter#isSafe(String)} 是 XSS 防护的入口，
 * 此前无任何测试覆盖。本测试针对：
 * - isSafe 对 18 种危险模式的检测能力（正/反例）
 * - isWhitelisted 移除前缀匹配后的精确匹配语义（防止白名单回退）
 */
@DisplayName("XssFilter 单元测试")
class XssFilterTest extends BaseTest {

    @Mock
    private SecurityAuditLogger securityAuditLogger;

    @InjectMocks
    private XssFilter xssFilter;

    /**
     * 反射调用 private isWhitelisted(HttpServletRequest)
     * 该方法是 P2-013 修复的核心：从 contains/startsWith 改为精确匹配。
     */
    private boolean invokeIsWhitelisted(String requestUri, String contextPath) throws Exception {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn(requestUri);
        when(request.getContextPath()).thenReturn(contextPath == null ? "" : contextPath);

        Method method = XssFilter.class.getDeclaredMethod("isWhitelisted", HttpServletRequest.class);
        method.setAccessible(true);
        return (boolean) method.invoke(xssFilter, request);
    }

    @Nested
    @DisplayName("isSafe 危险内容检测（XSS 防护入口）")
    class IsSafeTests {

        @Test
        @DisplayName("null 与空白字符串应判定为安全")
        void isSafe_nullOrBlank_shouldReturnTrue() {
            assertTrue(XssFilter.isSafe(null));
            assertTrue(XssFilter.isSafe(""));
            assertTrue(XssFilter.isSafe("   "));
        }

        @Test
        @DisplayName("正常图书描述应判定为安全")
        void isSafe_normalContent_shouldReturnTrue() {
            assertTrue(XssFilter.isSafe("三体 - 刘慈欣"));
            assertTrue(XssFilter.isSafe("JavaScript 高级程序设计, 第4版"));
            assertTrue(XssFilter.isSafe("定价: 89.00 元"));
            assertTrue(XssFilter.isSafe("style: 简约现代"));
        }

        @Test
        @DisplayName("包含 <script 标签应判定为危险")
        void isSafe_scriptTag_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("<script>alert(1)</script>"));
            assertFalse(XssFilter.isSafe("<SCRIPT src=evil.js>"));
            assertFalse(XssFilter.isSafe("hello <script>alert('xss')</script> world"));
        }

        @Test
        @DisplayName("javascript: 协议应判定为危险")
        void isSafe_javascriptProtocol_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("javascript:alert(1)"));
            assertFalse(XssFilter.isSafe("vbscript:msgbox('xss')"));
        }

        @Test
        @DisplayName("危险 HTML 标签应判定为危险")
        void isSafe_dangerousHtmlTags_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("<iframe src=evil></iframe>"));
            assertFalse(XssFilter.isSafe("<object data=evil.swf>"));
            assertFalse(XssFilter.isSafe("<embed src=evil>"));
            assertFalse(XssFilter.isSafe("<form action=evil>"));
            assertFalse(XssFilter.isSafe("<meta http-equiv=refresh>"));
            assertFalse(XssFilter.isSafe("<link rel=stylesheet href=evil>"));
        }

        @Test
        @DisplayName("事件处理器应判定为危险")
        void isSafe_eventHandlers_shouldReturnFalse() {
            assertFalse(XssFilter.isSafe("<img src=x onerror=alert(1)>"));
            assertFalse(XssFilter.isSafe("<body onload=alert(1)>"));
            assertFalse(XssFilter.isSafe("<input onfocus=alert(1) autofocus>"));
            assertFalse(XssFilter.isSafe("<select onchange=alert(1)>"));
            assertFalse(XssFilter.isSafe("<form onsubmit=alert(1)>"));
        }
    }

    @Nested
    @DisplayName("P2-013 修复验证：白名单精确匹配（不得退化为前缀匹配）")
    class WhitelistExactMatchTests {

        @Test
        @DisplayName("/actuator/health 精确命中白名单")
        void isWhitelisted_actuatorHealth_shouldReturnTrue() throws Exception {
            assertTrue(invokeIsWhitelisted("/actuator/health", ""));
            // 真实场景：contextPath 必须是 URI 的前缀，剥离后才命中白名单
            assertTrue(invokeIsWhitelisted("/api/actuator/health", "/api"));
        }

        @Test
        @DisplayName("/actuator/info 精确命中白名单")
        void isWhitelisted_actuatorInfo_shouldReturnTrue() throws Exception {
            assertTrue(invokeIsWhitelisted("/actuator/info", ""));
        }

        @Test
        @DisplayName("P2-013 关键回归：/books 不应再被白名单豁免（移除前缀匹配）")
        void isWhitelisted_booksPath_shouldReturnFalse_afterP2_013Fix() throws Exception {
            // 修复前 /books 可能命中前缀匹配导致 XSS 过滤被绕过
            assertFalse(invokeIsWhitelisted("/books", ""),
                    "P2-013 修复回退：/books 不应在白名单中");
            assertFalse(invokeIsWhitelisted("/books/123", ""),
                    "P2-013 修复回退：/books/123 不应在白名单中");
        }

        @Test
        @DisplayName("P2-013 关键回归：/seats 不应再被白名单豁免")
        void isWhitelisted_seatsPath_shouldReturnFalse_afterP2_013Fix() throws Exception {
            assertFalse(invokeIsWhitelisted("/seats", ""));
            assertFalse(invokeIsWhitelisted("/seats/reserve", ""));
        }

        @Test
        @DisplayName("精确匹配：/actuator/healthX 不应命中白名单（防止前缀匹配回退）")
        void isWhitelisted_nearMatch_shouldReturnFalse() throws Exception {
            assertFalse(invokeIsWhitelisted("/actuator/healthX", ""),
                    "前缀匹配回退：/actuator/healthX 不应在白名单中");
            assertFalse(invokeIsWhitelisted("/actuator/health/sub", ""),
                    "前缀匹配回退：/actuator/health/sub 不应在白名单中");
            assertFalse(invokeIsWhitelisted("/actuator/infoX", ""));
            assertFalse(invokeIsWhitelisted("/actuator/healthity", ""));
        }

        @Test
        @DisplayName("带 contextPath 的路径应正确剥离 contextPath 后精确匹配")
        void isWhitelisted_withContextPath_shouldStripAndMatch() throws Exception {
            assertTrue(invokeIsWhitelisted("/api/v1/actuator/health", "/api/v1"));
            assertFalse(invokeIsWhitelisted("/api/v1/books", "/api/v1"));
        }

        @Test
        @DisplayName("其他业务路径均不应命中白名单")
        void isWhitelisted_otherPaths_shouldReturnFalse() throws Exception {
            assertFalse(invokeIsWhitelisted("/api/v1/auth/login", ""));
            assertFalse(invokeIsWhitelisted("/api/v1/readers", ""));
            assertFalse(invokeIsWhitelisted("/api/v1/borrows", ""));
            assertFalse(invokeIsWhitelisted("/", ""));
        }
    }

    @Nested
    @DisplayName("shouldNotFilter：OPTIONS 请求跳过 XSS 过滤")
    class ShouldNotFilterTests {

        @Test
        @DisplayName("OPTIONS 请求应跳过过滤")
        void shouldNotFilter_optionsRequest_shouldReturnTrue() {
            HttpServletRequest request = mock(HttpServletRequest.class);
            when(request.getMethod()).thenReturn("OPTIONS");

            assertTrue(xssFilter.shouldNotFilter(request));
        }

        @Test
        @DisplayName("GET 请求不应跳过过滤")
        void shouldNotFilter_getRequest_shouldReturnFalse() {
            HttpServletRequest request = mock(HttpServletRequest.class);
            when(request.getMethod()).thenReturn("GET");

            assertFalse(xssFilter.shouldNotFilter(request));
        }

        @Test
        @DisplayName("POST 请求不应跳过过滤")
        void shouldNotFilter_postRequest_shouldReturnFalse() {
            HttpServletRequest request = mock(HttpServletRequest.class);
            when(request.getMethod()).thenReturn("POST");

            assertFalse(xssFilter.shouldNotFilter(request));
        }
    }
}
