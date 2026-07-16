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
 * 安全验证工具类单元测试
 * <p>
 * 覆盖目标：SecurityValidationUtils 被多个 Service 层调用进行权限校验和资源归属检查，
 * 是权限边界的关键守门人。若该类行为回归（如禁用用户被放行、越权操作未拦截），
 * 将直接导致权限提升漏洞或越权访问事故，属于业务关键的安全核心。
 * </p>
 */
@DisplayName("SecurityValidationUtils 权限校验工具单元测试")
class SecurityValidationUtilsTest extends BaseTest {

    @Mock
    private UserMapper userMapper;

    @Mock
    private SecurityAuditLogger securityAuditLogger;

    @InjectMocks
    private SecurityValidationUtils securityValidationUtils;

    // ==================== validateUser ====================

    @Nested
    @DisplayName("validateUser 用户存在性与状态校验")
    class ValidateUserTests {

        @Test
        @DisplayName("正常状态用户 - 应返回User实体")
        void validateUser_normalUser_shouldReturnUser() {
            User user = buildUser(1L, "reader", Constants.UserStatus.NORMAL, Constants.Role.READER);
            when(userMapper.selectById(1L)).thenReturn(user);

            User result = securityValidationUtils.validateUser(1L);

            assertNotNull(result);
            assertEquals(1L, result.getId());
            assertEquals(Constants.UserStatus.NORMAL, result.getStatus());
        }

        @Test
        @DisplayName("用户不存在 - 应抛ResourceNotFoundException")
        void validateUser_notExists_shouldThrowResourceNotFound() {
            when(userMapper.selectById(999L)).thenReturn(null);

            ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(999L));

            assertEquals(ErrorCode.READER_NOT_FOUND, ex.getErrorCode());
        }

        @Test
        @DisplayName("禁用状态用户 - 应抛ForbiddenException")
        void validateUser_disabled_shouldThrowForbidden() {
            User user = buildUser(2L, "badguy", Constants.UserStatus.DISABLED, Constants.Role.READER);
            when(userMapper.selectById(2L)).thenReturn(user);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(2L));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
        }

        @Test
        @DisplayName("锁定状态用户 - 不属于DISABLED，应放行通过")
        void validateUser_lockedStatus_shouldPassThrough() {
            // 锁定状态不是DISABLED，验证只对DISABLED拦截的逻辑分支
            User user = buildUser(3L, "locked", Constants.UserStatus.LOCKED, Constants.Role.READER);
            when(userMapper.selectById(3L)).thenReturn(user);

            User result = assertDoesNotThrow(() -> securityValidationUtils.validateUser(3L));
            assertEquals(Constants.UserStatus.LOCKED, result.getStatus());
        }
    }

    // ==================== validateResourceOwnership ====================

    @Nested
    @DisplayName("validateResourceOwnership 资源归属校验")
    class ValidateResourceOwnershipTests {

        @Test
        @DisplayName("操作者与资源归属一致 - 应放行，不记录审计")
        void validateResourceOwnership_sameOwner_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateResourceOwnership(1L, 1L, "公告"));

            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("操作者与资源归属不一致 - 应抛ForbiddenException并记录审计")
        void validateResourceOwnership_differentOwner_shouldThrowAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "公告"));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(1L, "公告", "OWNER");
        }

        @Test
        @DisplayName("【边界缺陷锁定】operatorId为null - 当前实现会抛NPE（operatorId.equals调用空指针）")
        void validateResourceOwnership_nullOperator_currentlyThrowsNPE_exposingGap() {
            // 此测试锁定当前实现的真实行为：当 operatorId 为 null 时，
            // operatorId.equals(resourceUserId) 会抛 NullPointerException 而非业务异常。
            // 这是一个边界缺陷，测试用例将其显式化，便于未来修复时回归检测：
            //   修复后应改为：assertThrows(ForbiddenException.class, ...)
            //   并验证 securityAuditLogger.logAccessDenied(null, "公告", "OWNER") 被调用
            assertThrows(NullPointerException.class,
                    () -> securityValidationUtils.validateResourceOwnership(null, 2L, "公告"));
        }

        @Test
        @DisplayName("【边界缺陷锁定】operatorId与resourceUserId均为null - 当前实现会抛NPE")
        void validateResourceOwnership_bothNull_currentlyThrowsNPE_exposingGap() {
            // 同上：null.equals(null) 不可调用，源码未做null防御
            assertThrows(NullPointerException.class,
                    () -> securityValidationUtils.validateResourceOwnership(null, null, "公告"));
        }
    }

    // ==================== validateRole ====================

    @Nested
    @DisplayName("validateRole 角色精确匹配校验")
    class ValidateRoleTests {

        @Test
        @DisplayName("角色匹配 - 应放行")
        void validateRole_matchingRole_shouldPass() {
            User user = buildUser(1L, "admin", Constants.UserStatus.NORMAL, Constants.Role.ADMIN);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateRole(user, Constants.Role.ADMIN));

            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("角色不匹配 - 应抛ForbiddenException并记录审计")
        void validateRole_mismatchRole_shouldThrowAndAudit() {
            User user = buildUser(2L, "reader", Constants.UserStatus.NORMAL, Constants.Role.READER);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(user, Constants.Role.ADMIN));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(2L, "role_check", Constants.Role.ADMIN);
        }
    }

    // ==================== validateAnyRole ====================

    @Nested
    @DisplayName("validateAnyRole 多角色任一匹配校验")
    class ValidateAnyRoleTests {

        @Test
        @DisplayName("命中第一个角色 - 应放行")
        void validateAnyRole_matchFirst_shouldPass() {
            User user = buildUser(1L, "admin", Constants.UserStatus.NORMAL, Constants.Role.ADMIN);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(user, Constants.Role.ADMIN, Constants.Role.LIBRARIAN));

            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("命中后续角色 - 应放行（验证遍历逻辑）")
        void validateAnyRole_matchSecond_shouldPass() {
            User user = buildUser(1L, "lib", Constants.UserStatus.NORMAL, Constants.Role.LIBRARIAN);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(user, Constants.Role.ADMIN, Constants.Role.LIBRARIAN));

            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("全部角色均不匹配 - 应抛ForbiddenException（注意：与validateRole不同，本方法不调用审计日志）")
        void validateAnyRole_matchNone_shouldThrow() {
            User user = buildUser(2L, "reader", Constants.UserStatus.NORMAL, Constants.Role.READER);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(user, Constants.Role.ADMIN, Constants.Role.LIBRARIAN));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            // 注：源码实现只做 log.warn，未调用 securityAuditLogger.logAccessDenied
            // 此处锁定该实现细节，避免后续误改引入回归
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("空角色数组 - 应抛ForbiddenException（不匹配任何角色）")
        void validateAnyRole_emptyRoles_shouldThrow() {
            User user = buildUser(2L, "reader", Constants.UserStatus.NORMAL, Constants.Role.READER);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(user));
        }
    }

    // ==================== validateOwnershipOrAdmin ====================

    @Nested
    @DisplayName("validateOwnershipOrAdmin 归属或管理员放行校验")
    class ValidateOwnershipOrAdminTests {

        @Test
        @DisplayName("操作者即资源所属 - 应放行，不查询DB")
        void validateOwnershipOrAdmin_owner_shouldPassWithoutDb() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "借阅记录"));

            verify(userMapper, never()).selectById(anyLong());
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("非归属但为ADMIN - 应放行")
        void validateOwnershipOrAdmin_admin_shouldPass() {
            User admin = buildUser(10L, "admin", Constants.UserStatus.NORMAL, Constants.Role.ADMIN);
            when(userMapper.selectById(10L)).thenReturn(admin);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(10L, 1L, "借阅记录"));

            verify(userMapper).selectById(10L);
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("非归属但为LIBRARIAN - 应放行")
        void validateOwnershipOrAdmin_librarian_shouldPass() {
            User librarian = buildUser(11L, "lib", Constants.UserStatus.NORMAL, Constants.Role.LIBRARIAN);
            when(userMapper.selectById(11L)).thenReturn(librarian);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(11L, 1L, "借阅记录"));

            verify(userMapper).selectById(11L);
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("非归属且为READER - 应抛ForbiddenException并审计")
        void validateOwnershipOrAdmin_reader_shouldThrowAndAudit() {
            User reader = buildUser(12L, "reader", Constants.UserStatus.NORMAL, Constants.Role.READER);
            when(userMapper.selectById(12L)).thenReturn(reader);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(12L, 1L, "借阅记录"));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(12L), eq("借阅记录"), anyString());
        }

        @Test
        @DisplayName("操作者查询DB返回null - 应抛ForbiddenException，避免空指针")
        void validateOwnershipOrAdmin_operatorNotFound_shouldThrow() {
            when(userMapper.selectById(99L)).thenReturn(null);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(99L, 1L, "借阅记录"));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(99L), eq("借阅记录"), anyString());
        }
    }

    // ==================== helper ====================

    private User buildUser(Long id, String username, String status, String role) {
        User user = new User();
        user.setId(id);
        user.setUsername(username);
        user.setStatus(status);
        user.setRole(role);
        return user;
    }
}
