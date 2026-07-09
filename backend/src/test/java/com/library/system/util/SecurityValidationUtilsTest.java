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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * SecurityValidationUtils 单元测试
 * <p>
 * 该工具类封装用户存在性、资源归属与角色权限校验，被 Service 层多处复用以消除重复权限检查。
 * 回归风险：校验逻辑误判会直接导致越权访问或合法操作被拒，属业务关键安全路径。
 * 本测试覆盖：用户不存在/禁用、归属校验、单一/任意角色校验、归属或管理员放行等关键分支。
 * </p>
 */
@DisplayName("SecurityValidationUtils 权限校验工具测试")
class SecurityValidationUtilsTest extends BaseTest {

    @Mock
    private UserMapper userMapper;

    @Mock
    private SecurityAuditLogger securityAuditLogger;

    @InjectMocks
    private SecurityValidationUtils securityValidationUtils;

    private User newUser(Long id, String role, String status) {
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
        void validateUser_existsAndNormal_shouldReturnUser() {
            User u = newUser(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);
            when(userMapper.selectById(1L)).thenReturn(u);
            assertSame(u, securityValidationUtils.validateUser(1L));
        }

        @Test
        void validateUser_notExists_shouldThrowResourceNotFound() {
            when(userMapper.selectById(2L)).thenReturn(null);
            ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(2L));
            assertEquals(ErrorCode.READER_NOT_FOUND, ex.getErrorCode());
        }

        @Test
        void validateUser_disabled_shouldThrowForbidden() {
            User u = newUser(3L, Constants.Role.READER, Constants.UserStatus.DISABLED);
            when(userMapper.selectById(3L)).thenReturn(u);
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(3L));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
        }
    }

    @Nested
    @DisplayName("validateResourceOwnership 资源归属校验")
    class ValidateOwnershipTests {
        @Test
        void validateResourceOwnership_ownerMatches_shouldNotThrowOrAudit() {
            securityValidationUtils.validateResourceOwnership(1L, 1L, "公告");
            verify(securityAuditLogger, never()).logAccessDenied(
                    org.mockito.ArgumentMatchers.anyLong(),
                    org.mockito.ArgumentMatchers.anyString(),
                    org.mockito.ArgumentMatchers.anyString());
        }

        @Test
        void validateResourceOwnership_ownerMismatch_shouldThrowAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "公告"));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("公告"), eq("OWNER"));
        }
    }

    @Nested
    @DisplayName("validateRole 单一角色校验")
    class ValidateRoleTests {
        @Test
        void validateRole_matches_shouldNotThrow() {
            User u = newUser(1L, Constants.Role.ADMIN, Constants.UserStatus.NORMAL);
            securityValidationUtils.validateRole(u, Constants.Role.ADMIN);
        }

        @Test
        void validateRole_mismatch_shouldThrowAndAudit() {
            User u = newUser(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(u, Constants.Role.ADMIN));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("role_check"), eq(Constants.Role.ADMIN));
        }
    }

    @Nested
    @DisplayName("validateAnyRole 任意角色校验")
    class ValidateAnyRoleTests {
        @Test
        void validateAnyRole_userRoleInList_shouldNotThrow() {
            User u = newUser(1L, Constants.Role.LIBRARIAN, Constants.UserStatus.NORMAL);
            securityValidationUtils.validateAnyRole(u, Constants.Role.ADMIN, Constants.Role.LIBRARIAN);
        }

        @Test
        void validateAnyRole_userRoleNotInList_shouldThrow() {
            User u = newUser(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(u, Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
        }
    }

    @Nested
    @DisplayName("validateOwnershipOrAdmin 归属或管理员放行")
    class ValidateOwnershipOrAdminTests {
        @Test
        void ownershipOrAdmin_ownerMatches_shouldShortCircuitWithoutDbLookup() {
            securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "借阅记录");
            verify(userMapper, never()).selectById(org.mockito.ArgumentMatchers.anyLong());
        }

        @Test
        void ownershipOrAdmin_operatorIsAdmin_shouldAllow() {
            User admin = newUser(2L, Constants.Role.ADMIN, Constants.UserStatus.NORMAL);
            when(userMapper.selectById(2L)).thenReturn(admin);
            securityValidationUtils.validateOwnershipOrAdmin(2L, 99L, "借阅记录");
        }

        @Test
        void ownershipOrAdmin_operatorIsLibrarian_shouldAllow() {
            User librarian = newUser(3L, Constants.Role.LIBRARIAN, Constants.UserStatus.NORMAL);
            when(userMapper.selectById(3L)).thenReturn(librarian);
            securityValidationUtils.validateOwnershipOrAdmin(3L, 99L, "借阅记录");
        }

        @Test
        void ownershipOrAdmin_operatorIsReader_shouldThrowAndAudit() {
            User reader = newUser(4L, Constants.Role.READER, Constants.UserStatus.NORMAL);
            when(userMapper.selectById(4L)).thenReturn(reader);
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(4L, 99L, "借阅记录"));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(4L), eq("借阅记录"),
                    eq(Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN));
        }

        @Test
        void ownershipOrAdmin_operatorNotFound_shouldThrow() {
            when(userMapper.selectById(5L)).thenReturn(null);
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(5L, 99L, "借阅记录"));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
        }
    }
}
