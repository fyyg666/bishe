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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * SecurityValidationUtils 单元测试
 * <p>
 * 该工具封装了权限校验与资源归属校验，被多个 Service 下游共享调用，
 * 属于权限校验/数据验证类核心逻辑，此前无任何直接测试覆盖。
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

    private User buildUser(Long id, String role, String status) {
        User user = new User();
        user.setId(id);
        user.setUsername("user-" + id);
        user.setRole(role);
        user.setStatus(status);
        return user;
    }

    @Nested
    @DisplayName("validateUser: 用户存在性与状态校验")
    class ValidateUserTests {

        @Test
        @DisplayName("用户不存在 - 抛 ResourceNotFoundException(READER_NOT_FOUND)")
        void validateUser_notFound_shouldThrow() {
            when(userMapper.selectById(999L)).thenReturn(null);

            ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(999L));

            assertEquals(ErrorCode.READER_NOT_FOUND, ex.getErrorCode());
            // 不应触发访问拒绝审计
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("用户已禁用 - 抛 ForbiddenException(INSUFFICIENT_PERMISSION)")
        void validateUser_disabled_shouldThrow() {
            when(userMapper.selectById(1L)).thenReturn(buildUser(1L, Constants.Role.READER, Constants.UserStatus.DISABLED));

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(1L));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("正常用户 - 返回该用户实体")
        void validateUser_normal_shouldReturnUser() {
            User user = buildUser(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);
            when(userMapper.selectById(1L)).thenReturn(user);

            User result = securityValidationUtils.validateUser(1L);

            assertSame(user, result);
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("锁定状态用户 - 不视为禁用，应返回用户（仅 DISABLED 被拦截）")
        void validateUser_locked_shouldReturnUser() {
            User user = buildUser(1L, Constants.Role.READER, Constants.UserStatus.LOCKED);
            when(userMapper.selectById(1L)).thenReturn(user);

            User result = securityValidationUtils.validateUser(1L);

            assertSame(user, result);
        }
    }

    @Nested
    @DisplayName("validateResourceOwnership: 资源归属校验")
    class ValidateOwnershipTests {

        @Test
        @DisplayName("操作者即资源归属者 - 放行且不记审计")
        void validateResourceOwnership_sameOwner_shouldPass() {
            securityValidationUtils.validateResourceOwnership(1L, 1L, "通知");

            verifyNoInteractions(securityAuditLogger, userMapper);
        }

        @Test
        @DisplayName("操作者非资源归属者 - 抛 ForbiddenException 并记录 OWNER 审计")
        void validateResourceOwnership_differentOwner_shouldThrowAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "通知"));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("通知"), eq("OWNER"));
        }
    }

    @Nested
    @DisplayName("validateRole / validateAnyRole: 角色校验")
    class ValidateRoleTests {

        @Test
        @DisplayName("角色匹配 - 放行")
        void validateRole_match_shouldPass() {
            User user = buildUser(1L, Constants.Role.ADMIN, Constants.UserStatus.NORMAL);
            securityValidationUtils.validateRole(user, Constants.Role.ADMIN);
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("角色不匹配 - 抛 ForbiddenException 并审计所需角色")
        void validateRole_mismatch_shouldThrowAndAudit() {
            User user = buildUser(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(user, Constants.Role.ADMIN));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("role_check"), eq(Constants.Role.ADMIN));
        }

        @Test
        @DisplayName("任一角色匹配 - 放行（命中第二个候选）")
        void validateAnyRole_matchSecond_shouldPass() {
            User user = buildUser(1L, Constants.Role.LIBRARIAN, Constants.UserStatus.NORMAL);
            securityValidationUtils.validateAnyRole(user, Constants.Role.ADMIN, Constants.Role.LIBRARIAN);
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("所有候选角色均不匹配 - 抛 ForbiddenException")
        void validateAnyRole_noneMatch_shouldThrow() {
            User user = buildUser(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(user, Constants.Role.ADMIN, Constants.Role.LIBRARIAN));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("role_check"), eq("ADMIN, LIBRARIAN"));
        }
    }

    @Nested
    @DisplayName("validateOwnershipOrAdmin: 归属或管理员放行")
    class ValidateOwnershipOrAdminTests {

        @Test
        @DisplayName("操作者即归属者 - 放行且不查询用户表")
        void sameUser_shouldPassWithoutDbLookup() {
            securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "预约");

            verify(userMapper, never()).selectById(org.mockito.ArgumentMatchers.anyLong());
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("管理员操作他人资源 - 放行")
        void admin_shouldPass() {
            when(userMapper.selectById(1L)).thenReturn(buildUser(1L, Constants.Role.ADMIN, Constants.UserStatus.NORMAL));

            securityValidationUtils.validateOwnershipOrAdmin(1L, 2L, "预约");

            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("图书管理员操作他人资源 - 放行")
        void librarian_shouldPass() {
            when(userMapper.selectById(1L)).thenReturn(buildUser(1L, Constants.Role.LIBRARIAN, Constants.UserStatus.NORMAL));

            securityValidationUtils.validateOwnershipOrAdmin(1L, 2L, "预约");

            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("普通读者操作他人资源 - 抛 ForbiddenException 并审计")
        void reader_otherResource_shouldThrow() {
            when(userMapper.selectById(1L)).thenReturn(buildUser(1L, Constants.Role.READER, Constants.UserStatus.NORMAL));

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(1L, 2L, "预约"));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("预约"), eq(Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN));
        }

        @Test
        @DisplayName("操作者用户记录不存在 - 抛 ForbiddenException（不抛 NPE）")
        void operatorNotFound_shouldThrowForbiddenNotNpe() {
            when(userMapper.selectById(1L)).thenReturn(null);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(1L, 2L, "预约"));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("预约"), eq(Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN));
        }
    }
}
