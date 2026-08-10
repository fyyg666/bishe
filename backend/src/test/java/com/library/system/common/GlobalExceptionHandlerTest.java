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
import org.mockito.Mock;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * {@link GlobalExceptionHandler} 单元测试。
 * <p>
 * 该处理器是所有 Controller 异常的统一出口，决定对外 HTTP 状态码与错误消息。
 * FIXED: SEC-P3-01 要求 RuntimeException/IllegalArgumentException/Exception 兜底分支
 * 不得向客户端泄露内部异常细节。此处回归将直接导致信息泄露漏洞。
 * 本测试锁定各分支的状态码、错误码、path 透传以及"不泄露内部消息"安全不变量。
 * </p>
 */
@DisplayName("GlobalExceptionHandler 全局异常处理测试")
class GlobalExceptionHandlerTest extends BaseTest {

    @Mock
    private HttpServletRequest request;

    private GlobalExceptionHandler handler;

    @BeforeEach
    void setUp() {
        handler = new GlobalExceptionHandler();
        when(request.getRequestURI()).thenReturn("/api/test");
    }

    // ==================== 业务异常分支（透传业务消息） ====================

    @Nested
    @DisplayName("业务异常分支 - 透传 ErrorCode 与业务消息")
    class BusinessExceptionBranchTests {

        @Test
        @DisplayName("ResourceNotFoundException - 404 + 资源不存在错误码 + 业务消息透传")
        void resourceNotFoundException_returns404() {
            ResourceNotFoundException ex = new ResourceNotFoundException(ErrorCode.BOOK_NOT_FOUND, "图书ID=123不存在");

            ResponseEntity<ApiResponse<Void>> resp = handler.handleResourceNotFoundException(ex, request);

            assertEquals(HttpStatus.NOT_FOUND, resp.getStatusCode());
            ApiResponse<Void> body = resp.getBody();
            assertNotNull(body);
            assertEquals(ErrorCode.BOOK_NOT_FOUND.getCode(), body.getErrorCode());
            assertEquals("图书ID=123不存在", body.getMessage());
            assertEquals("/api/test", body.getPath());
        }

        @Test
        @DisplayName("BusinessException - 按 ErrorCode.httpStatus 映射状态码")
        void businessException_mapsHttpStatusFromErrorCode() {
            BusinessException ex = new BusinessException(ErrorCode.BORROW_LIMIT_EXCEEDED, "已达上限");

            ResponseEntity<ApiResponse<Void>> resp = handler.handleBusinessException(ex, request);

            assertEquals(HttpStatus.BAD_REQUEST, resp.getStatusCode());
            assertEquals(ErrorCode.BORROW_LIMIT_EXCEEDED.getCode(), resp.getBody().getErrorCode());
            assertEquals("已达上限", resp.getBody().getMessage());
        }
    }

    // ==================== 认证/权限分支（固定对外消息） ====================

    @Nested
    @DisplayName("认证与权限分支 - 固定对外消息，不泄露细节")
    class AuthBranchTests {

        @Test
        @DisplayName("UnauthorizedException - 401 + 固定消息'认证失败'，不泄露原始消息")
        void unauthorizedException_returns401WithFixedMessage() {
            UnauthorizedException ex = new UnauthorizedException(ErrorCode.TOKEN_INVALID, "内部签名校验失败细节XYZ");

            ResponseEntity<ApiResponse<Void>> resp = handler.handleUnauthorizedException(ex, request);

            assertEquals(HttpStatus.UNAUTHORIZED, resp.getStatusCode());
            ApiResponse<Void> body = resp.getBody();
            assertNotNull(body);
            assertEquals(ErrorCode.AUTH_FAILED.getCode(), body.getErrorCode());
            assertEquals("认证失败", body.getMessage());
            assertNotEquals("内部签名校验失败细节XYZ", body.getMessage(), "不应泄露内部异常消息");
        }

        @Test
        @DisplayName("ForbiddenException - 403 + 固定消息'权限不足'")
        void forbiddenException_returns403WithFixedMessage() {
            ForbiddenException ex = new ForbiddenException(ErrorCode.INSUFFICIENT_PERMISSION, "用户角色不足细节");

            ResponseEntity<ApiResponse<Void>> resp = handler.handleForbiddenException(ex, request);

            assertEquals(HttpStatus.FORBIDDEN, resp.getStatusCode());
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION.getCode(), resp.getBody().getErrorCode());
            assertEquals("权限不足", resp.getBody().getMessage());
        }

        @Test
        @DisplayName("Spring Security AccessDeniedException - 403 + 权限不足")
        void accessDeniedException_returns403() {
            AccessDeniedException ex = new AccessDeniedException("访问被拒绝的内部原因");

            ResponseEntity<ApiResponse<Void>> resp = handler.handleAccessDeniedException(ex, request);

            assertEquals(HttpStatus.FORBIDDEN, resp.getStatusCode());
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION.getCode(), resp.getBody().getErrorCode());
            assertEquals("权限不足", resp.getBody().getMessage());
            assertNotEquals("访问被拒绝的内部原因", resp.getBody().getMessage());
        }

        @Test
        @DisplayName("Spring Security AuthenticationException - 401 + 认证失败")
        void authenticationException_returns401() {
            AuthenticationException ex = new AuthenticationException("Bad credentials") {};

            ResponseEntity<ApiResponse<Void>> resp = handler.handleAuthenticationException(ex, request);

            assertEquals(HttpStatus.UNAUTHORIZED, resp.getStatusCode());
            assertEquals(ErrorCode.AUTH_FAILED.getCode(), resp.getBody().getErrorCode());
            assertEquals("认证失败", resp.getBody().getMessage());
        }
    }

    // ==================== SEC-P3-01: 兜底分支不得泄露内部消息 ====================

    @Nested
    @DisplayName("兜底分支 - SEC-P3-01 不泄露内部异常消息")
    class FallbackNoLeakTests {

        @Test
        @DisplayName("RuntimeException - 500 + 固定'系统内部错误'，不泄露原始消息")
        void runtimeException_returns500WithGenericMessage() {
            RuntimeException ex = new RuntimeException("NPE at com.library.internal.DBPool@row=42");

            ResponseEntity<ApiResponse<Void>> resp = handler.handleRuntimeException(ex, request);

            assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, resp.getStatusCode());
            ApiResponse<Void> body = resp.getBody();
            assertNotNull(body);
            assertEquals(ErrorCode.INTERNAL_ERROR.getCode(), body.getErrorCode());
            assertEquals("系统内部错误", body.getMessage());
            assertFalse(body.getMessage().contains("NPE"), "不得泄露内部堆栈/类名信息");
        }

        @Test
        @DisplayName("IllegalArgumentException - 400 + 固定'参数错误'，不泄露原始消息")
        void illegalArgumentException_returns400WithGenericMessage() {
            IllegalArgumentException ex = new IllegalArgumentException("id must be positive at layer X");

            ResponseEntity<ApiResponse<Void>> resp = handler.handleIllegalArgumentException(ex, request);

            assertEquals(HttpStatus.BAD_REQUEST, resp.getStatusCode());
            assertEquals(ErrorCode.PARAMETER_ERROR.getCode(), resp.getBody().getErrorCode());
            assertEquals("参数错误", resp.getBody().getMessage());
            assertFalse(resp.getBody().getMessage().contains("layer X"), "不得泄露内部参数细节");
        }

        @Test
        @DisplayName("通用 Exception - 500 + 固定'系统繁忙，请稍后重试'，不泄露任何细节")
        void genericException_returns500WithGenericMessage() {
            Exception ex = new Exception("数据库连接失败 jdbc:mysql://internal-host:3306/db");

            ResponseEntity<ApiResponse<Void>> resp = handler.handleException(ex, request);

            assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, resp.getStatusCode());
            assertEquals(ErrorCode.INTERNAL_ERROR.getCode(), resp.getBody().getErrorCode());
            assertEquals("系统繁忙，请稍后重试", resp.getBody().getMessage());
            assertFalse(resp.getBody().getMessage().contains("internal-host"), "不得泄露内部基础设施信息");
            assertFalse(resp.getBody().getMessage().contains("jdbc"), "不得泄露连接串信息");
        }
    }

    // ==================== 参数校验分支 ====================

    @Nested
    @DisplayName("参数校验分支 - 聚合字段错误消息")
    class ValidationBranchTests {

        @Test
        @DisplayName("MethodArgumentNotValidException - 400 + 聚合字段错误消息")
        void methodArgumentNotValidException_returns400WithAggregatedMessage() {
            MethodArgumentNotValidException ex = mock(MethodArgumentNotValidException.class);
            org.springframework.validation.BindingResult bindingResult =
                    mock(org.springframework.validation.BindingResult.class);
            when(ex.getBindingResult()).thenReturn(bindingResult);
            when(bindingResult.getFieldErrors()).thenReturn(java.util.Arrays.asList(
                    new FieldError("obj", "username", "用户名不能为空"),
                    new FieldError("obj", "password", "密码长度不足")));

            ResponseEntity<ApiResponse<Void>> resp = handler.handleValidationException(ex, request);

            assertEquals(HttpStatus.BAD_REQUEST, resp.getStatusCode());
            assertEquals(ErrorCode.PARAMETER_ERROR.getCode(), resp.getBody().getErrorCode());
            String message = resp.getBody().getMessage();
            assertTrue(message.contains("用户名不能为空"));
            assertTrue(message.contains("密码长度不足"));
        }

        @Test
        @DisplayName("BindException - 400 + 聚合字段错误消息")
        void bindException_returns400WithAggregatedMessage() {
            BindException ex = new BindException(new Object(), "obj");
            ex.addError(new FieldError("obj", "page", "页码必须大于0"));

            ResponseEntity<ApiResponse<Void>> resp = handler.handleBindException(ex, request);

            assertEquals(HttpStatus.BAD_REQUEST, resp.getStatusCode());
            assertEquals(ErrorCode.PARAMETER_ERROR.getCode(), resp.getBody().getErrorCode());
            assertTrue(resp.getBody().getMessage().contains("页码必须大于0"));
        }
    }

    // ==================== 通用契约 ====================

    @Nested
    @DisplayName("通用响应契约")
    class ContractTests {

        @Test
        @DisplayName("所有错误响应均携带 requestId、timestamp 与 path")
        void allErrorResponses_carryRequestIdTimestampPath() {
            BusinessException ex = new BusinessException(ErrorCode.INTERNAL_ERROR, "err");

            ApiResponse<Void> body = handler.handleBusinessException(ex, request).getBody();

            assertNotNull(body);
            assertNotNull(body.getRequestId(), "requestId 不应为空");
            assertNotNull(body.getTimestamp(), "timestamp 不应为空");
            assertEquals("/api/test", body.getPath());
        }

        @Test
        @DisplayName("不同 ErrorCode 映射到不同 HTTP 状态码（CONFLICT 路径）")
        void businessException_conflictStatusMapping() {
            BusinessException ex = new BusinessException(ErrorCode.DUPLICATE_RESOURCE);

            ResponseEntity<ApiResponse<Void>> resp = handler.handleBusinessException(ex, request);

            assertEquals(HttpStatus.CONFLICT, resp.getStatusCode());
            assertEquals(ErrorCode.DUPLICATE_RESOURCE.getCode(), resp.getBody().getErrorCode());
        }
    }
}
