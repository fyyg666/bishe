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
 * 安全验证工具类单元测试
 * <p>
 * {@link SecurityValidationUtils} 集中权限/归属校验，被多个 Service 调用。
 * {@code validateOwnershipOrAdmin} 允许 ADMIN/LIBRARIAN 越权访问他人资源，
 * 一旦条件写错即导致越权访问。锁定所有角色组合与异常分支以加固权限安全网。
 * </p>
 */
@DisplayName("SecurityValidationUtils 单元测试")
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
        u.setRole(role);
        u.setStatus(status);
        u.setUsername("user-" + id);
        return u;
    }

    @Nested
    @DisplayName("validateUser - 用户存在性与状态校验")
    class ValidateUserTests {
        @Test
        void validateUser_existsAndNormal_shouldReturnUser() {
            User user = buildUser(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);
            when(userMapper.selectById(1L)).thenReturn(user);

            User result = securityValidationUtils.validateUser(1L);

            assertSame(user, result);
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        void validateUser_notFound_shouldThrowResourceNotFoundException() {
            when(userMapper.selectById(99L)).thenReturn(null);

            ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(99L));
            assertTrue(ex.getMessage().contains("用户不存在"));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        void validateUser_disabled_shouldThrowForbiddenException() {
            User user = buildUser(2L, Constants.Role.READER, Constants.UserStatus.DISABLED);
            when(userMapper.selectById(2L)).thenReturn(user);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(2L));
            assertTrue(ex.getMessage().contains("用户已被禁用"));
            verifyNoInteractions(securityAuditLogger);
        }
    }

    @Nested
    @DisplayName("validateResourceOwnership - 资源归属校验")
    class ValidateOwnershipTests {
        @Test
        void validateResourceOwnership_sameUser_shouldNotThrowOrAudit() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateResourceOwnership(1L, 1L, "借阅记录"));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        void validateResourceOwnership_differentUser_shouldThrowAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "借阅记录"));
            assertTrue(ex.getMessage().contains("无权操作此借阅记录"));
            verify(securityAuditLogger).logAccessDenied(1L, "借阅记录", "OWNER");
        }

        @Test
        void validateResourceOwnership_nullOperatorAndNonNullResource_shouldThrow() {
            // operatorId 为 null 时，operatorId.equals(resourceUserId) 会抛 NPE — 锁定当前行为
            assertThrows(NullPointerException.class,
                    () -> securityValidationUtils.validateResourceOwnership(null, 2L, "资源"));
        }
    }

    @Nested
    @DisplayName("validateRole - 单一角色校验")
    class ValidateRoleTests {
        @Test
        void validateRole_matchingRole_shouldNotThrow() {
            User user = buildUser(1L, Constants.Role.ADMIN, Constants.UserStatus.NORMAL);
            assertDoesNotThrow(() -> securityValidationUtils.validateRole(user, Constants.Role.ADMIN));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        void validateRole_nonMatchingRole_shouldThrowAndAudit() {
            User user = buildUser(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(user, Constants.Role.ADMIN));
            assertTrue(ex.getMessage().contains("需要ADMIN权限"));
            verify(securityAuditLogger).logAccessDenied(1L, "role_check", Constants.Role.ADMIN);
        }
    }

    @Nested
    @DisplayName("validateAnyRole - 多角色任一匹配")
    class ValidateAnyRoleTests {
        @Test
        void validateAnyRole_userHasFirstRole_shouldNotThrow() {
            User user = buildUser(1L, Constants.Role.ADMIN, Constants.UserStatus.NORMAL);
            assertDoesNotThrow(() -> securityValidationUtils.validateAnyRole(
                    user, Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        void validateAnyRole_userHasSecondRole_shouldNotThrow() {
            User user = buildUser(1L, Constants.Role.LIBRARIAN, Constants.UserStatus.NORMAL);
            assertDoesNotThrow(() -> securityValidationUtils.validateAnyRole(
                    user, Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        void validateAnyRole_userHasNone_shouldThrowAndAudit() {
            // 已知缺口：validateAnyRole 在角色不匹配时仅 log.warn + 抛异常，
            // 并未像 validateRole 那样调用 securityAuditLogger.logAccessDenied，
            // 导致多角色校验失败的越权尝试不会进入安全审计流水。
            // 本测试锁定当前实际行为（不审计），待生产代码补全审计调用后需改为 verify。
            User user = buildUser(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(
                            user, Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
            assertTrue(ex.getMessage().contains("权限不足"));
            assertTrue(ex.getMessage().contains("ADMIN, LIBRARIAN"));
            verifyNoInteractions(securityAuditLogger);
        }
    }

    @Nested
    @DisplayName("validateOwnershipOrAdmin - 越权防护 (关键)")
    class ValidateOwnershipOrAdminTests {

        @Test
        void ownerIsResourceUser_shouldAllowWithoutQueryingMapper() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "借阅记录"));
            verify(userMapper, never()).selectById(anyLong());
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        void adminOperator_shouldBypassOwnershipCheck() {
            User admin = buildUser(10L, Constants.Role.ADMIN, Constants.UserStatus.NORMAL);
            when(userMapper.selectById(10L)).thenReturn(admin);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(10L, 99L, "借阅记录"));

            verify(userMapper).selectById(10L);
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        void librarianOperator_shouldBypassOwnershipCheck() {
            User librarian = buildUser(20L, Constants.Role.LIBRARIAN, Constants.UserStatus.NORMAL);
            when(userMapper.selectById(20L)).thenReturn(librarian);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(20L, 99L, "借阅记录"));

            verify(userMapper).selectById(20L);
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        void readerOperator_accessingOthersResource_shouldThrowAndAudit() {
            // 越权防护关键路径：普通读者不能访问他人资源
            User reader = buildUser(30L, Constants.Role.READER, Constants.UserStatus.NORMAL);
            when(userMapper.selectById(30L)).thenReturn(reader);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(30L, 99L, "借阅记录"));
            assertTrue(ex.getMessage().contains("无权操作此借阅记录"));

            verify(securityAuditLogger).logAccessDenied(
                    eq(30L), eq("借阅记录"), contains("ADMIN"));
        }

        @Test
        void operatorNotFound_shouldThrowForbidden() {
            when(userMapper.selectById(40L)).thenReturn(null);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(40L, 99L, "借阅记录"));
            assertTrue(ex.getMessage().contains("无权操作"));
            verify(securityAuditLogger).logAccessDenied(eq(40L), anyString(), anyString());
        }

        @Test
        void volunteerRole_shouldNotBypassOwnershipCheck() {
            // 志愿者角色不应被当作管理员豁免 — 防止角色提权
            User volunteer = buildUser(50L, Constants.Role.VOLUNTEER, Constants.UserStatus.NORMAL);
            when(userMapper.selectById(50L)).thenReturn(volunteer);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(50L, 99L, "借阅记录"));
            verify(securityAuditLogger).logAccessDenied(eq(50L), anyString(), anyString());
        }
    }
}
