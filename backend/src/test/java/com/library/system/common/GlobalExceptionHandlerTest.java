package com.library.system.common;

import com.library.system.base.BaseTest;
import com.library.system.dto.ApiResponse;
import com.library.system.enums.ErrorCode;
import com.library.system.exception.BusinessException;
import com.library.system.exception.ForbiddenException;
import com.library.system.exception.ResourceNotFoundException;
import com.library.system.exception.UnauthorizedException;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * GlobalExceptionHandler 单元测试
 * <p>
 * 该处理器是所有 Controller 的统一异常出口，决定了前端最终看到的错误码、
 * HTTP 状态码和消息内容。SEC-P3-01 修复点明确要求：禁止向客户端泄露
 * RuntimeException / IllegalArgumentException / 兜底 Exception 的原始消息，
 * 防止通过错误消息探测系统内部实现。本测试覆盖每条异常处理路径的 HTTP
 * 状态码、错误码与消息泄露策略，是系统安全网的关键组成。
 * </p>
 */
@DisplayName("GlobalExceptionHandler 全局异常处理测试")
class GlobalExceptionHandlerTest extends BaseTest {

    private GlobalExceptionHandler handler;
    private HttpServletRequest request;

    private static final String REQUEST_URI = "/api/test";

    @BeforeEach
    void setUp() {
        handler = new GlobalExceptionHandler();
        request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn(REQUEST_URI);
    }

    @Nested
    @DisplayName("业务异常映射")
    class BusinessExceptions {
        @Test
        @DisplayName("ResourceNotFoundException应映射为404 + READER_NOT_FOUND + 原始消息")
        void resourceNotFound_shouldMapTo404WithOriginalMessage() {
            ResourceNotFoundException ex =
                    new ResourceNotFoundException(ErrorCode.READER_NOT_FOUND, "读者ID=999不存在");

            ResponseEntity<ApiResponse<Void>> resp = handler.handleResourceNotFoundException(ex, request);

            assertEquals(HttpStatus.NOT_FOUND, resp.getStatusCode());
            ApiResponse<Void> body = resp.getBody();
            assertNotNull(body);
            assertEquals(ErrorCode.READER_NOT_FOUND.getCode(), body.getErrorCode());
            assertEquals("读者ID=999不存在", body.getMessage());
            assertEquals(REQUEST_URI, body.getPath());
        }

        @Test
        @DisplayName("UnauthorizedException应映射为401 + 通用'认证失败'消息（不泄露原始消息）")
        void unauthorized_shouldMapTo401WithGenericMessage() {
            UnauthorizedException ex =
                    new UnauthorizedException(ErrorCode.TOKEN_EXPIRED, "JWT signature does not match");

            ResponseEntity<ApiResponse<Void>> resp = handler.handleUnauthorizedException(ex, request);

            assertEquals(HttpStatus.UNAUTHORIZED, resp.getStatusCode());
            ApiResponse<Void> body = resp.getBody();
            assertNotNull(body);
            assertEquals(ErrorCode.TOKEN_EXPIRED.getCode(), body.getErrorCode());
            assertEquals("认证失败", body.getMessage());
            assertNotEquals("JWT signature does not match", body.getMessage(),
                    "原始内部异常消息不得泄露给客户端");
        }

        @Test
        @DisplayName("ForbiddenException应映射为403 + 通用'权限不足'消息")
        void forbidden_shouldMapTo403WithGenericMessage() {
            ForbiddenException ex =
                    new ForbiddenException(ErrorCode.INSUFFICIENT_PERMISSION, "用户ID=1无权操作读者ID=2");

            ResponseEntity<ApiResponse<Void>> resp = handler.handleForbiddenException(ex, request);

            assertEquals(HttpStatus.FORBIDDEN, resp.getStatusCode());
            ApiResponse<Void> body = resp.getBody();
            assertNotNull(body);
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION.getCode(), body.getErrorCode());
            assertEquals("权限不足", body.getMessage());
        }

        @Test
        @DisplayName("BusinessException应根据ErrorCode.httpStatus映射状态码")
        void business_shouldMapToHttpStatusFromErrorCode() {
            BusinessException ex =
                    new BusinessException(ErrorCode.BOOK_NOT_AVAILABLE, "图书已下架");

            ResponseEntity<ApiResponse<Void>> resp = handler.handleBusinessException(ex, request);

            // BOOK_NOT_AVAILABLE -> HttpStatus.BAD_REQUEST
            assertEquals(HttpStatus.BAD_REQUEST, resp.getStatusCode());
            ApiResponse<Void> body = resp.getBody();
            assertNotNull(body);
            assertEquals(ErrorCode.BOOK_NOT_AVAILABLE.getCode(), body.getErrorCode());
            assertEquals("图书已下架", body.getMessage());
        }
    }

    @Nested
    @DisplayName("Spring Security 异常映射")
    class SecurityExceptions {
        @Test
        @DisplayName("AccessDeniedException应映射为403 + INSUFFICIENT_PERMISSION")
        void accessDenied_shouldMapTo403() {
            AccessDeniedException ex = new AccessDeniedException("Access is denied");

            ResponseEntity<ApiResponse<Void>> resp = handler.handleAccessDeniedException(ex, request);

            assertEquals(HttpStatus.FORBIDDEN, resp.getStatusCode());
            ApiResponse<Void> body = resp.getBody();
            assertNotNull(body);
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION.getCode(), body.getErrorCode());
            assertEquals("权限不足", body.getMessage());
        }

        @Test
        @DisplayName("AuthenticationException应映射为401 + AUTH_FAILED")
        void authentication_shouldMapTo401() {
            AuthenticationException ex = new org.springframework.security.authentication.BadCredentialsException("Bad credentials");

            ResponseEntity<ApiResponse<Void>> resp = handler.handleAuthenticationException(ex, request);

            assertEquals(HttpStatus.UNAUTHORIZED, resp.getStatusCode());
            ApiResponse<Void> body = resp.getBody();
            assertNotNull(body);
            assertEquals(ErrorCode.AUTH_FAILED.getCode(), body.getErrorCode());
            assertEquals("认证失败", body.getMessage());
        }
    }

    @Nested
    @DisplayName("消息泄露防护（SEC-P3-01 回归保护）")
    class MessageLeakProtection {
        @Test
        @DisplayName("RuntimeException应映射为500 + 通用'系统内部错误'，不泄露原始消息")
        void runtimeException_shouldNotLeakOriginalMessage() {
            RuntimeException ex = new RuntimeException("NullPointerException at com.library.system.dao.MySqlConnector");

            ResponseEntity<ApiResponse<Void>> resp = handler.handleRuntimeException(ex, request);

            assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, resp.getStatusCode());
            ApiResponse<Void> body = resp.getBody();
            assertNotNull(body);
            assertEquals(ErrorCode.INTERNAL_ERROR.getCode(), body.getErrorCode());
            assertEquals("系统内部错误", body.getMessage());
            assertFalse(body.getMessage().contains("NullPointerException"),
                    "运行时异常堆栈/原始消息不得泄露");
        }

        @Test
        @DisplayName("IllegalArgumentException应映射为400 + 通用'参数错误'，不泄露原始消息")
        void illegalArgument_shouldNotLeakOriginalMessage() {
            IllegalArgumentException ex = new IllegalArgumentException("userId must be positive at UserServiceImpl.create()");

            ResponseEntity<ApiResponse<Void>> resp = handler.handleIllegalArgumentException(ex, request);

            assertEquals(HttpStatus.BAD_REQUEST, resp.getStatusCode());
            ApiResponse<Void> body = resp.getBody();
            assertNotNull(body);
            assertEquals(ErrorCode.PARAMETER_ERROR.getCode(), body.getErrorCode());
            assertEquals("参数错误", body.getMessage());
            assertFalse(body.getMessage().contains("UserServiceImpl"),
                    "非法参数异常的内部实现细节不得泄露");
        }

        @Test
        @DisplayName("兜底Exception应映射为500 + 通用'系统繁忙，请稍后重试'，不泄露任何细节")
        void catchAllException_shouldReturnGenericMessage() {
            Exception ex = new Exception("some internal SQL error: SELECT * FROM sys_user");

            ResponseEntity<ApiResponse<Void>> resp = handler.handleException(ex, request);

            assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, resp.getStatusCode());
            ApiResponse<Void> body = resp.getBody();
            assertNotNull(body);
            assertEquals(ErrorCode.INTERNAL_ERROR.getCode(), body.getErrorCode());
            assertEquals("系统繁忙，请稍后重试", body.getMessage());
            assertFalse(body.getMessage().contains("SQL"),
                    "兜底异常的任何细节不得泄露");
        }
    }
}
