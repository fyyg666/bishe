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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.lenient;

/**
 * GlobalExceptionHandler 单元测试
 * <p>
 * 全局异常处理器是所有 Controller 的兜底防线。SEC-P3-01 的关键安全控制是：
 * RuntimeException / IllegalArgumentException / Exception 三类不再把 e.getMessage()
 * 透传给前端，避免泄露内部堆栈/SQL/路径等敏感信息。此前零覆盖——一次重构即可
 * 静默地重新引入信息泄露。本测试固定该安全行为，并校验各业务异常的 HTTP 状态码
 * 与错误码映射。
 */
@DisplayName("GlobalExceptionHandler 单元测试")
class GlobalExceptionHandlerTest extends BaseTest {

    private GlobalExceptionHandler handler;

    @Mock
    private HttpServletRequest request;

    @BeforeEach
    void setUp() {
        handler = new GlobalExceptionHandler();
        lenient().when(request.getRequestURI()).thenReturn("/api/test");
    }

    private ApiResponse<Void> body(ResponseEntity<ApiResponse<Void>> resp) {
        return resp.getBody();
    }

    @Nested
    @DisplayName("SEC-P3-01 信息泄露防护")
    class MessageLeakPreventionTests {

        @Test
        @DisplayName("RuntimeException 的原始消息不应透传给前端")
        void runtimeException_shouldNotLeakMessage() {
            String sensitive = "java.sql.SQLException: SELECT * FROM sys_user WHERE password=...";
            ResponseEntity<ApiResponse<Void>> resp =
                    handler.handleRuntimeException(new RuntimeException(sensitive), request);

            assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, resp.getStatusCode());
            assertEquals("系统内部错误", body(resp).getMessage(),
                    "不应透传 RuntimeException 的原始消息");
            assertNotEquals(sensitive, body(resp).getMessage());
            assertEquals(ErrorCode.INTERNAL_ERROR.getCode(), body(resp).getErrorCode());
        }

        @Test
        @DisplayName("IllegalArgumentException 的原始消息不应透传给前端")
        void illegalArgument_shouldNotLeakMessage() {
            String sensitive = "DROP TABLE sys_user; -- malformed id";
            ResponseEntity<ApiResponse<Void>> resp =
                    handler.handleIllegalArgumentException(new IllegalArgumentException(sensitive), request);

            assertEquals(HttpStatus.BAD_REQUEST, resp.getStatusCode());
            assertEquals("参数错误", body(resp).getMessage(),
                    "不应透传 IllegalArgumentException 的原始消息");
            assertNotEquals(sensitive, body(resp).getMessage());
            assertEquals(ErrorCode.PARAMETER_ERROR.getCode(), body(resp).getErrorCode());
        }

        @Test
        @DisplayName("兜底 Exception 不应泄露任何内部异常信息")
        void genericException_shouldNotLeakMessage() {
            String sensitive = "NPE at com.library.system.service.impl.SecretServiceImpl:42";
            ResponseEntity<ApiResponse<Void>> resp =
                    handler.handleException(new Exception(sensitive), request);

            assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, resp.getStatusCode());
            assertEquals("系统繁忙，请稍后重试", body(resp).getMessage(),
                    "兜底异常应返回通用文案");
            assertNotEquals(sensitive, body(resp).getMessage());
        }

        @Test
        @DisplayName("所有错误响应都应携带 requestId 与 path 便于链路追踪")
        void errorResponses_shouldCarryRequestIdAndPath() {
            ResponseEntity<ApiResponse<Void>> resp =
                    handler.handleRuntimeException(new RuntimeException("x"), request);
            ApiResponse<Void> ap = body(resp);
            assertNotNull(ap.getRequestId(), "requestId 不应为空");
            assertEquals("/api/test", ap.getPath());
            assertNotNull(ap.getTimestamp(), "timestamp 不应为空");
        }
    }

    @Nested
    @DisplayName("业务异常映射")
    class BusinessExceptionMappingTests {

        @Test
        @DisplayName("ResourceNotFoundException 应映射为 404 并保留业务消息")
        void resourceNotFound_shouldMapTo404() {
            ResponseEntity<ApiResponse<Void>> resp = handler.handleResourceNotFoundException(
                    new ResourceNotFoundException(ErrorCode.READER_NOT_FOUND, "读者ID=123不存在"), request);

            assertEquals(HttpStatus.NOT_FOUND, resp.getStatusCode());
            assertEquals("读者ID=123不存在", body(resp).getMessage());
            assertEquals(ErrorCode.READER_NOT_FOUND.getCode(), body(resp).getErrorCode());
        }

        @Test
        @DisplayName("ForbiddenException 应映射为 403 且对外文案统一为“权限不足”")
        void forbidden_shouldMapTo403WithGenericMessage() {
            ResponseEntity<ApiResponse<Void>> resp = handler.handleForbiddenException(
                    new ForbiddenException(ErrorCode.INSUFFICIENT_PERMISSION, "内部: 你不是 ADMIN"), request);

            assertEquals(HttpStatus.FORBIDDEN, resp.getStatusCode());
            assertEquals("权限不足", body(resp).getMessage(),
                    "对外文案应统一为权限不足，不泄露内部判断细节");
        }

        @Test
        @DisplayName("UnauthorizedException 应映射为 401 且对外文案统一为“认证失败”")
        void unauthorized_shouldMapTo401WithGenericMessage() {
            ResponseEntity<ApiResponse<Void>> resp = handler.handleUnauthorizedException(
                    new UnauthorizedException(ErrorCode.AUTH_FAILED, "内部: token jti 已吊销"), request);

            assertEquals(HttpStatus.UNAUTHORIZED, resp.getStatusCode());
            assertEquals("认证失败", body(resp).getMessage());
        }

        @Test
        @DisplayName("BusinessException 应按 ErrorCode.httpStatus 映射并保留自定义消息")
        void business_shouldMapByErrorCode() {
            ResponseEntity<ApiResponse<Void>> resp = handler.handleBusinessException(
                    new BusinessException(ErrorCode.BOOK_NOT_AVAILABLE, "库存为 0"), request);

            assertEquals(HttpStatus.BAD_REQUEST, resp.getStatusCode());
            assertEquals("库存为 0", body(resp).getMessage());
            assertEquals(ErrorCode.BOOK_NOT_AVAILABLE.getCode(), body(resp).getErrorCode());
        }
    }

    @Nested
    @DisplayName("Spring Security 异常映射")
    class SecurityExceptionMappingTests {

        @Test
        @DisplayName("AccessDeniedException 应映射为 403（而非 500）")
        void accessDenied_shouldMapTo403() {
            ResponseEntity<ApiResponse<Void>> resp = handler.handleAccessDeniedException(
                    new AccessDeniedException(" @PreAuthorize 拒绝"), request);

            assertEquals(HttpStatus.FORBIDDEN, resp.getStatusCode());
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION.getCode(), body(resp).getErrorCode());
        }

        @Test
        @DisplayName("AuthenticationException 应映射为 401")
        void authentication_shouldMapTo401() {
            ResponseEntity<ApiResponse<Void>> resp = handler.handleAuthenticationException(
                    new AuthenticationException("JWT 签名不匹配") {}, request);

            assertEquals(HttpStatus.UNAUTHORIZED, resp.getStatusCode());
            assertEquals(ErrorCode.AUTH_FAILED.getCode(), body(resp).getErrorCode());
        }
    }
}
