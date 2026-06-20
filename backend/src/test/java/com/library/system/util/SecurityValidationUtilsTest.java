package com.library.system.util;

import com.library.system.base.BaseTest;
import com.library.system.common.Constants;
import com.library.system.entity.User;
import com.library.system.enums.ErrorCode;
import com.library.system.exception.ForbiddenException;
import com.library.system.exception.ResourceNotFoundException;
import com.library.system.mapper.UserMapper;
import com.library.system.security.SecurityAuditLogger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 安全验证工具类单元测试
 * <p>
 * 该工具被多个 Service 用于统一的权限/归属/角色校验，是下游使用广泛的核心安全组件。
 * 一旦校验逻辑回归（如把"非本人即拒绝"误改为"非管理员即拒绝"），将直接导致越权或误拒。
 * </p>
 */
@DisplayName("SecurityValidationUtils 权限校验测试")
class SecurityValidationUtilsTest extends BaseTest {

    @Mock
    private UserMapper userMapper;

    @Mock
    private SecurityAuditLogger securityAuditLogger;

    @InjectMocks
    private SecurityValidationUtils securityValidationUtils;

    private User activeUser;
    private User disabledUser;

    @BeforeEach
    void setUp() {
        activeUser = new User();
        activeUser.setId(1L);
        activeUser.setUsername("alice");
        activeUser.setRole(Constants.Role.READER);
        activeUser.setStatus(Constants.UserStatus.NORMAL);

        disabledUser = new User();
        disabledUser.setId(2L);
        disabledUser.setUsername("bob");
        disabledUser.setStatus(Constants.UserStatus.DISABLED);
    }

    @Nested
    @DisplayName("validateUser 用户存在性与状态校验")
    class ValidateUserTest {
        @Test
        void shouldReturnUserWhenExistsAndActive() {
            when(userMapper.selectById(1L)).thenReturn(activeUser);
            User result = securityValidationUtils.validateUser(1L);
            assertSame(activeUser, result);
        }

        @Test
        void shouldThrowResourceNotFoundWhenUserMissing() {
            when(userMapper.selectById(99L)).thenReturn(null);
            ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(99L));
            assertEquals(ErrorCode.READER_NOT_FOUND, ex.getErrorCode());
        }

        @Test
        void shouldThrowForbiddenWhenUserDisabled() {
            when(userMapper.selectById(2L)).thenReturn(disabledUser);
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(2L));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
        }
    }

    @Nested
    @DisplayName("validateResourceOwnership 资源归属校验")
    class ValidateResourceOwnershipTest {
        @Test
        void shouldPassWhenOperatorOwnsResource() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateResourceOwnership(1L, 1L, "借阅记录"));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        void shouldThrowAndAuditWhenOperatorDoesNotOwn() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "借阅记录"));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            // 必须记录审计日志，便于事后追溯越权尝试
            verify(securityAuditLogger).logAccessDenied(1L, "借阅记录", "OWNER");
        }
    }

    @Nested
    @DisplayName("validateRole 单角色校验")
    class ValidateRoleTest {
        @Test
        void shouldPassWhenRoleMatches() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateRole(activeUser, Constants.Role.READER));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        void shouldThrowAndAuditWhenRoleMismatch() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(activeUser, Constants.Role.ADMIN));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(1L, "role_check", Constants.Role.ADMIN);
        }
    }

    @Nested
    @DisplayName("validateAnyRole 多角色校验")
    class ValidateAnyRoleTest {
        @Test
        void shouldPassWhenUserHasAnyOfRequiredRoles() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(activeUser,
                            Constants.Role.ADMIN, Constants.Role.READER));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        void shouldThrowWhenUserHasNoneOfRequiredRoles() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(activeUser,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("role_check"),
                    contains("ADMIN"));
        }
    }

    @Nested
    @DisplayName("validateOwnershipOrAdmin 归属或管理员校验")
    class ValidateOwnershipOrAdminTest {
        @Test
        void shouldPassWhenOperatorOwnsResourceWithoutDbLookup() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "预约"));
            // 归属一致时不应查询数据库
            verify(userMapper, never()).selectById(anyLong());
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        void shouldPassWhenOperatorIsAdmin() {
            User admin = new User();
            admin.setId(3L);
            admin.setRole(Constants.Role.ADMIN);
            when(userMapper.selectById(3L)).thenReturn(admin);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(3L, 1L, "预约"));
            verify(securityAuditLogger, never()).logAccessDenied(anyLong(), anyString(), anyString());
        }

        @Test
        void shouldPassWhenOperatorIsLibrarian() {
            User librarian = new User();
            librarian.setId(4L);
            librarian.setRole(Constants.Role.LIBRARIAN);
            when(userMapper.selectById(4L)).thenReturn(librarian);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(4L, 1L, "预约"));
        }

        @Test
        void shouldThrowWhenOperatorIsReaderAndNotOwner() {
            User reader = new User();
            reader.setId(5L);
            reader.setRole(Constants.Role.READER);
            when(userMapper.selectById(5L)).thenReturn(reader);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(5L, 1L, "预约"));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(5L), eq("预约"),
                    contains(Constants.Role.ADMIN));
        }

        @Test
        void shouldThrowWhenOperatorNotFound() {
            when(userMapper.selectById(99L)).thenReturn(null);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(99L, 1L, "预约"));
            verify(securityAuditLogger).logAccessDenied(eq(99L), anyString(), anyString());
        }
    }
}
