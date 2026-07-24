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

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * SecurityValidationUtils 单元测试。
 *
 * <p>覆盖动机：SecurityValidationUtils 封装了所有 Service 层共用的权限校验逻辑（用户存在性、归属权、角色、管理员兜底），
 * 被多个业务模块依赖。一旦校验逻辑退化（例如 DISABLED 判断失效、ADMIN 兜底失效）将直接导致越权访问。
 * 该类原本无任何直接单元测试覆盖。</p>
 *
 * <p>实现说明：UserMapper 是接口，可用 Mockito 正常 mock。SecurityAuditLogger 是具体类，
 * 在 JDK 25 + Mockito inline mockmaker 环境下无法 mock，故使用可验证调用的子类桩件替代。</p>
 */
@DisplayName("SecurityValidationUtils 单元测试")
class SecurityValidationUtilsTest extends BaseTest {

    /**
     * 可记录调用的 SecurityAuditLogger 桩件。
     * 仅重写 SecurityValidationUtils 实际依赖的 logAccessDenied 方法。
     */
    static class RecordingSecurityAuditLogger extends SecurityAuditLogger {
        final List<String> accessDeniedCalls = new ArrayList<>();

        @Override
        public void logAccessDenied(Long userId, String resource, String requiredRole) {
            accessDeniedCalls.add(userId + "|" + resource + "|" + requiredRole);
        }
    }

    @Mock
    private UserMapper userMapper;

    private RecordingSecurityAuditLogger securityAuditLogger;

    private SecurityValidationUtils securityValidationUtils;

    private User activeUser;
    private User disabledUser;
    private User adminUser;
    private User librarianUser;
    private User readerUser;

    @BeforeEach
    void setUp() {
        securityAuditLogger = new RecordingSecurityAuditLogger();
        securityValidationUtils = new SecurityValidationUtils(userMapper, securityAuditLogger);

        activeUser = new User();
        activeUser.setId(1L);
        activeUser.setUsername("alice");
        activeUser.setRole(Constants.Role.READER);
        activeUser.setStatus(Constants.UserStatus.NORMAL);

        disabledUser = new User();
        disabledUser.setId(2L);
        disabledUser.setUsername("bob");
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

        readerUser = new User();
        readerUser.setId(20L);
        readerUser.setUsername("carol");
        readerUser.setRole(Constants.Role.READER);
        readerUser.setStatus(Constants.UserStatus.NORMAL);
    }

    private void assertNoAuditLog() {
        assertTrue(securityAuditLogger.accessDeniedCalls.isEmpty(),
                "不应记录审计日志，但记录了: " + securityAuditLogger.accessDeniedCalls);
    }

    private void assertAuditLogged(Long expectedUserId, String expectedResource, String expectedRole) {
        assertEquals(1, securityAuditLogger.accessDeniedCalls.size(),
                "应记录1次审计日志，实际: " + securityAuditLogger.accessDeniedCalls);
        assertEquals(expectedUserId + "|" + expectedResource + "|" + expectedRole,
                securityAuditLogger.accessDeniedCalls.get(0));
    }

    @Nested
    @DisplayName("validateUser 验证用户存在且未禁用")
    class ValidateUserTests {

        @Test
        @DisplayName("用户存在且状态正常应返回 User 实体")
        void validateUser_active_shouldReturnUser() {
            when(userMapper.selectById(1L)).thenReturn(activeUser);

            User result = securityValidationUtils.validateUser(1L);

            assertSame(activeUser, result);
            assertNoAuditLog();
        }

        @Test
        @DisplayName("用户不存在应抛 ResourceNotFoundException")
        void validateUser_notExist_shouldThrowResourceNotFound() {
            when(userMapper.selectById(999L)).thenReturn(null);

            assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(999L));
        }

        @Test
        @DisplayName("用户已禁用应抛 ForbiddenException")
        void validateUser_disabled_shouldThrowForbidden() {
            when(userMapper.selectById(2L)).thenReturn(disabledUser);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(2L));
        }

        @Test
        @DisplayName("LOCKED 状态用户不应被视作禁用，应正常返回")
        void validateUser_locked_shouldReturnUser() {
            // 边界：仅 DISABLED 触发拒绝，LOCKED 不应被误判
            User lockedUser = new User();
            lockedUser.setId(3L);
            lockedUser.setUsername("locked");
            lockedUser.setRole(Constants.Role.READER);
            lockedUser.setStatus(Constants.UserStatus.LOCKED);
            when(userMapper.selectById(3L)).thenReturn(lockedUser);

            User result = securityValidationUtils.validateUser(3L);

            assertSame(lockedUser, result);
        }
    }

    @Nested
    @DisplayName("validateResourceOwnership 验证资源归属")
    class ValidateOwnershipTests {

        @Test
        @DisplayName("操作者即资源所有者应直接放行")
        void validateResourceOwnership_sameOwner_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateResourceOwnership(1L, 1L, "通知"));

            assertNoAuditLog();
        }

        @Test
        @DisplayName("操作者非资源所有者应抛 ForbiddenException 并记录审计日志")
        void validateResourceOwnership_differentOwner_shouldThrowAndAudit() {
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "通知"));

            assertAuditLogged(1L, "通知", "OWNER");
        }

        @Test
        @DisplayName("resourceUserId 为 null 时不应抛 NPE，应触发越权路径")
        void validateResourceOwnership_nullResourceUserId_shouldThrowForbidden() {
            // operatorId.equals(null) → false，进入越权分支
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, null, "通知"));

            assertAuditLogged(1L, "通知", "OWNER");
        }
    }

    @Nested
    @DisplayName("validateRole 验证单一角色")
    class ValidateRoleTests {

        @Test
        @DisplayName("角色匹配应直接放行")
        void validateRole_matched_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateRole(adminUser, Constants.Role.ADMIN));
        }

        @Test
        @DisplayName("角色不匹配应抛 ForbiddenException 并审计")
        void validateRole_mismatched_shouldThrowAndAudit() {
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(readerUser, Constants.Role.ADMIN));

            assertAuditLogged(20L, "role_check", Constants.Role.ADMIN);
        }
    }

    @Nested
    @DisplayName("validateAnyRole 验证多角色之一")
    class ValidateAnyRoleTests {

        @Test
        @DisplayName("匹配其中任一角色应放行")
        void validateAnyRole_matchedOne_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(librarianUser,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
        }

        @Test
        @DisplayName("全部角色均不匹配应抛 ForbiddenException")
        void validateAnyRole_noneMatched_shouldThrow() {
            // 注意：validateAnyRole 仅使用 SLF4J log.warn，不调用 securityAuditLogger.logAccessDenied
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(readerUser,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));

            assertTrue(ex.getMessage().contains(Constants.Role.ADMIN));
            assertTrue(ex.getMessage().contains(Constants.Role.LIBRARIAN));
            assertNoAuditLog();
        }

        @Test
        @DisplayName("空角色数组应抛 ForbiddenException")
        void validateAnyRole_emptyRoles_shouldThrow() {
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(readerUser));
        }
    }

    @Nested
    @DisplayName("validateOwnershipOrAdmin 验证归属或管理员兜底")
    class ValidateOwnershipOrAdminTests {

        @Test
        @DisplayName("操作者即所有者应直接放行，不查询用户表")
        void validateOwnershipOrAdmin_owner_shouldPassWithoutDbQuery() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "读者记录"));

            verify(userMapper, never()).selectById(anyLong());
            assertNoAuditLog();
        }

        @Test
        @DisplayName("非所有者但为 ADMIN 应放行")
        void validateOwnershipOrAdmin_admin_shouldPass() {
            when(userMapper.selectById(10L)).thenReturn(adminUser);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(10L, 1L, "读者记录"));

            verify(userMapper).selectById(10L);
        }

        @Test
        @DisplayName("非所有者但为 LIBRARIAN 应放行")
        void validateOwnershipOrAdmin_librarian_shouldPass() {
            when(userMapper.selectById(11L)).thenReturn(librarianUser);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(11L, 1L, "读者记录"));
        }

        @Test
        @DisplayName("非所有者且为普通读者应抛 ForbiddenException 并审计")
        void validateOwnershipOrAdmin_reader_shouldThrow() {
            when(userMapper.selectById(20L)).thenReturn(readerUser);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(20L, 1L, "读者记录"));

            assertAuditLogged(20L, "读者记录",
                    Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN);
        }

        @Test
        @DisplayName("非所有者且操作者不存在应抛 ForbiddenException（不抛 NPE）")
        void validateOwnershipOrAdmin_operatorNotExist_shouldThrow() {
            when(userMapper.selectById(999L)).thenReturn(null);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(999L, 1L, "读者记录"));

            assertAuditLogged(999L, "读者记录",
                    Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN);
        }
    }
}
