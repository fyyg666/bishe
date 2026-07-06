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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * SecurityValidationUtils 单元测试
 * <p>
 * 该工具在多个 Service 中执行权限校验，是越权与提权防护的关键路径。覆盖以下风险行为：
 * <ul>
 *   <li>validateUser: 用户不存在/已禁用必须拒绝（防越权使用禁用账号）</li>
 *   <li>validateResourceOwnership: 跨用户操作资源必须拒绝并落审计日志</li>
 *   <li>validateRole / validateAnyRole: 角色不匹配必须拒绝</li>
 *   <li>validateOwnershipOrAdmin: 管理员越权路径必须仅限 ADMIN/LIBRARIAN</li>
 * </ul>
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
        User u = new User();
        u.setId(id);
        u.setUsername("user-" + id);
        u.setRole(role);
        u.setStatus(status);
        return u;
    }

    @Nested
    @DisplayName("validateUser 用户存在性 / 状态校验")
    class ValidateUserTests {
        @Test
        @DisplayName("用户不存在 - 抛 ResourceNotFoundException")
        void userNotFound_throws() {
            when(userMapper.selectById(99L)).thenReturn(null);

            ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(99L));
            // 不应落审计日志（用户根本不存在，无可审计对象）
            verifyNoInteractions(securityAuditLogger);
            assertNotNull(ex);
        }

        @Test
        @DisplayName("用户已禁用 - 抛 ForbiddenException")
        void userDisabled_throws() {
            when(userMapper.selectById(1L))
                    .thenReturn(buildUser(1L, Constants.Role.READER, Constants.UserStatus.DISABLED));

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(1L));
        }

        @Test
        @DisplayName("正常用户 - 返回 User 实体")
        void normalUser_returned() {
            User user = buildUser(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);
            when(userMapper.selectById(1L)).thenReturn(user);

            User result = securityValidationUtils.validateUser(1L);
            assertSame(user, result);
        }

        @Test
        @DisplayName("锁定状态用户 - 视为非禁用可放行（仅校验 DISABLED）")
        void lockedUser_passedThrough() {
            when(userMapper.selectById(1L))
                    .thenReturn(buildUser(1L, Constants.Role.READER, Constants.UserStatus.LOCKED));

            // 当前实现仅拦截 DISABLED；LOCKED 不在此工具职责内（由 AccountLockService 处理）
            User result = securityValidationUtils.validateUser(1L);
            assertNotNull(result);
        }
    }

    @Nested
    @DisplayName("validateResourceOwnership 资源归属校验")
    class ValidateResourceOwnershipTests {
        @Test
        @DisplayName("操作者与资源归属相同 - 放行且不落审计")
        void sameOwner_passes() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateResourceOwnership(1L, 1L, "通知"));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("操作者与资源归属不同 - 抛 ForbiddenException 并落审计")
        void differentOwner_throwsAndAudits() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "通知"));
            assertNotNull(ex);
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("通知"), eq("OWNER"));
        }
    }

    @Nested
    @DisplayName("validateRole 单角色校验")
    class ValidateRoleTests {
        @Test
        @DisplayName("角色匹配 - 放行")
        void roleMatches_passes() {
            User user = buildUser(1L, Constants.Role.ADMIN, Constants.UserStatus.NORMAL);
            assertDoesNotThrow(() -> securityValidationUtils.validateRole(user, Constants.Role.ADMIN));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("角色不匹配 - 抛 ForbiddenException 并落审计")
        void roleMismatch_throwsAndAudits() {
            User user = buildUser(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(user, Constants.Role.ADMIN));
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("role_check"), eq(Constants.Role.ADMIN));
        }
    }

    @Nested
    @DisplayName("validateAnyRole 多角色任一匹配")
    class ValidateAnyRoleTests {
        @Test
        @DisplayName("命中其中一个角色 - 放行")
        void matchesOne_passes() {
            User user = buildUser(1L, Constants.Role.LIBRARIAN, Constants.UserStatus.NORMAL);
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(user,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("未命中任何角色 - 抛 ForbiddenException")
        void matchesNone_throws() {
            User user = buildUser(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);
            // validateAnyRole 仅通过 SLF4J log.warn 记录，不调用 SecurityAuditLogger
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(user,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
            assertNotNull(ex);
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("空角色数组 - 抛 ForbiddenException")
        void emptyRolesArray_throws() {
            User user = buildUser(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(user));
        }
    }

    @Nested
    @DisplayName("validateOwnershipOrAdmin 归属或管理员放行")
    class ValidateOwnershipOrAdminTests {
        @Test
        @DisplayName("操作者即资源所有者 - 放行，不查询用户表")
        void owner_passes_withoutDbLookup() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "通知"));
            verifyNoInteractions(userMapper);
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("操作者为 ADMIN - 跨用户操作放行")
        void admin_passes() {
            when(userMapper.selectById(10L))
                    .thenReturn(buildUser(10L, Constants.Role.ADMIN, Constants.UserStatus.NORMAL));

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(10L, 1L, "通知"));
            verify(securityAuditLogger, never()).logAccessDenied(anyLong(), anyString(), anyString());
        }

        @Test
        @DisplayName("操作者为 LIBRARIAN - 跨用户操作放行")
        void librarian_passes() {
            when(userMapper.selectById(20L))
                    .thenReturn(buildUser(20L, Constants.Role.LIBRARIAN, Constants.UserStatus.NORMAL));

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(20L, 1L, "通知"));
        }

        @Test
        @DisplayName("操作者为 READER - 跨用户操作拒绝")
        void reader_denied() {
            when(userMapper.selectById(30L))
                    .thenReturn(buildUser(30L, Constants.Role.READER, Constants.UserStatus.NORMAL));

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(30L, 1L, "通知"));
            verify(securityAuditLogger).logAccessDenied(eq(30L), eq("通知"),
                    contains(Constants.Role.ADMIN));
        }

        @Test
        @DisplayName("操作者不存在于用户表 - 拒绝（防越权者伪造 ID）")
        void operatorNotFound_denied() {
            when(userMapper.selectById(40L)).thenReturn(null);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(40L, 1L, "通知"));
            verify(securityAuditLogger).logAccessDenied(eq(40L), eq("通知"), anyString());
        }
    }
}
