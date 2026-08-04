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
import static org.mockito.Mockito.*;

/**
 * {@link SecurityValidationUtils} 单元测试
 * <p>
 * 该组件被多个 Service 用来集中执行权限校验（用户存在性、归属、角色、管理员越权）。
 * 任何分支的回归都可能导致越权访问或正常用户被误拒。
 * 这里覆盖每个 public 方法的成功/失败路径以及 {@link SecurityAuditLogger} 的调用契约。
 * </p>
 * <p>
 * 实现说明：{@link SecurityAuditLogger} 是具体类且依赖 RequestContextHolder，
 * 在当前 JDK 25 下 Mockito inline mock maker 无法对其生成 mock。因此使用一个真实子类
 * {@link AuditLoggerStub} 重写 {@code logAccessDenied} 来记录调用次数与参数，
 * 既能验证审计契约，又避免了 mock 兼容性问题。
 * </p>
 */
@DisplayName("SecurityValidationUtils 权限校验测试")
class SecurityValidationUtilsTest extends BaseTest {

    /** SecurityAuditLogger 测试替身：记录 logAccessDenied 的调用次数与参数。 */
    static class AuditLoggerStub extends SecurityAuditLogger {
        int accessDeniedCount = 0;
        Long lastUserId;
        String lastResource;
        String lastRequiredRole;

        @Override
        public void logAccessDenied(Long userId, String resource, String requiredRole) {
            accessDeniedCount++;
            lastUserId = userId;
            lastResource = resource;
            lastRequiredRole = requiredRole;
        }
    }

    @Mock
    private UserMapper userMapper;

    private AuditLoggerStub auditLogger;
    private SecurityValidationUtils securityValidationUtils;

    private User normalUser;
    private User adminUser;
    private User librarianUser;
    private User disabledUser;

    @BeforeEach
    void setUp() {
        auditLogger = new AuditLoggerStub();
        securityValidationUtils = new SecurityValidationUtils(userMapper, auditLogger);

        normalUser = new User();
        normalUser.setId(1L);
        normalUser.setUsername("reader1");
        normalUser.setRole(Constants.Role.READER);
        normalUser.setStatus(Constants.UserStatus.NORMAL);

        adminUser = new User();
        adminUser.setId(2L);
        adminUser.setUsername("admin1");
        adminUser.setRole(Constants.Role.ADMIN);
        adminUser.setStatus(Constants.UserStatus.NORMAL);

        librarianUser = new User();
        librarianUser.setId(3L);
        librarianUser.setUsername("librarian1");
        librarianUser.setRole(Constants.Role.LIBRARIAN);
        librarianUser.setStatus(Constants.UserStatus.NORMAL);

        disabledUser = new User();
        disabledUser.setId(4L);
        disabledUser.setUsername("disabled1");
        disabledUser.setRole(Constants.Role.READER);
        disabledUser.setStatus(Constants.UserStatus.DISABLED);
    }

    // ==================== validateUser ====================
    @Nested
    @DisplayName("validateUser: 用户存在性与状态校验")
    class ValidateUserTest {

        @Test
        @DisplayName("用户不存在时抛 ResourceNotFoundException，不触发审计日志")
        void validateUser_notExists_shouldThrowResourceNotFound() {
            when(userMapper.selectById(99L)).thenReturn(null);

            ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(99L));
            assertNotNull(ex);
            assertEquals(0, auditLogger.accessDeniedCount, "用户不存在时不应记录审计日志");
        }

        @Test
        @DisplayName("用户状态为 DISABLED 时抛 ForbiddenException")
        void validateUser_disabled_shouldThrowForbidden() {
            when(userMapper.selectById(4L)).thenReturn(disabledUser);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(4L));
        }

        @Test
        @DisplayName("用户状态为 NORMAL 时返回用户实体")
        void validateUser_normal_shouldReturnUser() {
            when(userMapper.selectById(1L)).thenReturn(normalUser);

            User result = securityValidationUtils.validateUser(1L);
            assertSame(normalUser, result);
        }

        @Test
        @DisplayName("用户状态为 LOCKED（非 DISABLED）时仍允许通过（仅拦截 DISABLED）")
        void validateUser_locked_shouldReturnUser() {
            User lockedUser = new User();
            lockedUser.setId(5L);
            lockedUser.setUsername("locked1");
            lockedUser.setRole(Constants.Role.READER);
            lockedUser.setStatus(Constants.UserStatus.LOCKED);
            when(userMapper.selectById(5L)).thenReturn(lockedUser);

            User result = securityValidationUtils.validateUser(5L);
            assertSame(lockedUser, result);
        }
    }

    // ==================== validateResourceOwnership ====================
    @Nested
    @DisplayName("validateResourceOwnership: 资源归属校验")
    class ValidateResourceOwnershipTest {

        @Test
        @DisplayName("操作者与资源属主一致时通过且不记录审计日志")
        void validateResourceOwnership_sameOwner_shouldPassWithoutAudit() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateResourceOwnership(1L, 1L, "公告"));
            assertEquals(0, auditLogger.accessDeniedCount);
        }

        @Test
        @DisplayName("操作者与资源属主不一致时抛 ForbiddenException 并记录审计日志")
        void validateResourceOwnership_differentOwner_shouldThrowAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "公告"));
            assertNotNull(ex);
            assertEquals(1, auditLogger.accessDeniedCount);
            assertEquals(1L, auditLogger.lastUserId);
            assertEquals("公告", auditLogger.lastResource);
            assertEquals("OWNER", auditLogger.lastRequiredRole);
        }
    }

    // ==================== validateRole ====================
    @Nested
    @DisplayName("validateRole: 单一角色校验")
    class ValidateRoleTest {

        @Test
        @DisplayName("用户角色匹配时通过且不记录审计日志")
        void validateRole_match_shouldPassWithoutAudit() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateRole(adminUser, Constants.Role.ADMIN));
            assertEquals(0, auditLogger.accessDeniedCount);
        }

        @Test
        @DisplayName("用户角色不匹配时抛 ForbiddenException 并记录审计日志")
        void validateRole_mismatch_shouldThrowAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(normalUser, Constants.Role.ADMIN));
            assertNotNull(ex);
            assertEquals(1, auditLogger.accessDeniedCount);
            assertEquals(1L, auditLogger.lastUserId);
            assertEquals("role_check", auditLogger.lastResource);
            assertEquals(Constants.Role.ADMIN, auditLogger.lastRequiredRole);
        }
    }

    // ==================== validateAnyRole ====================
    @Nested
    @DisplayName("validateAnyRole: 多角色任一匹配校验")
    class ValidateAnyRoleTest {

        @Test
        @DisplayName("用户角色在允许列表中时通过")
        void validateAnyRole_matchInList_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(
                            librarianUser,
                            Constants.Role.ADMIN,
                            Constants.Role.LIBRARIAN));
            assertEquals(0, auditLogger.accessDeniedCount);
        }

        @Test
        @DisplayName("用户角色不在允许列表中时抛 ForbiddenException")
        void validateAnyRole_notInList_shouldThrow() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(
                            normalUser,
                            Constants.Role.ADMIN,
                            Constants.Role.LIBRARIAN));
            assertNotNull(ex);
            // 注意：当前 validateAnyRole 实现仅 log.warn 后抛异常，
            // 与 validateRole 不同，未调用 securityAuditLogger.logAccessDenied。
            // 此处断言记录生产代码的实际行为；若后续补齐审计调用，本断言需同步更新。
            assertEquals(0, auditLogger.accessDeniedCount);
        }

        @Test
        @DisplayName("允许角色为单个时也能正确判定")
        void validateAnyRole_singleRole_shouldWork() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(adminUser, Constants.Role.ADMIN));
            assertEquals(0, auditLogger.accessDeniedCount);
        }
    }

    // ==================== validateOwnershipOrAdmin ====================
    @Nested
    @DisplayName("validateOwnershipOrAdmin: 归属或管理员越权校验")
    class ValidateOwnershipOrAdminTest {

        @Test
        @DisplayName("操作者与属主一致时通过且不查询 userMapper")
        void validateOwnershipOrAdmin_sameOwner_shouldPassWithoutMapperCall() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "借阅记录"));
            verify(userMapper, never()).selectById(anyLong());
            assertEquals(0, auditLogger.accessDeniedCount);
        }

        @Test
        @DisplayName("操作者为 ADMIN 时通过")
        void validateOwnershipOrAdmin_admin_shouldPass() {
            when(userMapper.selectById(2L)).thenReturn(adminUser);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(2L, 1L, "借阅记录"));
            verify(userMapper).selectById(2L);
            assertEquals(0, auditLogger.accessDeniedCount);
        }

        @Test
        @DisplayName("操作者为 LIBRARIAN 时通过")
        void validateOwnershipOrAdmin_librarian_shouldPass() {
            when(userMapper.selectById(3L)).thenReturn(librarianUser);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(3L, 1L, "借阅记录"));
            verify(userMapper).selectById(3L);
            assertEquals(0, auditLogger.accessDeniedCount);
        }

        @Test
        @DisplayName("操作者为普通读者且非属主时抛 ForbiddenException 并记录审计日志")
        void validateOwnershipOrAdmin_readerNotOwner_shouldThrowAndAudit() {
            when(userMapper.selectById(1L)).thenReturn(normalUser);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(1L, 99L, "借阅记录"));
            assertEquals(1, auditLogger.accessDeniedCount);
            assertEquals(1L, auditLogger.lastUserId);
            assertEquals("借阅记录", auditLogger.lastResource);
            assertEquals(Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN,
                    auditLogger.lastRequiredRole);
        }

        @Test
        @DisplayName("操作者不存在（userMapper 返回 null）时抛 ForbiddenException")
        void validateOwnershipOrAdmin_operatorNull_shouldThrow() {
            when(userMapper.selectById(999L)).thenReturn(null);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(999L, 1L, "借阅记录"));
            assertEquals(1, auditLogger.accessDeniedCount);
            assertEquals(999L, auditLogger.lastUserId);
            assertEquals("借阅记录", auditLogger.lastResource);
            assertEquals(Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN,
                    auditLogger.lastRequiredRole);
        }
    }
}
