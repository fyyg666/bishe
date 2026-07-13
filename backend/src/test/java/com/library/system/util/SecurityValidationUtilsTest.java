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
 * SecurityValidationUtils 权限验证工具的单元测试。
 * <p>
 * 该工具被多个Service层共享调用,承担权限校验的核心职责;
 * 一旦回归将直接导致越权风险,因此需要锁定其所有分支行为。
 * </p>
 * <p>
 * 注意:在Java 25上Mockito无法mock SecurityAuditLogger(具体类),
 * 因此使用TestableSecurityAuditLogger子类记录审计调用,避免使用@Mock。
 * UserMapper为接口,Mockito可以正常mock。
 * </p>
 */
@DisplayName("SecurityValidationUtils 权限验证工具测试")
class SecurityValidationUtilsTest extends BaseTest {

    @Mock
    private UserMapper userMapper;

    /** 可记录调用次数的SecurityAuditLogger子类,替代Mockito mock */
    private TestableSecurityAuditLogger auditLogger;

    private SecurityValidationUtils securityValidationUtils;

    private User activeReader;
    private User disabledUser;
    private User adminUser;
    private User librarianUser;

    @BeforeEach
    void setUp() {
        auditLogger = new TestableSecurityAuditLogger();
        securityValidationUtils = new SecurityValidationUtils(userMapper, auditLogger);

        activeReader = new User();
        activeReader.setId(1L);
        activeReader.setUsername("reader01");
        activeReader.setRole(Constants.Role.READER);
        activeReader.setStatus(Constants.UserStatus.NORMAL);

        disabledUser = new User();
        disabledUser.setId(2L);
        disabledUser.setUsername("disabled");
        disabledUser.setRole(Constants.Role.READER);
        disabledUser.setStatus(Constants.UserStatus.DISABLED);

        adminUser = new User();
        adminUser.setId(10L);
        adminUser.setUsername("admin");
        adminUser.setRole(Constants.Role.ADMIN);
        adminUser.setStatus(Constants.UserStatus.NORMAL);

        librarianUser = new User();
        librarianUser.setId(11L);
        librarianUser.setUsername("librarian");
        librarianUser.setRole(Constants.Role.LIBRARIAN);
        librarianUser.setStatus(Constants.UserStatus.NORMAL);
    }

    /** 记录logAccessDenied调用的SecurityAuditLogger子类 */
    private static class TestableSecurityAuditLogger extends SecurityAuditLogger {
        int accessDeniedCount = 0;
        Long lastUserId = null;
        String lastResource = null;
        String lastRequiredRole = null;

        @Override
        public void logAccessDenied(Long userId, String resource, String requiredRole) {
            accessDeniedCount++;
            lastUserId = userId;
            lastResource = resource;
            lastRequiredRole = requiredRole;
        }
    }

    @Nested
    @DisplayName("validateUser 验证用户存在且启用")
    class ValidateUserTests {

        @Test
        @DisplayName("用户存在且正常 - 返回用户实体")
        void validateUser_normal_returnsUser() {
            when(userMapper.selectById(1L)).thenReturn(activeReader);
            User result = securityValidationUtils.validateUser(1L);
            assertSame(activeReader, result);
            assertEquals(0, auditLogger.accessDeniedCount);
        }

        @Test
        @DisplayName("用户不存在 - 抛ResourceNotFoundException")
        void validateUser_notFound_throws() {
            when(userMapper.selectById(999L)).thenReturn(null);
            ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(999L));
            assertTrue(ex.getMessage().contains("用户不存在"));
        }

        @Test
        @DisplayName("用户被禁用 - 抛ForbiddenException")
        void validateUser_disabled_throws() {
            when(userMapper.selectById(2L)).thenReturn(disabledUser);
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(2L));
            assertTrue(ex.getMessage().contains("禁用"));
        }
    }

    @Nested
    @DisplayName("validateResourceOwnership 资源归属验证")
    class ValidateResourceOwnershipTests {

        @Test
        @DisplayName("操作者拥有资源 - 通过且不记录审计")
        void sameUser_passes() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateResourceOwnership(1L, 1L, "公告"));
            assertEquals(0, auditLogger.accessDeniedCount);
        }

        @Test
        @DisplayName("操作者非资源所有者 - 抛异常并记录审计")
        void differentUser_throwsAndLogs() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "公告"));
            assertTrue(ex.getMessage().contains("公告"));
            assertEquals(1, auditLogger.accessDeniedCount);
            assertEquals(1L, auditLogger.lastUserId);
            assertEquals("公告", auditLogger.lastResource);
            assertEquals("OWNER", auditLogger.lastRequiredRole);
        }

        @Test
        @DisplayName("资源所有者为null - 抛异常(避免权限提升)")
        void resourceUserIdNull_throws() {
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, null, "公告"));
            assertEquals(1, auditLogger.accessDeniedCount);
            assertEquals(1L, auditLogger.lastUserId);
        }
    }

    @Nested
    @DisplayName("validateRole 角色验证")
    class ValidateRoleTests {

        @Test
        @DisplayName("角色匹配 - 通过")
        void match_passes() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateRole(activeReader, Constants.Role.READER));
            assertEquals(0, auditLogger.accessDeniedCount);
        }

        @Test
        @DisplayName("角色不匹配 - 抛异常并记录审计")
        void mismatch_throwsAndLogs() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(activeReader, Constants.Role.ADMIN));
            assertTrue(ex.getMessage().contains(Constants.Role.ADMIN));
            assertEquals(1, auditLogger.accessDeniedCount);
            assertEquals(1L, auditLogger.lastUserId);
            assertEquals("role_check", auditLogger.lastResource);
            assertEquals(Constants.Role.ADMIN, auditLogger.lastRequiredRole);
        }

        @Test
        @DisplayName("用户角色为null - 抛异常避免空指针导致放行")
        void nullUserRole_throws() {
            activeReader.setRole(null);
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(activeReader, Constants.Role.ADMIN));
            assertEquals(1, auditLogger.accessDeniedCount);
        }
    }

    @Nested
    @DisplayName("validateAnyRole 多角色验证")
    class ValidateAnyRoleTests {

        @Test
        @DisplayName("匹配其中任一角色 - 通过")
        void matchOne_passes() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(adminUser,
                            Constants.Role.READER, Constants.Role.ADMIN));
            assertEquals(0, auditLogger.accessDeniedCount);
        }

        @Test
        @DisplayName("匹配第二个角色 - 通过")
        void matchSecond_passes() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(librarianUser,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
            assertEquals(0, auditLogger.accessDeniedCount);
        }

        @Test
        @DisplayName("均不匹配 - 抛异常(注意:validateAnyRole未调用审计日志,与其他validate*方法不一致)")
        void noMatch_throwsWithoutAuditLog() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(activeReader,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
            assertTrue(ex.getMessage().contains(Constants.Role.ADMIN));
            // 注意: 当前实现 validateAnyRole 在失败路径仅 log.warn + throw,
            // 未调用 securityAuditLogger.logAccessDenied,与 validateRole/validateResourceOwnership/
            // validateOwnershipOrAdmin 不一致 —— 这可能是生产代码遗漏,但测试锁定当前实际行为。
            // 若未来修复此不一致(在throw前补 logAccessDenied 调用),需将本断言改为 assertEquals(1, ...)。
            assertEquals(0, auditLogger.accessDeniedCount);
        }

        @Test
        @DisplayName("空角色数组 - 抛异常(同样不调用审计日志)")
        void emptyRoles_throwsWithoutAuditLog() {
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(activeReader));
            // 同 noMatch_throwsWithoutAuditLog: 当前实现不记录审计日志
            assertEquals(0, auditLogger.accessDeniedCount);
        }
    }

    @Nested
    @DisplayName("validateOwnershipOrAdmin 归属或管理员验证")
    class ValidateOwnershipOrAdminTests {

        @Test
        @DisplayName("资源所有者 - 通过且不查DB")
        void owner_passes() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "通知"));
            verifyNoInteractions(userMapper);
            assertEquals(0, auditLogger.accessDeniedCount);
        }

        @Test
        @DisplayName("管理员 - 通过")
        void admin_passes() {
            when(userMapper.selectById(10L)).thenReturn(adminUser);
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(10L, 1L, "通知"));
            assertEquals(0, auditLogger.accessDeniedCount);
        }

        @Test
        @DisplayName("图书管理员 - 通过")
        void librarian_passes() {
            when(userMapper.selectById(11L)).thenReturn(librarianUser);
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(11L, 1L, "通知"));
            assertEquals(0, auditLogger.accessDeniedCount);
        }

        @Test
        @DisplayName("普通读者操作他人资源 - 抛异常并记录审计")
        void readerOther_throwsAndLogs() {
            when(userMapper.selectById(1L)).thenReturn(activeReader);
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(1L, 2L, "通知"));
            assertTrue(ex.getMessage().contains("通知"));
            assertEquals(1, auditLogger.accessDeniedCount);
            assertEquals(1L, auditLogger.lastUserId);
            assertEquals("通知", auditLogger.lastResource);
            assertEquals(Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN,
                    auditLogger.lastRequiredRole);
        }

        @Test
        @DisplayName("操作者不存在 - 抛异常避免权限提升")
        void operatorNotFound_throws() {
            when(userMapper.selectById(99L)).thenReturn(null);
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(99L, 2L, "通知"));
            assertEquals(1, auditLogger.accessDeniedCount);
            assertEquals(99L, auditLogger.lastUserId);
        }

        @Test
        @DisplayName("志愿者角色操作他人资源 - 抛异常(志愿者不享有管理员特权)")
        void volunteerOther_throws() {
            User volunteer = new User();
            volunteer.setId(20L);
            volunteer.setUsername("volunteer");
            volunteer.setRole(Constants.Role.VOLUNTEER);
            volunteer.setStatus(Constants.UserStatus.NORMAL);
            when(userMapper.selectById(20L)).thenReturn(volunteer);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(20L, 1L, "通知"));
            assertEquals(1, auditLogger.accessDeniedCount);
        }
    }
}
