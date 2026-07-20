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
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * SecurityValidationUtils 单元测试
 *
 * 覆盖目标：
 * - 验证权限校验工具：用户存在性、禁用状态、资源归属、角色检查
 * - 验证审计日志在拒绝路径被正确触发
 * - 防止权限校验回归（一旦失效即导致水平/垂直越权）
 *
 * 风险背景：SecurityValidationUtils 被 Borrow/Reader/Seat/Compensation 等 Service 调用，
 * 任何回归都会直接导致水平越权（用户A操作用户B的资源）或垂直越权（普通读者执行管理员操作）。
 */
@DisplayName("SecurityValidationUtils 单元测试")
class SecurityValidationUtilsTest extends BaseTest {

    @Mock
    private UserMapper userMapper;

    @Mock
    private SecurityAuditLogger securityAuditLogger;

    @InjectMocks
    private SecurityValidationUtils securityValidationUtils;

    private User buildUser(Long id, String role, String status) {
        User user = new User();
        user.setId(id);
        user.setUsername("user-" + id);
        user.setRole(role);
        user.setStatus(status);
        return user;
    }

    // ==================== validateUser ====================
    @Nested
    @DisplayName("validateUser - 用户存在性与状态校验")
    class ValidateUserTests {

        @Test
        @DisplayName("用户存在且正常 - 返回 User 实体")
        void userExists_normal_shouldReturnUser() {
            User user = buildUser(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);
            when(userMapper.selectById(1L)).thenReturn(user);

            User result = securityValidationUtils.validateUser(1L);

            assertNotNull(result);
            assertEquals(1L, result.getId());
        }

        @Test
        @DisplayName("用户不存在 - 抛 ResourceNotFoundException")
        void userNotExists_shouldThrowResourceNotFound() {
            when(userMapper.selectById(999L)).thenReturn(null);

            ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(999L));
            assertEquals(ErrorCode.READER_NOT_FOUND, ex.getErrorCode());
        }

        @Test
        @DisplayName("用户已被禁用 - 抛 ForbiddenException")
        void userDisabled_shouldThrowForbidden() {
            User user = buildUser(1L, Constants.Role.READER, Constants.UserStatus.DISABLED);
            when(userMapper.selectById(1L)).thenReturn(user);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(1L));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
        }

        @Test
        @DisplayName("用户状态为 LOCKED（非 DISABLED）- 应通过校验")
        void userLocked_shouldNotThrow() {
            // LOCKED 不在禁用检查范围内，应通过
            User user = buildUser(1L, Constants.Role.READER, Constants.UserStatus.LOCKED);
            when(userMapper.selectById(1L)).thenReturn(user);

            assertDoesNotThrow(() -> securityValidationUtils.validateUser(1L));
        }
    }

    // ==================== validateResourceOwnership ====================
    @Nested
    @DisplayName("validateResourceOwnership - 资源归属校验")
    class ValidateResourceOwnershipTests {

        @Test
        @DisplayName("操作者=资源所有者 - 通过")
        void operatorIsOwner_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateResourceOwnership(1L, 1L, "borrow"));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("操作者≠资源所有者 - 抛 ForbiddenException 并记录审计日志")
        void operatorNotOwner_shouldThrowAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "borrow"));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            // 必须记录审计日志，否则安全事件无法追溯
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("borrow"), eq("OWNER"));
        }

        @Test
        @DisplayName("operatorId 为 null - 抛 NullPointerException（明确防御性预期）")
        void operatorIdNull_shouldThrow() {
            // operatorId.equals(resourceUserId) 当 operatorId=null 时抛 NPE
            // 这是预期的：调用方必须保证 operatorId 非空
            assertThrows(NullPointerException.class,
                    () -> securityValidationUtils.validateResourceOwnership(null, 1L, "borrow"));
        }
    }

    // ==================== validateRole ====================
    @Nested
    @DisplayName("validateRole - 单一角色校验")
    class ValidateRoleTests {

        @Test
        @DisplayName("角色匹配 - 通过")
        void roleMatches_shouldPass() {
            User user = buildUser(1L, Constants.Role.ADMIN, Constants.UserStatus.NORMAL);
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateRole(user, Constants.Role.ADMIN));
        }

        @Test
        @DisplayName("角色不匹配 - 抛 ForbiddenException 并审计")
        void roleMismatch_shouldThrowAndAudit() {
            User user = buildUser(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(user, Constants.Role.ADMIN));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("role_check"), eq(Constants.Role.ADMIN));
        }
    }

    // ==================== validateAnyRole ====================
    @Nested
    @DisplayName("validateAnyRole - 多角色之一校验")
    class ValidateAnyRoleTests {

        @Test
        @DisplayName("用户角色在允许列表中 - 通过")
        void userRoleInAllowedList_shouldPass() {
            User user = buildUser(1L, Constants.Role.LIBRARIAN, Constants.UserStatus.NORMAL);
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(user,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
        }

        @Test
        @DisplayName("用户角色不在允许列表中 - 抛 ForbiddenException")
        void userRoleNotInAllowedList_shouldThrow() {
            User user = buildUser(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(user,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("role_check"),
                    contains(Constants.Role.ADMIN));
        }

        @Test
        @DisplayName("空角色列表 - 抛 ForbiddenException（防御性）")
        void emptyRoleList_shouldThrow() {
            User user = buildUser(1L, Constants.Role.ADMIN, Constants.UserStatus.NORMAL);
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(user));
        }

        @Test
        @DisplayName("用户角色为 null - 抛 NPE（防御性）")
        void userRoleNull_shouldThrow() {
            User user = buildUser(1L, null, Constants.UserStatus.NORMAL);
            // requiredRole.equals(null) → false，循环结束后抛 Forbidden
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(user, Constants.Role.ADMIN));
        }
    }

    // ==================== validateOwnershipOrAdmin ====================
    @Nested
    @DisplayName("validateOwnershipOrAdmin - 资源归属或管理员校验")
    class ValidateOwnershipOrAdminTests {

        @Test
        @DisplayName("操作者=资源所有者 - 通过（不查 DB）")
        void operatorIsOwner_shouldPassWithoutDbCall() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "borrow"));
            verifyNoInteractions(userMapper);
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("操作者≠所有者但是 ADMIN - 通过")
        void operatorIsAdmin_shouldPass() {
            User admin = buildUser(2L, Constants.Role.ADMIN, Constants.UserStatus.NORMAL);
            when(userMapper.selectById(2L)).thenReturn(admin);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(2L, 1L, "borrow"));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("操作者≠所有者但是 LIBRARIAN - 通过")
        void operatorIsLibrarian_shouldPass() {
            User librarian = buildUser(3L, Constants.Role.LIBRARIAN, Constants.UserStatus.NORMAL);
            when(userMapper.selectById(3L)).thenReturn(librarian);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(3L, 1L, "borrow"));
        }

        @Test
        @DisplayName("操作者为 READER 且非所有者 - 抛 ForbiddenException 并审计")
        void readerNotOwner_shouldThrowAndAudit() {
            User reader = buildUser(5L, Constants.Role.READER, Constants.UserStatus.NORMAL);
            when(userMapper.selectById(5L)).thenReturn(reader);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(5L, 1L, "borrow"));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(5L), eq("borrow"),
                    eq(Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN));
        }

        @Test
        @DisplayName("操作者非所有者且 DB 查不到（已删除）- 抛 ForbiddenException")
        void operatorNotFoundInDb_shouldThrow() {
            when(userMapper.selectById(99L)).thenReturn(null);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(99L, 1L, "borrow"));
            verify(securityAuditLogger).logAccessDenied(eq(99L), eq("borrow"), anyString());
        }

        @Test
        @DisplayName("操作者非所有者且角色为 VOLUNTEER - 抛 ForbiddenException")
        void volunteerNotOwner_shouldThrow() {
            // VOLUNTEER 不在豁免列表中
            User volunteer = buildUser(7L, Constants.Role.VOLUNTEER, Constants.UserStatus.NORMAL);
            when(userMapper.selectById(7L)).thenReturn(volunteer);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(7L, 1L, "borrow"));
        }
    }
}
