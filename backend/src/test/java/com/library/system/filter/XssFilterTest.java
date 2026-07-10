package com.library.system.filter;

import com.library.system.security.SecurityAuditLogger;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.springframework.mock.web.MockFilterChain;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * XssFilter 在 15b761a 中由"静默剥离标签"改为"检测即拒绝(400)+安全审计"，
 * 其 isSafe() 为复杂解析逻辑（事件处理器/危险标签/协议）。此前无测试覆盖，
 * 本类固化检测边界与拒绝/放行/白名单行为，防止安全策略被回归破坏。
 */
@DisplayName("XssFilter 单元测试")
class XssFilterTest {

    @Mock
    private SecurityAuditLogger securityAuditLogger;

    private XssFilter filter;

    @BeforeEach
    void setUp() {
        org.mockito.MockitoAnnotations.openMocks(this);
        filter = new XssFilter(securityAuditLogger);
    }

    @Nested
    @DisplayName("isSafe 危险内容检测边界")
    class IsSafeTests {

        @Test
        @DisplayName("空值视为安全")
        void blank_isSafe() {
            assertTrue(XssFilter.isSafe(null));
            assertTrue(XssFilter.isSafe(""));
            assertTrue(XssFilter.isSafe("   "));
        }

        @Test
        @DisplayName("普通文本与作为普通单词的 script 视为安全（检测为标签/协议感知，而非关键字盲杀）")
        void normalText_isSafe() {
            assertTrue(XssFilter.isSafe("Java编程思想"));
            assertTrue(XssFilter.isSafe("java script 入门")); // "script" 作为普通单词，非 <script
        }

        @Test
        @DisplayName("script 标签与脚本协议被拦截")
        void scriptAndProtocols_notSafe() {
            assertFalse(XssFilter.isSafe("<script>alert(1)</script>"));
            assertFalse(XssFilter.isSafe("javascript:alert(1)"));
            assertFalse(XssFilter.isSafe("vbscript:msgbox(1)"));
        }

        @Test
        @DisplayName("危险标签被拦截")
        void dangerousTags_notSafe() {
            assertFalse(XssFilter.isSafe("<iframe src='x'>"));
            assertFalse(XssFilter.isSafe("<style>body{color:red}</style>"));
            assertFalse(XssFilter.isSafe("<meta http-equiv='refresh'>"));
        }

        @Test
        @DisplayName("事件处理器（空格/引号/= 前缀的 onerror）被拦截")
        void eventHandlers_notSafe() {
            assertFalse(XssFilter.isSafe("<img src=x onerror=alert(1)>"));
            assertFalse(XssFilter.isSafe("\"onerror=alert(1)"));
            assertFalse(XssFilter.isSafe("x onfocus=alert(1)"));
        }
    }

    @Nested
    @DisplayName("doFilterInternal 请求处置")
    class DoFilterTests {

        @Test
        @DisplayName("白名单路径直接放行，不解析参数、不审计")
        void whitelistPath_passesThrough() throws Exception {
            HttpServletRequest request = mock(HttpServletRequest.class);
            HttpServletResponse response = mock(HttpServletResponse.class);
            MockFilterChain chain = new MockFilterChain();
            when(request.getRequestURI()).thenReturn("/actuator/health");
            when(request.getContextPath()).thenReturn("");

            filter.doFilterInternal(request, response, chain);

            assertSame(request, chain.getRequest(), "白名单应使用原始请求放行");
            verifyNoInteractions(securityAuditLogger);
            verify(response, never()).setStatus(anyInt());
        }

        @Test
        @DisplayName("含危险参数的请求被拒绝：返回 400、记录安全审计、不进入后续过滤器链")
        void unsafeParam_rejectedWith400AndAudited() throws Exception {
            HttpServletRequest request = mock(HttpServletRequest.class);
            HttpServletResponse response = mock(HttpServletResponse.class);
            MockFilterChain chain = new MockFilterChain();
            StringWriter body = new StringWriter();
            when(request.getRequestURI()).thenReturn("/api/books");
            when(request.getContextPath()).thenReturn("");
            when(request.getParameterMap()).thenReturn(Map.of("q",
                    new String[]{"<script>alert(1)</script>"}));
            when(response.getWriter()).thenReturn(new PrintWriter(body));

            filter.doFilterInternal(request, response, chain);

            assertNull(chain.getRequest(), "危险请求不应进入过滤器链");
            verify(response).setStatus(HttpServletResponse.SC_BAD_REQUEST);
            verify(securityAuditLogger).logXssDetection("/api/books", "q", "<script>alert(1)</script>");
            assertTrue(body.toString().contains("请求包含不安全内容"));
        }

        @Test
        @DisplayName("安全参数请求被放行到后续过滤器链")
        void safeParam_passesThrough() throws Exception {
            HttpServletRequest request = mock(HttpServletRequest.class);
            HttpServletResponse response = mock(HttpServletResponse.class);
            MockFilterChain chain = new MockFilterChain();
            when(request.getRequestURI()).thenReturn("/api/books");
            when(request.getContextPath()).thenReturn("");
            when(request.getParameterMap()).thenReturn(Map.of("q", new String[]{"java"}));
            when(request.getInputStream()).thenReturn(emptyInputStream());

            filter.doFilterInternal(request, response, chain);

            assertNotNull(chain.getRequest(), "安全请求应进入过滤器链");
            verify(response, never()).setStatus(anyInt());
            verifyNoInteractions(securityAuditLogger);
        }

        private ServletInputStream emptyInputStream() {
            ByteArrayInputStream bais = new ByteArrayInputStream(new byte[0]);
            return new ServletInputStream() {
                @Override
                public int read() throws IOException {
                    return bais.read();
                }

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
                    // no-op
                }
            };
        }
    }
}
