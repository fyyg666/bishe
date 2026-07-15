package com.library.system.util;

import com.library.system.base.BaseTest;
import com.library.system.common.Constants;
import com.library.system.entity.User;
import com.library.system.enums.ErrorCode;
import com.library.system.exception.ForbiddenException;
import com.library.system.exception.ResourceNotFoundException;
import com.library.system.mapper.UserMapper;
import com.library.system.security.SecurityAuditLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * 安全验证工具类单元测试
 * <p>
 * 该工具被多个Service调用以执行权限校验，是越权防护的核心。任何分支回归
 * 都可能导致水平/垂直越权。本测试覆盖用户存在性、禁用状态、资源归属、
 * 角色匹配、归属或管理员放行等全部权限判定路径。
 */
@DisplayName("SecurityValidationUtils 权限校验测试")
class SecurityValidationUtilsTest extends BaseTest {

    @Mock
    private UserMapper userMapper;

    @Mock
    private SecurityAuditLogger securityAuditLogger;

    @InjectMocks
    private SecurityValidationUtils securityValidationUtils;

    private User user(long id, String role, String status) {
        User u = new User();
        u.setId(id);
        u.setUsername("user" + id);
        u.setRole(role);
        u.setStatus(status);
        return u;
    }

    @Nested
    @DisplayName("validateUser 用户存在性与状态校验")
    class ValidateUserTests {

        @Test
        @DisplayName("用户不存在应抛ResourceNotFoundException")
        void validateUser_notFound_shouldThrow() {
            when(userMapper.selectById(1L)).thenReturn(null);

            ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(1L));
            assertEquals(ErrorCode.READER_NOT_FOUND, ex.getErrorCode());

            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("用户已禁用应抛ForbiddenException")
        void validateUser_disabled_shouldThrow() {
            when(userMapper.selectById(1L)).thenReturn(user(1L, Constants.Role.READER, Constants.UserStatus.DISABLED));

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(1L));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
        }

        @Test
        @DisplayName("正常用户应返回User实体")
        void validateUser_normal_shouldReturnUser() {
            User normal = user(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);
            when(userMapper.selectById(1L)).thenReturn(normal);

            User result = securityValidationUtils.validateUser(1L);

            assertSame(normal, result);
        }
    }

    @Nested
    @DisplayName("validateResourceOwnership 资源归属校验")
    class ValidateOwnershipTests {

        @Test
        @DisplayName("操作者即资源所有者应放行且不记录审计")
        void validateOwnership_sameOwner_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateResourceOwnership(1L, 1L, "公告"));

            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("非资源所有者应抛ForbiddenException并记录审计")
        void validateOwnership_differentOwner_shouldThrowAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "公告"));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("公告"), eq("OWNER"));
        }
    }

    @Nested
    @DisplayName("validateRole / validateAnyRole 角色校验")
    class ValidateRoleTests {

        @Test
        @DisplayName("角色匹配应放行")
        void validateRole_match_shouldPass() {
            User admin = user(1L, Constants.Role.ADMIN, Constants.UserStatus.NORMAL);

            assertDoesNotThrow(() -> securityValidationUtils.validateRole(admin, Constants.Role.ADMIN));

            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("角色不匹配应抛ForbiddenException并记录审计")
        void validateRole_mismatch_shouldThrowAndAudit() {
            User reader = user(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(reader, Constants.Role.ADMIN));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("role_check"), eq(Constants.Role.ADMIN));
        }

        @Test
        @DisplayName("validateAnyRole 任一角色匹配应放行")
        void validateAnyRole_oneMatch_shouldPass() {
            User librarian = user(1L, Constants.Role.LIBRARIAN, Constants.UserStatus.NORMAL);

            assertDoesNotThrow(() -> securityValidationUtils.validateAnyRole(
                    librarian, Constants.Role.ADMIN, Constants.Role.LIBRARIAN));

            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("validateAnyRole 无匹配应抛ForbiddenException")
        void validateAnyRole_noneMatch_shouldThrow() {
            User reader = user(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(reader, Constants.Role.ADMIN, Constants.Role.LIBRARIAN));

            // 注：validateAnyRole 仅通过 SLF4J 记录日志，不调用安全审计logger（与 validateRole 不同）
            verifyNoInteractions(securityAuditLogger);
        }
    }

    @Nested
    @DisplayName("validateOwnershipOrAdmin 归属或管理员放行")
    class ValidateOwnershipOrAdminTests {

        @Test
        @DisplayName("操作者即所有者应直接放行且不查询用户")
        void validateOwnershipOrAdmin_sameOwner_shouldPassWithoutQuery() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "通知"));

            verify(userMapper, never()).selectById(anyLong());
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("操作者为ADMIN应放行")
        void validateOwnershipOrAdmin_admin_shouldPass() {
            when(userMapper.selectById(2L)).thenReturn(user(2L, Constants.Role.ADMIN, Constants.UserStatus.NORMAL));

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(2L, 1L, "通知"));

            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("操作者为LIBRARIAN应放行")
        void validateOwnershipOrAdmin_librarian_shouldPass() {
            when(userMapper.selectById(2L)).thenReturn(user(2L, Constants.Role.LIBRARIAN, Constants.UserStatus.NORMAL));

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(2L, 1L, "通知"));

            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("操作者不存在应抛ForbiddenException")
        void validateOwnershipOrAdmin_operatorNotFound_shouldThrow() {
            when(userMapper.selectById(2L)).thenReturn(null);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(2L, 1L, "通知"));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(2L), eq("通知"), anyString());
        }

        @Test
        @DisplayName("操作者为READER且非所有者应抛ForbiddenException")
        void validateOwnershipOrAdmin_readerNotOwner_shouldThrow() {
            when(userMapper.selectById(2L)).thenReturn(user(2L, Constants.Role.READER, Constants.UserStatus.NORMAL));

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(2L, 1L, "通知"));

            verify(securityAuditLogger).logAccessDenied(eq(2L), eq("通知"), anyString());
        }
    }
}
