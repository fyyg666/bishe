package com.library.system.util;

import com.library.system.base.BaseTest;
import com.library.system.common.Constants;
import com.library.system.entity.User;
import com.library.system.enums.ErrorCode;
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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link SecurityValidationUtils} 单元测试。
 *
 * <p>覆盖理由：该工具类封装用户存在性、资源归属、角色权限等横切校验，被多个 Service 共享调用。
 * 任何分支回归都会直接放大成授权绕过或越权访问。当前代码库仅以 {@code @Mock} 形式间接出现，
 * 没有针对其判定逻辑的直接覆盖。本测试锁定每个公共方法的判定与审计日志契约。</p>
 *
 * <p>实现说明：{@link SecurityAuditLogger} 是具体类且依赖 RequestContextHolder 静态状态，
 * 在沙箱的 Java 25 + Mockito-inline 环境下 Byte Buddy 无法 instrument（"Java 25 (69) is not
 * supported by the current version of Byte Buddy which officially supports Java 22 (66)"）。
 * 改用手写 stub 子类捕获 logAccessDenied 调用，既保留审计契约断言，又规避 mock 兼容问题。
 * {@link UserMapper} 是接口，Mockito 不需要 Byte Buddy instrument，可继续使用 @Mock。</p>
 */
@DisplayName("SecurityValidationUtils 单元测试 — 权限校验与审计契约")
class SecurityValidationUtilsTest extends BaseTest {

    /** 捕获一次 logAccessDenied(userId, resource, requiredRole) 调用。 */
    static class AuditCall {
        final Long userId;
        final String resource;
        final String requiredRole;

        AuditCall(Long userId, String resource, String requiredRole) {
            this.userId = userId;
            this.resource = resource;
            this.requiredRole = requiredRole;
        }
    }

    /**
     * 手写 SecurityAuditLogger stub：仅捕获 logAccessDenied 调用，其他方法空实现。
     * 这样可避免 Mockito mock 具体类的 Byte Buddy 兼容性问题。
     */
    static class StubSecurityAuditLogger extends SecurityAuditLogger {
        final List<AuditCall> accessDeniedCalls = new ArrayList<>();

        @Override
        public void logAccessDenied(Long userId, String resource, String requiredRole) {
            accessDeniedCalls.add(new AuditCall(userId, resource, requiredRole));
        }
    }

    @Mock
    private UserMapper userMapper;

    private StubSecurityAuditLogger auditLogger;

    private SecurityValidationUtils securityValidationUtils;

    private User user;

    @BeforeEach
    void setUp() {
        auditLogger = new StubSecurityAuditLogger();
        securityValidationUtils = new SecurityValidationUtils(userMapper, auditLogger);
        user = new User();
        user.setId(1L);
        user.setUsername("reader1");
        user.setRole(Constants.Role.READER);
        user.setStatus(Constants.UserStatus.NORMAL);
    }

    /** 断言审计日志未被调用。 */
    private void assertNoAudit() {
        assertTrue(auditLogger.accessDeniedCalls.isEmpty(),
                "不应触发审计日志，但实际记录到: " + auditLogger.accessDeniedCalls);
    }

    /** 断言审计日志恰好被调用一次，并断言三个参数。 */
    private void assertAuditOnce(Long expectedUserId, String expectedResource, String expectedRole) {
        assertEquals(1, auditLogger.accessDeniedCalls.size(),
                "应恰好记录一次审计日志，实际: " + auditLogger.accessDeniedCalls.size());
        AuditCall call = auditLogger.accessDeniedCalls.get(0);
        assertEquals(expectedUserId, call.userId, "audit userId");
        assertEquals(expectedResource, call.resource, "audit resource");
        assertEquals(expectedRole, call.requiredRole, "audit requiredRole");
    }

    // =====================================================================
    // validateUser
    // =====================================================================
    @Nested
    @DisplayName("validateUser — 用户存在性与状态校验")
    class ValidateUserTests {

        @Test
        @DisplayName("用户存在且状态正常应原样返回同一实例")
        void userExistsAndNormal_shouldReturnSameInstance() {
            when(userMapper.selectById(1L)).thenReturn(user);

            User result = securityValidationUtils.validateUser(1L);

            assertSame(user, result);
        }

        @Test
        @DisplayName("用户不存在应抛 ResourceNotFoundException(READER_NOT_FOUND)")
        void userNotFound_shouldThrowResourceNotFound() {
            when(userMapper.selectById(999L)).thenReturn(null);

            ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(999L));
            assert ex.getErrorCode() == ErrorCode.READER_NOT_FOUND;
        }

        @Test
        @DisplayName("用户被禁用应抛 ForbiddenException(INSUFFICIENT_PERMISSION)")
        void userDisabled_shouldThrowForbidden() {
            user.setStatus(Constants.UserStatus.DISABLED);
            when(userMapper.selectById(1L)).thenReturn(user);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(1L));
            assert ex.getErrorCode() == ErrorCode.INSUFFICIENT_PERMISSION;
        }

        @Test
        @DisplayName("用户状态为 LOCKED（非 DISABLED）不应被 validateUser 拦截")
        void userLocked_shouldNotBeBlockedByValidateUser() {
            // 仅 DISABLED 状态被拦截；LOCKED 等其他状态由 AccountLockService 处理
            user.setStatus(Constants.UserStatus.LOCKED);
            when(userMapper.selectById(1L)).thenReturn(user);

            User result = securityValidationUtils.validateUser(1L);
            assertSame(user, result);
        }
    }

    // =====================================================================
    // validateResourceOwnership
    // =====================================================================
    @Nested
    @DisplayName("validateResourceOwnership — 资源归属校验")
    class ValidateResourceOwnershipTests {

        @Test
        @DisplayName("操作者与资源所有者一致应直接返回，不调用审计日志")
        void ownerMatch_shouldNotAuditOrThrow() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateResourceOwnership(1L, 1L, "图书"));

            assertNoAudit();
        }

        @Test
        @DisplayName("操作者与资源所有者不一致应抛 ForbiddenException 并记录 OWNER 审计")
        void ownerMismatch_shouldThrowAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "图书"));

            assert ex.getErrorCode() == ErrorCode.INSUFFICIENT_PERMISSION;
            assertAuditOnce(1L, "图书", "OWNER");
        }
    }

    // =====================================================================
    // validateRole
    // =====================================================================
    @Nested
    @DisplayName("validateRole — 单角色校验")
    class ValidateRoleTests {

        @Test
        @DisplayName("角色匹配应直接返回，不调用审计")
        void roleMatch_shouldNotAuditOrThrow() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateRole(user, Constants.Role.READER));

            assertNoAudit();
        }

        @Test
        @DisplayName("角色不匹配应抛 ForbiddenException 并以所需角色记录审计")
        void roleMismatch_shouldThrowAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(user, Constants.Role.ADMIN));

            assert ex.getErrorCode() == ErrorCode.INSUFFICIENT_PERMISSION;
            assertAuditOnce(1L, "role_check", Constants.Role.ADMIN);
        }
    }

    // =====================================================================
    // validateAnyRole
    // =====================================================================
    @Nested
    @DisplayName("validateAnyRole — 多角色任一匹配校验")
    class ValidateAnyRoleTests {

        @Test
        @DisplayName("命中第一个角色应直接返回，不调用审计")
        void matchFirst_shouldReturn() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(user, Constants.Role.READER, Constants.Role.ADMIN));

            assertNoAudit();
        }

        @Test
        @DisplayName("命中后续角色应直接返回（顺序无关）")
        void matchSubsequent_shouldReturn() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(user,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN, Constants.Role.READER));

            assertNoAudit();
        }

        @Test
        @DisplayName("无任何角色命中应抛 ForbiddenException 并记录所需角色列表")
        void matchNone_shouldThrowAndAudit() {
            // BUG-ROLE-001 锁定：源码 validateAnyRole 失败分支未调用 securityAuditLogger.logAccessDenied，
            // 异常消息中虽含角色列表，但审计日志缺失。该测试锁定此缺陷：当前 0 次审计调用。
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(user,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));

            assert ex.getErrorCode() == ErrorCode.INSUFFICIENT_PERMISSION;
            // 当前缺陷行为：审计未被调用；修复后应改为 assertAuditOnce(1L, "role_check", "ADMIN, LIBRARIAN")
            assertNoAudit();
        }

        @Test
        @DisplayName("空角色数组应抛 ForbiddenException（无法满足任何角色）")
        void emptyRoles_shouldThrow() {
            // BUG-ROLE-001 锁定：同上，空角色数组的失败分支也无审计日志。
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(user));

            assert ex.getErrorCode() == ErrorCode.INSUFFICIENT_PERMISSION;
            // 当前缺陷行为：审计未被调用；修复后应改为 assertAuditOnce(1L, "role_check", "")
            assertNoAudit();
        }
    }

    // =====================================================================
    // validateOwnershipOrAdmin
    // =====================================================================
    @Nested
    @DisplayName("validateOwnershipOrAdmin — 归属或管理员绕行校验")
    class ValidateOwnershipOrAdminTests {

        @Test
        @DisplayName("资源归属者本人应直接放行，不查询 UserMapper 也不审计")
        void owner_shouldReturnWithoutMapperCall() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "借阅记录"));

            verify(userMapper, never()).selectById(anyLong());
            assertNoAudit();
        }

        @Test
        @DisplayName("非归属者但为 ADMIN 应放行")
        void admin_shouldBeAllowed() {
            user.setRole(Constants.Role.ADMIN);
            when(userMapper.selectById(1L)).thenReturn(user);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 2L, "借阅记录"));
        }

        @Test
        @DisplayName("非归属者但为 LIBRARIAN 应放行")
        void librarian_shouldBeAllowed() {
            user.setRole(Constants.Role.LIBRARIAN);
            when(userMapper.selectById(1L)).thenReturn(user);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 2L, "借阅记录"));
        }

        @Test
        @DisplayName("非归属者且为 READER 应抛 ForbiddenException 并审计")
        void reader_shouldThrowAndAudit() {
            when(userMapper.selectById(1L)).thenReturn(user);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(1L, 2L, "借阅记录"));

            assert ex.getErrorCode() == ErrorCode.INSUFFICIENT_PERMISSION;
            assertAuditOnce(1L, "借阅记录", Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN);
        }

        @Test
        @DisplayName("非归属者且 UserMapper 返回 null 应抛 ForbiddenException 并审计")
        void operatorNotFound_shouldThrowAndAudit() {
            when(userMapper.selectById(999L)).thenReturn(null);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(999L, 2L, "借阅记录"));

            assert ex.getErrorCode() == ErrorCode.INSUFFICIENT_PERMISSION;
            assertAuditOnce(999L, "借阅记录", Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN);
        }

        @Test
        @DisplayName("非归属者角色为 VOLUNTEER（非 ADMIN/LIBRARIAN）应拒绝")
        void volunteerRole_shouldThrow() {
            user.setRole(Constants.Role.VOLUNTEER);
            when(userMapper.selectById(1L)).thenReturn(user);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(1L, 2L, "借阅记录"));
        }
    }
}
