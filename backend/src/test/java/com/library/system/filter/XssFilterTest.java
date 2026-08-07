package com.library.system.filter;

import com.library.system.base.BaseTest;
import com.library.system.security.SecurityAuditLogger;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * XSS 过滤器单元测试。
 *
 * 覆盖动机：XssFilter 拦截每一个 HTTP 请求，白名单与危险模式检测一旦回归，要么
 * 放行 XSS、要么误杀合法请求。其 isSafe 静态检测与 doFilterInternal 的白名单/拦截
 * 分支此前无任何测试。本测试置于同包以访问 protected 方法。
 */
@DisplayName("XssFilter 安全过滤测试")
class XssFilterTest extends BaseTest {

    private SecurityAuditLogger securityAuditLogger;
    private FilterChain filterChain;
    private MockHttpServletRequest request;
    private MockHttpServletResponse response;
    private XssFilter xssFilter;

    @BeforeEach
    void setUp() {
        securityAuditLogger = mock(SecurityAuditLogger.class);
        filterChain = mock(FilterChain.class);
        request = new MockHttpServletRequest();
        response = new MockHttpServletResponse();
        xssFilter = new XssFilter(securityAuditLogger);
    }

    @Nested
    @DisplayName("isSafe 静态检测")
    class IsSafe {

        @Test
        void blank_shouldBeSafe() {
            assertTrue(XssFilter.isSafe(null));
            assertTrue(XssFilter.isSafe(""));
            assertTrue(XssFilter.isSafe("   "));
        }

        @Test
        void normalText_shouldBeSafe() {
            assertTrue(XssFilter.isSafe("hello world"));
            assertTrue(XssFilter.isSafe("数据库原理与应用"));
        }

        @Test
        void scriptTag_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<script>alert(1)</script>"));
        }

        @Test
        void javascriptProtocol_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("javascript:alert(1)"));
        }

        @Test
        void eventHandlerInTag_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<img onerror=alert(1) src=x>"));
        }

        @Test
        void iframeTag_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<iframe src=evil></iframe>"));
        }

        @Test
        void eventHandlerWordWithoutMarkup_shouldBeSafe() {
            // 单独出现的 onload 等单词（无 < / 空格 / 引号 / = 前缀）不应误判
            assertTrue(XssFilter.isSafe("onloading state"));
            assertTrue(XssFilter.isSafe("the operator"));
        }
    }

    @Nested
    @DisplayName("shouldNotFilter")
    class ShouldNotFilter {

        @Test
        void optionsRequest_shouldSkip() {
            request.setMethod("OPTIONS");
            assertTrue(xssFilter.shouldNotFilter(request));
        }

        @Test
        void getRequest_shouldNotSkip() {
            request.setMethod("GET");
            assertFalse(xssFilter.shouldNotFilter(request));
        }
    }

    @Nested
    @DisplayName("doFilterInternal 路由")
    class DoFilterInternal {

        @Test
        void whitelistedPath_shouldPassOriginalRequestWithoutWrapper() throws Exception {
            request.setMethod("GET");
            request.setRequestURI("/actuator/health");
            request.setContextPath("");

            xssFilter.doFilterInternal(request, response, filterChain);

            // 白名单直接放行原始 request，未包装
            verify(filterChain).doFilter(request, response);
            verify(securityAuditLogger, never())
                    .logXssDetection(org.mockito.ArgumentMatchers.anyString(),
                            org.mockito.ArgumentMatchers.anyString(),
                            org.mockito.ArgumentMatchers.anyString());
        }

        @Test
        void safeParam_shouldWrapAndProceed() throws Exception {
            request.setMethod("POST");
            request.setRequestURI("/api/books");
            request.setContextPath("");
            request.setParameter("title", "清明上河图");

            xssFilter.doFilterInternal(request, response, filterChain);

            // 放行时 request 被包装为 XssRequestWrapper
            verify(filterChain).doFilter(
                    org.mockito.ArgumentMatchers.argThat(arg -> arg instanceof XssRequestWrapper),
                    org.mockito.ArgumentMatchers.eq(response));
            assertEquals(200, response.getStatus());
        }

        @Test
        void dangerousParam_shouldReturn400AndNotInvokeChain() throws Exception {
            request.setMethod("POST");
            request.setRequestURI("/api/books");
            request.setContextPath("");
            request.setParameter("title", "<script>alert(1)</script>");

            xssFilter.doFilterInternal(request, response, filterChain);

            verify(filterChain, never()).doFilter(
                    org.mockito.ArgumentMatchers.any(),
                    org.mockito.ArgumentMatchers.any());
            assertEquals(400, response.getStatus());
            assertTrue(response.getContentAsString().contains("不安全内容"));
            verify(securityAuditLogger).logXssDetection("/api/books", "title",
                    "<script>alert(1)</script>");
        }
    }
}
