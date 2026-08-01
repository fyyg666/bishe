package com.library.system.filter;

import com.library.system.base.BaseTest;
import com.library.system.security.SecurityAuditLogger;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.io.ByteArrayInputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * XssFilter 单元测试
 * <p>
 * 覆盖 FIXED: P2-013 白名单精确匹配（移除/books、/seats等前缀匹配避免白名单过宽）
 * 以及 FIXED: P3-MEDIUM 移除 ContentCachingResponseWrapper 后的核心安全检测逻辑。
 */
@DisplayName("XssFilter 单元测试")
class XssFilterTest extends BaseTest {

    @Mock
    private SecurityAuditLogger securityAuditLogger;

    @InjectMocks
    private XssFilter xssFilter;

    @Mock
    private HttpServletRequest request;

    @Mock
    private HttpServletResponse response;

    @Mock
    private FilterChain filterChain;

    @Nested
    @DisplayName("isSafe - XSS 模式检测")
    class IsSafeTests {

        @Test
        @DisplayName("普通文本 - 应判定为安全")
        void normalText_shouldBeSafe() {
            assertTrue(XssFilter.isSafe("hello world"));
            assertTrue(XssFilter.isSafe("普通中文文本"));
            assertTrue(XssFilter.isSafe("user@example.com"));
        }

        @Test
        @DisplayName("空值和空白 - 应判定为安全")
        void blank_shouldBeSafe() {
            assertTrue(XssFilter.isSafe(null));
            assertTrue(XssFilter.isSafe(""));
            assertTrue(XssFilter.isSafe("   "));
        }

        @Test
        @DisplayName("script 标签 - 应判定为不安全")
        void scriptTag_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<script>alert(1)</script>"));
            assertFalse(XssFilter.isSafe("<SCRIPT src=evil.js>"));
            assertFalse(XssFilter.isSafe("javascript:alert(1)"));
            assertFalse(XssFilter.isSafe("vbscript:msgbox(1)"));
        }

        @Test
        @DisplayName("事件处理器 - 应判定为不安全")
        void eventHandlers_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<img onerror=alert(1)>"));
            assertFalse(XssFilter.isSafe("<body onload=alert(1)>"));
            assertFalse(XssFilter.isSafe("<input onclick=alert(1)>"));
            assertFalse(XssFilter.isSafe("<div onmouseover=alert(1)>"));
        }

        @Test
        @DisplayName("危险标签 (iframe/object/embed) - 应判定为不安全")
        void dangerousTags_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<iframe src=evil.com>"));
            assertFalse(XssFilter.isSafe("<object data=evil.swf>"));
            assertFalse(XssFilter.isSafe("<embed src=evil.swf>"));
            assertFalse(XssFilter.isSafe("<form action=evil.com>"));
        }

        @Test
        @DisplayName("大小写混合绕过尝试 - 应判定为不安全")
        void caseMixingBypass_shouldBeUnsafe() {
            assertFalse(XssFilter.isSafe("<ScRiPt>alert(1)</ScRiPt>"));
            assertFalse(XssFilter.isSafe("<IMG OnErRoR=alert(1)>"));
            assertFalse(XssFilter.isSafe("<IFRAME src=evil.com>"));
        }
    }

    @Nested
    @DisplayName("白名单精确匹配 (FIXED: P2-013 移除前缀匹配)")
    class WhitelistPrecisionTests {

        @Test
        @DisplayName("/actuator/health - 应跳过XSS检查直接放行")
        void actuatorHealth_shouldBypassXssCheck() throws Exception {
            when(request.getRequestURI()).thenReturn("/api/v1/actuator/health");
            when(request.getContextPath()).thenReturn("/api/v1");
            // 即使带 XSS 参数，白名单路径也应放行
            lenient().when(request.getParameterMap()).thenReturn(Map.of(
                    "q", new String[]{"<script>alert(1)</script>"}));

            xssFilter.doFilterInternal(request, response, filterChain);

            verify(filterChain).doFilter(any(), eq(response));
            verify(response, never()).setStatus(anyInt());
            verify(securityAuditLogger, never()).logXssDetection(anyString(), anyString(), anyString());
        }

        @Test
        @DisplayName("FIXED: /books 不应在白名单中（移除前缀匹配后）")
        void booksPath_shouldNotBeWhitelisted() throws Exception {
            when(request.getRequestURI()).thenReturn("/api/v1/books");
            when(request.getContextPath()).thenReturn("/api/v1");
            when(request.getParameterMap()).thenReturn(Map.of(
                    "q", new String[]{"<script>alert(1)</script>"}));
            StringWriter sw = new StringWriter();
            PrintWriter pw = new PrintWriter(sw);
            when(response.getWriter()).thenReturn(pw);

            xssFilter.doFilterInternal(request, response, filterChain);

            // /books 不在白名单 → XSS 参数应被检测并拒绝
            verify(response).setStatus(HttpServletResponse.SC_BAD_REQUEST);
            verify(securityAuditLogger).logXssDetection(eq("/api/v1/books"), eq("q"), contains("script"));
            verify(filterChain, never()).doFilter(any(), any());
        }

        @Test
        @DisplayName("安全参数的非白名单路径 - 应放行（不触发400）")
        void safeParams_nonWhitelistedPath_shouldPassThrough() throws Exception {
            when(request.getRequestURI()).thenReturn("/api/v1/books");
            when(request.getContextPath()).thenReturn("/api/v1");
            when(request.getParameterMap()).thenReturn(Map.of(
                    "title", new String[]{"Java编程思想"}));
            // XssRequestWrapper 构造时读取 InputStream，需提供空流避免 NPE
            when(request.getInputStream()).thenReturn(emptyServletInputStream());
            lenient().when(request.getCharacterEncoding()).thenReturn("UTF-8");

            xssFilter.doFilterInternal(request, response, filterChain);

            verify(filterChain).doFilter(any(), eq(response));
            verify(response, never()).setStatus(anyInt());
        }
    }

    @Nested
    @DisplayName("OPTIONS 请求跳过")
    class OptionsRequestTests {

        @Test
        @DisplayName("OPTIONS 请求 - shouldNotFilter 应返回 true")
        void optionsRequest_shouldNotFilter() {
            when(request.getMethod()).thenReturn("OPTIONS");

            assertTrue(xssFilter.shouldNotFilter(request));
        }

        @Test
        @DisplayName("GET 请求 - shouldNotFilter 应返回 false")
        void getRequest_shouldFilter() {
            when(request.getMethod()).thenReturn("GET");

            assertFalse(xssFilter.shouldNotFilter(request));
        }
    }

    /**
     * 构造一个空的 ServletInputStream，避免 XssRequestWrapper 读取 InputStream 时抛出 NPE。
     * 当请求未携带 body（GET 请求）时，getInputStream() 默认返回 null（mock 对象），
     * 而 XssRequestWrapper 构造函数会调用 readAllBytes()，故需提供空流。
     */
    private ServletInputStream emptyServletInputStream() {
        ByteArrayInputStream bais = new ByteArrayInputStream(new byte[0]);
        return new ServletInputStream() {
            @Override
            public boolean isFinished() {
                return bais.available() == 0;
            }

            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void setReadListener(ReadListener listener) {
                // 不支持异步读取
            }

            @Override
            public int read() {
                return bais.read();
            }
        };
    }
}
