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
import org.mockito.InjectMocks;
import org.mockito.Mock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * SecurityValidationUtils 单元测试
 *
 * <p>该组件是 Service 层消除重复权限检查的核心工具，被多个业务 Service 调用
 * （借阅、座位预约、补偿、积分等）。其行为直接影响权限边界：
 * 错误地放行会导致越权访问，错误地拒绝会导致合法用户无法操作。</p>
 *
 * <p>测试覆盖以下契约：
 * <ul>
 *   <li>validateUser：用户不存在 / 已禁用 / 正常 三态</li>
 *   <li>validateResourceOwnership：归属判定与审计日志</li>
 *   <li>validateRole / validateAnyRole：单角色与多角色匹配</li>
 *   <li>validateOwnershipOrAdmin：归属或管理员放行路径</li>
 * </ul>
 * </p>
 */
@DisplayName("SecurityValidationUtils 权限校验单元测试")
class SecurityValidationUtilsTest extends BaseTest {

    @Mock
    private UserMapper userMapper;

    @Mock
    private SecurityAuditLogger securityAuditLogger;

    @InjectMocks
    private SecurityValidationUtils securityValidationUtils;

    private User normalUser;
    private User disabledUser;
    private User adminUser;
    private User librarianUser;

    @BeforeEach
    void setUp() {
        normalUser = new User();
        normalUser.setId(100L);
        normalUser.setUsername("reader1");
        normalUser.setRole(Constants.Role.READER);
        normalUser.setStatus(Constants.UserStatus.NORMAL);

        disabledUser = new User();
        disabledUser.setId(200L);
        disabledUser.setUsername("banned");
        disabledUser.setRole(Constants.Role.READER);
        disabledUser.setStatus(Constants.UserStatus.DISABLED);

        adminUser = new User();
        adminUser.setId(300L);
        adminUser.setUsername("admin");
        adminUser.setRole(Constants.Role.ADMIN);
        adminUser.setStatus(Constants.UserStatus.NORMAL);

        librarianUser = new User();
        librarianUser.setId(400L);
        librarianUser.setUsername("librarian");
        librarianUser.setRole(Constants.Role.LIBRARIAN);
        librarianUser.setStatus(Constants.UserStatus.NORMAL);
    }

    // ==================== validateUser ====================
    @Nested
    @DisplayName("validateUser 用户存在性与状态校验")
    class ValidateUserTests {

        @Test
        @DisplayName("用户存在且状态正常应返回User实体")
        void validateUser_normal_shouldReturnUser() {
            when(userMapper.selectById(100L)).thenReturn(normalUser);

            User result = securityValidationUtils.validateUser(100L);

            assertSame(normalUser, result);
            verify(securityAuditLogger, never()).logAccessDenied(anyLong(), anyString(), anyString());
        }

        @Test
        @DisplayName("用户不存在应抛ResourceNotFoundException不记录审计日志")
        void validateUser_notExists_shouldThrowResourceNotFound() {
            when(userMapper.selectById(999L)).thenReturn(null);

            ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(999L));

            assertNotNull(ex.getMessage());
            verify(securityAuditLogger, never()).logAccessDenied(anyLong(), anyString(), anyString());
        }

        @Test
        @DisplayName("用户已禁用应抛ForbiddenException不记录审计日志")
        void validateUser_disabled_shouldThrowForbidden() {
            when(userMapper.selectById(200L)).thenReturn(disabledUser);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(200L));

            assertNotNull(ex.getMessage());
            verify(securityAuditLogger, never()).logAccessDenied(anyLong(), anyString(), anyString());
        }

        @Test
        @DisplayName("用户状态为null时应视为非禁用正常返回")
        void validateUser_nullStatus_shouldNotThrow() {
            // Constants.UserStatus.DISABLED.equals(null) 返回 false，因此 null 状态不应抛异常
            User nullStatusUser = new User();
            nullStatusUser.setId(500L);
            nullStatusUser.setUsername("nullstatus");
            nullStatusUser.setRole(Constants.Role.READER);
            nullStatusUser.setStatus(null);

            when(userMapper.selectById(500L)).thenReturn(nullStatusUser);

            User result = securityValidationUtils.validateUser(500L);
            assertSame(nullStatusUser, result);
        }
    }

    // ==================== validateResourceOwnership ====================
    @Nested
    @DisplayName("validateResourceOwnership 资源归属校验")
    class ValidateResourceOwnershipTests {

        @Test
        @DisplayName("操作者ID等于资源所属ID时应放行不记录审计日志")
        void sameOwner_shouldAllowWithoutAudit() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateResourceOwnership(100L, 100L, "borrow"));

            verify(securityAuditLogger, never()).logAccessDenied(anyLong(), anyString(), anyString());
        }

        @Test
        @DisplayName("操作者ID不等于资源所属ID时应抛ForbiddenException并记录审计日志")
        void differentOwner_shouldThrowAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(100L, 200L, "borrow"));

            assertNotNull(ex.getMessage());
            // 验证审计日志记录的 requiredRole 参数为 "OWNER"
            verify(securityAuditLogger, times(1)).logAccessDenied(eq(100L), eq("borrow"), eq("OWNER"));
        }

        @Test
        @DisplayName("审计日志中的resourceName应来自参数用于定位越权目标")
        void differentOwner_auditLogShouldUseProvidedResourceName() {
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "seat_reservation"));

            verify(securityAuditLogger).logAccessDenied(1L, "seat_reservation", "OWNER");
        }
    }

    // ==================== validateRole ====================
    @Nested
    @DisplayName("validateRole 单角色校验")
    class ValidateRoleTests {

        @Test
        @DisplayName("用户角色与所需角色匹配应放行不记录审计日志")
        void matchingRole_shouldAllow() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateRole(adminUser, Constants.Role.ADMIN));

            verify(securityAuditLogger, never()).logAccessDenied(anyLong(), anyString(), anyString());
        }

        @Test
        @DisplayName("用户角色与所需角色不匹配应抛ForbiddenException并记录审计日志")
        void mismatchedRole_shouldThrowAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(normalUser, Constants.Role.ADMIN));

            assertNotNull(ex.getMessage());
            verify(securityAuditLogger).logAccessDenied(eq(100L), eq("role_check"), eq(Constants.Role.ADMIN));
        }

        @Test
        @DisplayName("用户角色为null时与任何非null所需角色比较应抛ForbiddenException")
        void nullUserRole_shouldThrowForNonNullRequired() {
            User nullRoleUser = new User();
            nullRoleUser.setId(600L);
            nullRoleUser.setRole(null);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(nullRoleUser, Constants.Role.ADMIN));

            verify(securityAuditLogger).logAccessDenied(eq(600L), eq("role_check"), eq(Constants.Role.ADMIN));
        }
    }

    // ==================== validateAnyRole ====================
    @Nested
    @DisplayName("validateAnyRole 多角色任一匹配校验")
    class ValidateAnyRoleTests {

        @Test
        @DisplayName("用户角色匹配候选角色中的第一个应放行")
        void matchesFirstCandidate_shouldAllow() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(adminUser,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));

            verify(securityAuditLogger, never()).logAccessDenied(anyLong(), anyString(), anyString());
        }

        @Test
        @DisplayName("用户角色匹配候选角色中的最后一个应放行")
        void matchesLastCandidate_shouldAllow() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(librarianUser,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));

            verify(securityAuditLogger, never()).logAccessDenied(anyLong(), anyString(), anyString());
        }

        @Test
        @DisplayName("用户角色不匹配任何候选角色应抛ForbiddenException")
        void matchesNone_shouldThrow() {
            // 注意：与 validateRole 不同，validateAnyRole 仅写 SLF4J 日志，
            // 不调用 SecurityAuditLogger.logAccessDenied。本测试锁定该差异，
            // 避免后续重构时被静默改变（这是一个值得讨论的不一致点）。
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(normalUser,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));

            assertNotNull(ex.getMessage());
            verify(securityAuditLogger, never()).logAccessDenied(anyLong(), anyString(), anyString());
        }

        @Test
        @DisplayName("空候选角色数组时任何用户都应被拒绝")
        void emptyCandidates_shouldThrow() {
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(adminUser));

            // 当前实现：空候选数组不会调用审计 logger，仅 SLF4J log.warn
            verify(securityAuditLogger, never()).logAccessDenied(anyLong(), anyString(), anyString());
        }
    }

    // ==================== validateOwnershipOrAdmin ====================
    @Nested
    @DisplayName("validateOwnershipOrAdmin 归属或管理员放行")
    class ValidateOwnershipOrAdminTests {

        @Test
        @DisplayName("操作者ID等于资源所属ID应直接放行不查询DB不记录审计")
        void sameOwner_shouldAllowWithoutDbLookup() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(100L, 100L, "borrow"));

            verify(userMapper, never()).selectById(anyLong());
            verify(securityAuditLogger, never()).logAccessDenied(anyLong(), anyString(), anyString());
        }

        @Test
        @DisplayName("操作者为ADMIN应放行不记录审计")
        void adminOperator_shouldAllow() {
            when(userMapper.selectById(300L)).thenReturn(adminUser);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(300L, 100L, "borrow"));

            verify(userMapper).selectById(300L);
            verify(securityAuditLogger, never()).logAccessDenied(anyLong(), anyString(), anyString());
        }

        @Test
        @DisplayName("操作者为LIBRARIAN应放行不记录审计")
        void librarianOperator_shouldAllow() {
            when(userMapper.selectById(400L)).thenReturn(librarianUser);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(400L, 100L, "borrow"));

            verify(userMapper).selectById(400L);
            verify(securityAuditLogger, never()).logAccessDenied(anyLong(), anyString(), anyString());
        }

        @Test
        @DisplayName("操作者为普通读者且非资源所属应抛ForbiddenException并记录审计")
        void readerOperatorNotOwner_shouldThrowAndAudit() {
            when(userMapper.selectById(100L)).thenReturn(normalUser);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(100L, 200L, "borrow"));

            assertNotNull(ex.getMessage());
            // 审计日志的 requiredRole 参数格式为 "ADMIN/LIBRARIAN"
            verify(securityAuditLogger).logAccessDenied(eq(100L), eq("borrow"),
                    eq(Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN));
        }

        @Test
        @DisplayName("操作者用户不存在（selectById返回null）应抛ForbiddenException")
        void operatorNotFound_shouldThrowForbidden() {
            when(userMapper.selectById(999L)).thenReturn(null);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(999L, 200L, "borrow"));

            verify(securityAuditLogger).logAccessDenied(eq(999L), eq("borrow"),
                    eq(Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN));
        }

        @Test
        @DisplayName("审计日志中的resourceName应来自参数透传")
        void auditLogShouldUseProvidedResourceName() {
            when(userMapper.selectById(100L)).thenReturn(normalUser);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(100L, 200L, "compensation"));

            verify(securityAuditLogger).logAccessDenied(eq(100L), eq("compensation"),
                    eq(Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN));
        }
    }
}
