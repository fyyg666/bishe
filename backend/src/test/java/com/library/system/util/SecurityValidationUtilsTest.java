package com.library.system.util;

import com.library.system.base.BaseTest;
import com.library.system.common.Constants;
import com.library.system.entity.User;
import com.library.system.exception.ForbiddenException;
import com.library.system.exception.ResourceNotFoundException;
import com.library.system.mapper.UserMapper;
import com.library.system.security.SecurityAuditLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 权限校验工具类单元测试
 * <p>
 * 该工具被多个 Service（公告、读者、座位、志愿服务等）用于统一的权限边界校验，
 * 是越权访问防护的最后一道闸门。任一分支回归都会直接导致水平/垂直越权漏洞，
 * 属最高优先级覆盖目标。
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

    private User newUser(Long id, String role, String status) {
        User u = new User();
        u.setId(id);
        u.setUsername("user" + id);
        u.setRole(role);
        u.setStatus(status);
        return u;
    }

    @Nested
    @DisplayName("validateUser - 用户存在性与状态校验")
    class ValidateUserTests {

        @Test
        void validateUser_notFound_shouldThrowResourceNotFound() {
            when(userMapper.selectById(999L)).thenReturn(null);

            assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(999L));
        }

        @Test
        void validateUser_disabled_shouldThrowForbidden() {
            when(userMapper.selectById(2L)).thenReturn(newUser(2L, Constants.Role.READER, Constants.UserStatus.DISABLED));

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(2L));
        }

        @Test
        void validateUser_normal_shouldReturnUser() {
            User user = newUser(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);
            when(userMapper.selectById(1L)).thenReturn(user);

            User result = securityValidationUtils.validateUser(1L);
            assertSame(user, result);
        }
    }

    @Nested
    @DisplayName("validateResourceOwnership - 资源归属校验")
    class ValidateOwnershipTests {

        @Test
        void validateResourceOwnership_sameOwner_shouldNotThrow() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateResourceOwnership(1L, 1L, "公告"));
        }

        @Test
        void validateResourceOwnership_differentOwner_shouldThrowAndAudit() {
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "公告"));

            // 越权必须留下审计痕迹
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("公告"), eq("OWNER"));
        }
    }

    @Nested
    @DisplayName("validateRole - 精确角色校验")
    class ValidateRoleTests {

        @Test
        void validateRole_matched_shouldNotThrow() {
            User user = newUser(1L, Constants.Role.ADMIN, Constants.UserStatus.NORMAL);
            assertDoesNotThrow(() -> securityValidationUtils.validateRole(user, Constants.Role.ADMIN));
        }

        @Test
        void validateRole_mismatched_shouldThrowAndAudit() {
            User user = newUser(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(user, Constants.Role.ADMIN));

            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("role_check"), eq(Constants.Role.ADMIN));
        }
    }

    @Nested
    @DisplayName("validateAnyRole - 多角色任一匹配")
    class ValidateAnyRoleTests {

        @Test
        void validateAnyRole_matchesOne_shouldNotThrow() {
            User user = newUser(1L, Constants.Role.LIBRARIAN, Constants.UserStatus.NORMAL);
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(user, Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
        }

        @Test
        void validateAnyRole_matchesNone_shouldThrow() {
            User user = newUser(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(user, Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
        }

        @Test
        void validateAnyRole_nullUser_shouldThrowNpe() {
            // 显式约定：传入 null user 属调用方契约违反，应快速失败而非被静默吞掉
            assertThrows(NullPointerException.class,
                    () -> securityValidationUtils.validateAnyRole(null, Constants.Role.ADMIN));
        }
    }

    @Nested
    @DisplayName("validateOwnershipOrAdmin - 归属或管理员放行")
    class ValidateOwnershipOrAdminTests {

        @Test
        void owner_shouldNotThrowAndNotQueryUserMapper() {
            // 资源归属者本人操作：直接放行，不应查询数据库
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "预约"));

            verify(userMapper, never()).selectById(1L);
        }

        @Test
        void admin_shouldBeAllowed() {
            when(userMapper.selectById(10L))
                    .thenReturn(newUser(10L, Constants.Role.ADMIN, Constants.UserStatus.NORMAL));

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(10L, 1L, "预约"));
        }

        @Test
        void librarian_shouldBeAllowed() {
            when(userMapper.selectById(11L))
                    .thenReturn(newUser(11L, Constants.Role.LIBRARIAN, Constants.UserStatus.NORMAL));

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(11L, 1L, "预约"));
        }

        @Test
        void stranger_shouldThrowAndAudit() {
            when(userMapper.selectById(20L))
                    .thenReturn(newUser(20L, Constants.Role.READER, Constants.UserStatus.NORMAL));

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(20L, 1L, "预约"));

            verify(securityAuditLogger).logAccessDenied(eq(20L), eq("预约"),
                    eq(Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN));
        }

        @Test
        void operatorNotFound_shouldThrowForbidden() {
            // 操作者不存在（selectById 返回 null）：既非 owner 也非管理员，应拒绝
            when(userMapper.selectById(99L)).thenReturn(null);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(99L, 1L, "预约"));
        }
    }
}
