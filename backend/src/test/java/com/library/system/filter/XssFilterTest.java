package com.library.system.filter;

import com.library.system.base.BaseTest;
import com.library.system.security.SecurityAuditLogger;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;

import java.io.ByteArrayInputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * XSS 过滤器测试
 * <p>
 * {@link XssFilter#isSafe(String)} 是请求参数安全判定的核心入口，决定是否放行或拒绝请求。
 * 检测规则覆盖 script 标签、javascript 协议、事件处理器等多种向量，回归将导致 XSS 攻击
 * 绕过或正常请求被误拒。白名单采用精确匹配（P2-013 修复），亦需防止前缀匹配回退。
 * </p>
 */
@DisplayName("XssFilter 安全检测测试")
class XssFilterTest extends BaseTest {

    @Mock
    private SecurityAuditLogger securityAuditLogger;

    @Mock
    private HttpServletRequest request;

    @Mock
    private HttpServletResponse response;

    @Mock
    private FilterChain filterChain;

    private XssFilter xssFilter;
    private StringWriter responseWriter;

    @BeforeEach
    void setUp() throws Exception {
        xssFilter = new XssFilter(securityAuditLogger);
        responseWriter = new StringWriter();
        lenient().when(response.getWriter()).thenReturn(new PrintWriter(responseWriter));
        lenient().when(request.getContextPath()).thenReturn("");
        lenient().when(request.getMethod()).thenReturn("POST");
        // XssRequestWrapper 构造时会读取请求体，需返回非 null 的 InputStream
        lenient().when(request.getInputStream())
                .thenReturn(new ByteArrayInputStream(new byte[0]));
    }

    @Nested
    @DisplayName("isSafe 静态检测")
    class IsSafeTest {
        @Test
        void shouldReturnTrueForBlankOrNull() {
            assertTrue(XssFilter.isSafe(null));
            assertTrue(XssFilter.isSafe(""));
            assertTrue(XssFilter.isSafe("   "));
        }

        @Test
        void shouldReturnTrueForNormalText() {
            assertTrue(XssFilter.isSafe("hello world"));
            assertTrue(XssFilter.isSafe("图书名称：Java编程思想"));
            assertTrue(XssFilter.isSafe("a < b and b > c"));
        }

        @Test
        void shouldDetectScriptTag() {
            assertFalse(XssFilter.isSafe("<script>alert(1)</script>"));
            assertFalse(XssFilter.isSafe("<SCRIPT src='x.js'>"));
        }

        @Test
        void shouldDetectJavascriptProtocol() {
            assertFalse(XssFilter.isSafe("<a href=\"javascript:alert(1)\">"));
            assertFalse(XssFilter.isSafe("javascript:alert(document.cookie)"));
        }

        @Test
        void shouldDetectVbscriptProtocol() {
            assertFalse(XssFilter.isSafe("<a href=\"vbscript:msgbox(1)\">"));
        }

        @Test
        void shouldDetectEventHandlersWithVariousDelimiters() {
            // 事件处理器需以特定前缀出现才判定为危险，避免误伤普通单词
            assertFalse(XssFilter.isSafe("<img src=x onerror=alert(1)>"));
            assertFalse(XssFilter.isSafe("\"onload=alert(1)"));
            assertFalse(XssFilter.isSafe("'onclick=alert(1)"));
            assertFalse(XssFilter.isSafe(" onfocus=alert(1)"));
            assertFalse(XssFilter.isSafe("=onmouseover=alert(1)"));
        }

        @Test
        void shouldDetectDangerousTags() {
            assertFalse(XssFilter.isSafe("<iframe src='evil.com'>"));
            assertFalse(XssFilter.isSafe("<object data='x'>"));
            assertFalse(XssFilter.isSafe("<embed src='x'>"));
            assertFalse(XssFilter.isSafe("<form action='x'>"));
            assertFalse(XssFilter.isSafe("<input type='text'>"));
            assertFalse(XssFilter.isSafe("<style>.x{}</style>"));
            assertFalse(XssFilter.isSafe("<meta http-equiv='refresh'>"));
            assertFalse(XssFilter.isSafe("<link rel='stylesheet' href='x'>"));
        }

        @Test
        void shouldBeCaseInsensitive() {
            assertFalse(XssFilter.isSafe("<ScRiPt>alert(1)</ScRiPt>"));
            assertFalse(XssFilter.isSafe("<IMG SRC=X ONERROR=alert(1)>"));
            assertFalse(XssFilter.isSafe("JAVASCRIPT:alert(1)"));
        }

        @Test
        void shouldNotFalsePositiveOnPlainWords() {
            // "on" 开头的普通英文单词不应被误判（无危险前缀）
            assertTrue(XssFilter.isSafe("on monday we read"));
            assertTrue(XssFilter.isSafe("expression of interest"));
            assertTrue(XssFilter.isSafe("style and design"));
        }
    }

    @Nested
    @DisplayName("过滤器请求处理")
    class FilterDoFilterTest {
        @Test
        void shouldRejectRequestWithDangerousParam() throws Exception {
            Map<String, String[]> params = new HashMap<>();
            params.put("name", new String[]{"<script>alert(1)</script>"});
            when(request.getParameterMap()).thenReturn(params);
            when(request.getRequestURI()).thenReturn("/api/books");

            xssFilter.doFilterInternal(request, response, filterChain);

            verify(response).setStatus(HttpServletResponse.SC_BAD_REQUEST);
            verify(securityAuditLogger).logXssDetection(eq("/api/books"), eq("name"), contains("<script"));
            // 被拒绝时不应继续调用过滤器链
            verify(filterChain, never()).doFilter(any(), any());
            assertTrue(responseWriter.toString().contains("\"code\":400"));
        }

        @Test
        void shouldWrapAndContinueForSafeRequest() throws Exception {
            Map<String, String[]> params = new HashMap<>();
            params.put("name", new String[]{"普通书名"});
            when(request.getParameterMap()).thenReturn(params);
            when(request.getRequestURI()).thenReturn("/api/books");

            xssFilter.doFilterInternal(request, response, filterChain);

            // 安全请求应继续过滤器链，且使用 XssRequestWrapper 包装
            verify(filterChain).doFilter(any(XssRequestWrapper.class), eq(response));
            verify(securityAuditLogger, never()).logXssDetection(anyString(), anyString(), anyString());
        }

        @Test
        void shouldBypassWhitelistedPath() throws Exception {
            // 白名单路径应跳过 XSS 过滤直接放行（不包装、不检查参数）
            when(request.getRequestURI()).thenReturn("/actuator/health");

            xssFilter.doFilterInternal(request, response, filterChain);

            verify(filterChain).doFilter(eq(request), eq(response));
            verify(securityAuditLogger, never()).logXssDetection(anyString(), anyString(), anyString());
        }

        @Test
        void shouldNotFilterOptionsRequest() {
            when(request.getMethod()).thenReturn("OPTIONS");
            assertTrue(xssFilter.shouldNotFilter(request));
        }

        @Test
        void shouldFilterNonOptionsRequest() {
            when(request.getMethod()).thenReturn("GET");
            assertFalse(xssFilter.shouldNotFilter(request));
        }

        @Test
        void shouldUseExactMatchNotPrefixForWhitelist() throws Exception {
            // P2-013 修复：白名单应精确匹配，/actuator/healthX 不应被放行
            when(request.getParameterMap()).thenReturn(Collections.emptyMap());
            when(request.getRequestURI()).thenReturn("/actuator/healthX");

            xssFilter.doFilterInternal(request, response, filterChain);

            // 非白名单路径会进入正常过滤流程（包装请求）
            verify(filterChain).doFilter(any(XssRequestWrapper.class), eq(response));
        }
    }
}
