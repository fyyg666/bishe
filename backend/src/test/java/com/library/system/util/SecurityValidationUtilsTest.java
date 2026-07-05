package com.library.system.util;

import com.library.system.base.BaseTest;
import com.library.system.common.Constants;
import com.library.system.entity.User;
import com.library.system.exception.ForbiddenException;
import com.library.system.exception.ResourceNotFoundException;
import com.library.system.mapper.UserMapper;
import com.library.system.security.SecurityAuditLogger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * SecurityValidationUtils 单元测试
 * <p>
 * 该工具被多个 Service 共享用于权限校验，任何回归都会导致越权访问。
 * 重点覆盖：
 * <ul>
 *   <li>validateUser: 用户不存在 / 已禁用 / 已锁定 / 正常</li>
 *   <li>validateResourceOwnership: 同一用户 vs 不同用户（含审计日志触发）</li>
 *   <li>validateRole / validateAnyRole: 单角色与多角色校验</li>
 *   <li>validateOwnershipOrAdmin: 资源归属 / 管理员 / 图书管理员 / 越权 / 操作者不存在</li>
 * </ul>
 *
 * <p>注：{@link SecurityAuditLogger} 在 Java 25 上无法被 Mockito 的 inline mock maker
 * instrument，因此使用手写 Fake 替代 mock，同时保留对调用次数与参数的断言能力。
 * {@link UserMapper} 是接口，Mockito 仍可正常 mock。</p>
 */
@DisplayName("SecurityValidationUtils 单元测试")
class SecurityValidationUtilsTest extends BaseTest {

    /**
     * 手写 Fake：覆盖 logAccessDenied 以记录调用，避免触发 RequestContextHolder
     * 与 Mockito instrument 限制。
     */
    static class FakeSecurityAuditLogger extends SecurityAuditLogger {
        int accessDeniedCount = 0;
        Long lastUserId;
        String lastResource;
        String lastRole;

        @Override
        public void logAccessDenied(Long userId, String resource, String requiredRole) {
            accessDeniedCount++;
            lastUserId = userId;
            lastResource = resource;
            lastRole = requiredRole;
        }

        void reset() {
            accessDeniedCount = 0;
            lastUserId = null;
            lastResource = null;
            lastRole = null;
        }
    }

    @Mock
    private UserMapper userMapper;

    private FakeSecurityAuditLogger securityAuditLogger;
    private SecurityValidationUtils securityValidationUtils;

    private User normalUser;
    private User disabledUser;
    private User adminUser;
    private User librarianUser;
    private User volunteerUser;

    @BeforeEach
    void setUp() {
        securityAuditLogger = new FakeSecurityAuditLogger();
        securityValidationUtils = new SecurityValidationUtils(userMapper, securityAuditLogger);

        normalUser = new User();
        normalUser.setId(1L);
        normalUser.setUsername("reader1");
        normalUser.setRole(Constants.Role.READER);
        normalUser.setStatus(Constants.UserStatus.NORMAL);

        disabledUser = new User();
        disabledUser.setId(2L);
        disabledUser.setUsername("disabled1");
        disabledUser.setRole(Constants.Role.READER);
        disabledUser.setStatus(Constants.UserStatus.DISABLED);

        adminUser = new User();
        adminUser.setId(100L);
        adminUser.setUsername("admin1");
        adminUser.setRole(Constants.Role.ADMIN);
        adminUser.setStatus(Constants.UserStatus.NORMAL);

        librarianUser = new User();
        librarianUser.setId(101L);
        librarianUser.setUsername("librarian1");
        librarianUser.setRole(Constants.Role.LIBRARIAN);
        librarianUser.setStatus(Constants.UserStatus.NORMAL);

        volunteerUser = new User();
        volunteerUser.setId(102L);
        volunteerUser.setUsername("volunteer1");
        volunteerUser.setRole(Constants.Role.VOLUNTEER);
        volunteerUser.setStatus(Constants.UserStatus.NORMAL);
    }

    @Nested
    @DisplayName("validateUser 用户存在性 / 状态校验")
    class ValidateUserTests {
        @Test
        void validateUser_normal_shouldReturnUser() {
            when(userMapper.selectById(1L)).thenReturn(normalUser);
            User result = securityValidationUtils.validateUser(1L);
            assertNotNull(result);
            assertEquals(1L, result.getId());
            assertEquals(0, securityAuditLogger.accessDeniedCount,
                    "正常用户校验不应触发审计日志");
        }

        @Test
        void validateUser_notFound_shouldThrowResourceNotFound() {
            // 默认 mock 行为返回 null，等价于用户不存在
            ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(999L));
            // 用户不存在时不应该触发审计日志（仅是 404，不是越权）
            assertNotNull(ex.getMessage());
            assertEquals(0, securityAuditLogger.accessDeniedCount);
        }

        @Test
        void validateUser_disabled_shouldThrowForbidden() {
            when(userMapper.selectById(2L)).thenReturn(disabledUser);
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(2L));
            // 禁用用户属于权限问题，但当前实现并未触发审计日志 — 此断言锁定当前行为
            assertEquals(0, securityAuditLogger.accessDeniedCount);
        }

        @Test
        void validateUser_locked_shouldNotThrowException() {
            // 关键边界：仅 DISABLED 状态被拒，LOCKED 状态应通过（业务层另行处理）
            User lockedUser = new User();
            lockedUser.setId(3L);
            lockedUser.setUsername("locked1");
            lockedUser.setRole(Constants.Role.READER);
            lockedUser.setStatus(Constants.UserStatus.LOCKED);
            when(userMapper.selectById(3L)).thenReturn(lockedUser);

            User result = securityValidationUtils.validateUser(3L);
            assertNotNull(result);
            assertEquals(Constants.UserStatus.LOCKED, result.getStatus());
        }
    }

    @Nested
    @DisplayName("validateResourceOwnership 资源归属校验")
    class ValidateResourceOwnershipTests {
        @Test
        void validateOwnership_sameUserId_shouldNotThrowAndNotLog() {
            // 同一用户操作自己的资源：无异常、无审计日志
            securityValidationUtils.validateResourceOwnership(1L, 1L, "通知");
            assertEquals(0, securityAuditLogger.accessDeniedCount);
        }

        @Test
        void validateOwnership_differentUserId_shouldThrowAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "通知"));
            assertNotNull(ex.getMessage());
            // 必须触发审计日志，记录越权尝试
            assertEquals(1, securityAuditLogger.accessDeniedCount);
            assertEquals(1L, securityAuditLogger.lastUserId);
            assertEquals("通知", securityAuditLogger.lastResource);
            assertEquals("OWNER", securityAuditLogger.lastRole);
        }
    }

    @Nested
    @DisplayName("validateRole 单角色校验")
    class ValidateRoleTests {
        @Test
        void validateRole_matchingRole_shouldNotThrow() {
            securityValidationUtils.validateRole(adminUser, Constants.Role.ADMIN);
            assertEquals(0, securityAuditLogger.accessDeniedCount);
        }

        @Test
        void validateRole_mismatchedRole_shouldThrowAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(normalUser, Constants.Role.ADMIN));
            assertNotNull(ex.getMessage());
            assertEquals(1, securityAuditLogger.accessDeniedCount);
            assertEquals(normalUser.getId(), securityAuditLogger.lastUserId);
            assertEquals("role_check", securityAuditLogger.lastResource);
            assertEquals(Constants.Role.ADMIN, securityAuditLogger.lastRole);
        }

        @Test
        void validateRole_caseSensitive_roleMustMatchExactly() {
            // 角色字符串大小写敏感：ADMIN != admin，避免绕过
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(adminUser, "admin"));
        }
    }

    @Nested
    @DisplayName("validateAnyRole 多角色校验")
    class ValidateAnyRoleTests {
        @Test
        void validateAnyRole_userMatchesFirst_shouldNotThrow() {
            securityValidationUtils.validateAnyRole(adminUser,
                    Constants.Role.ADMIN, Constants.Role.LIBRARIAN);
            assertEquals(0, securityAuditLogger.accessDeniedCount);
        }

        @Test
        void validateAnyRole_userMatchesSecond_shouldNotThrow() {
            securityValidationUtils.validateAnyRole(librarianUser,
                    Constants.Role.ADMIN, Constants.Role.LIBRARIAN);
            assertEquals(0, securityAuditLogger.accessDeniedCount);
        }

        @Test
        void validateAnyRole_userMatchesNone_shouldThrow() {
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(volunteerUser,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
            // 注意：当前 validateAnyRole 实现只走 slf4j warn，并未调用 securityAuditLogger
            // （与 validateRole 的行为不一致，可能是潜在缺陷）。此断言锁定当前行为，
            // 若后续修复为统一审计，需同步更新。
            assertEquals(0, securityAuditLogger.accessDeniedCount);
        }

        @Test
        void validateAnyRole_singleRole_shouldBehaveLikeValidateRole() {
            securityValidationUtils.validateAnyRole(adminUser, Constants.Role.ADMIN);
            assertEquals(0, securityAuditLogger.accessDeniedCount);
        }
    }

    @Nested
    @DisplayName("validateOwnershipOrAdmin 归属或管理员校验")
    class ValidateOwnershipOrAdminTests {
        @Test
        void ownershipOrAdmin_sameUser_shouldNotQueryAndNotThrow() {
            // 关键性能/正确性回归点：归属用户应直接返回，不应触发额外 DB 查询
            securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "借阅记录");
            verify(userMapper, never()).selectById(anyLong());
            assertEquals(0, securityAuditLogger.accessDeniedCount);
        }

        @Test
        void ownershipOrAdmin_admin_shouldNotThrow() {
            when(userMapper.selectById(100L)).thenReturn(adminUser);
            securityValidationUtils.validateOwnershipOrAdmin(100L, 1L, "借阅记录");
            assertEquals(0, securityAuditLogger.accessDeniedCount);
        }

        @Test
        void ownershipOrAdmin_librarian_shouldNotThrow() {
            when(userMapper.selectById(101L)).thenReturn(librarianUser);
            securityValidationUtils.validateOwnershipOrAdmin(101L, 1L, "借阅记录");
            assertEquals(0, securityAuditLogger.accessDeniedCount);
        }

        @Test
        void ownershipOrAdmin_otherRole_shouldThrowAndAudit() {
            // 普通读者或志愿者访问他人资源：必须拒绝
            when(userMapper.selectById(102L)).thenReturn(volunteerUser);
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(102L, 1L, "借阅记录"));
            assertEquals(1, securityAuditLogger.accessDeniedCount);
            assertEquals(102L, securityAuditLogger.lastUserId);
            assertEquals("借阅记录", securityAuditLogger.lastResource);
            // 期望 requiredRole 形如 "ADMIN/LIBRARIAN"
            assertNotNull(securityAuditLogger.lastRole);
            assertTrue(securityAuditLogger.lastRole.contains(Constants.Role.ADMIN));
            assertTrue(securityAuditLogger.lastRole.contains(Constants.Role.LIBRARIAN));
        }

        @Test
        void ownershipOrAdmin_operatorNotFound_shouldThrowAndAudit() {
            // 操作者不存在（selectById 默认返回 null）：必须拒绝，不能放行
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(404L, 1L, "借阅记录"));
            assertEquals(1, securityAuditLogger.accessDeniedCount);
            assertEquals(404L, securityAuditLogger.lastUserId);
            assertEquals("借阅记录", securityAuditLogger.lastResource);
        }
    }
}
