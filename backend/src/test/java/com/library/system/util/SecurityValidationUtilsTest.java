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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * SecurityValidationUtils 单元测试
 * <p>
 * 这是供各 Service 复用的共享鉴权工具：validateUser / validateResourceOwnership /
 * validateRole / validateAnyRole / validateOwnershipOrAdmin。一个被反转的 .equals()
 * 或漏掉的分支即等同于水平/垂直越权。此前零覆盖（仅作为依赖被间接调用）。
 * 本测试覆盖每个方法的“通过”与“拒绝”分支，并校验拒绝路径会触发安全审计日志。
 */
@DisplayName("SecurityValidationUtils 单元测试")
class SecurityValidationUtilsTest extends BaseTest {

    @Mock
    private UserMapper userMapper;

    @Mock
    private SecurityAuditLogger securityAuditLogger;

    @InjectMocks
    private SecurityValidationUtils securityValidationUtils;

    private User user(Long id, String role, String status) {
        User u = new User();
        u.setId(id);
        u.setRole(role);
        u.setStatus(status);
        u.setUsername("u" + id);
        return u;
    }

    @Nested
    @DisplayName("validateUser")
    class ValidateUserTests {

        @Test
        @DisplayName("用户存在且状态正常时应返回该用户")
        void normalUser_shouldReturn() {
            when(userMapper.selectById(1L)).thenReturn(user(1L, Constants.Role.READER, Constants.UserStatus.NORMAL));
            User result = securityValidationUtils.validateUser(1L);
            assertEquals(1L, result.getId());
        }

        @Test
        @DisplayName("用户不存在时应抛 ResourceNotFoundException")
        void userNotFound_shouldThrow() {
            when(userMapper.selectById(2L)).thenReturn(null);
            ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(2L));
            assertEquals(ErrorCode.READER_NOT_FOUND, ex.getErrorCode());
        }

        @Test
        @DisplayName("用户被禁用时应抛 ForbiddenException")
        void disabledUser_shouldThrow() {
            when(userMapper.selectById(3L)).thenReturn(user(3L, Constants.Role.READER, Constants.UserStatus.DISABLED));
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(3L));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
        }
    }

    @Nested
    @DisplayName("validateResourceOwnership")
    class ValidateOwnershipTests {

        @Test
        @DisplayName("操作者与资源属主一致时应放行，不记审计日志")
        void owner_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateResourceOwnership(1L, 1L, "公告"));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("操作者与资源属主不一致时应抛 ForbiddenException 并记审计日志")
        void nonOwner_shouldThrowAndLog() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "公告"));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("公告"), eq("OWNER"));
        }
    }

    @Nested
    @DisplayName("validateRole / validateAnyRole")
    class ValidateRoleTests {

        @Test
        @DisplayName("validateRole 角色匹配应放行")
        void roleMatches_shouldPass() {
            User u = user(1L, Constants.Role.ADMIN, Constants.UserStatus.NORMAL);
            assertDoesNotThrow(() -> securityValidationUtils.validateRole(u, Constants.Role.ADMIN));
        }

        @Test
        @DisplayName("validateRole 角色不匹配应抛异常并记日志")
        void roleMismatch_shouldThrow() {
            User u = user(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(u, Constants.Role.ADMIN));
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("role_check"), eq(Constants.Role.ADMIN));
        }

        @Test
        @DisplayName("validateAnyRole 命中任一角色应放行")
        void anyRoleMatches_shouldPass() {
            User u = user(1L, Constants.Role.LIBRARIAN, Constants.UserStatus.NORMAL);
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(u, Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
        }

        @Test
        @DisplayName("validateAnyRole 全部不命中应抛异常（注意：该重载仅 log.warn，不写安全审计日志）")
        void anyRoleNoneMatch_shouldThrow() {
            User u = user(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(u, Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
            // 回归锚点：validateAnyRole 与 validateRole 不同——它仅通过 SLF4J log.warn 记录，
            // 并不调用 securityAuditLogger.logAccessDenied。若后续补齐审计日志，本断言需同步更新。
            verifyNoInteractions(securityAuditLogger);
        }
    }

    @Nested
    @DisplayName("validateOwnershipOrAdmin")
    class ValidateOwnershipOrAdminTests {

        @Test
        @DisplayName("操作者为资源属主应直接放行，不查询用户表")
        void owner_shouldPassWithoutLookup() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "借阅记录"));
            verify(userMapper, never()).selectById(anyLong());
        }

        @Test
        @DisplayName("非属主但为 ADMIN 应放行")
        void admin_shouldPass() {
            when(userMapper.selectById(1L)).thenReturn(user(1L, Constants.Role.ADMIN, Constants.UserStatus.NORMAL));
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 2L, "借阅记录"));
        }

        @Test
        @DisplayName("非属主但为 LIBRARIAN 应放行")
        void librarian_shouldPass() {
            when(userMapper.selectById(1L)).thenReturn(user(1L, Constants.Role.LIBRARIAN, Constants.UserStatus.NORMAL));
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 2L, "借阅记录"));
        }

        @Test
        @DisplayName("非属主且为普通读者应抛异常并记日志")
        void reader_shouldThrow() {
            when(userMapper.selectById(1L)).thenReturn(user(1L, Constants.Role.READER, Constants.UserStatus.NORMAL));
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(1L, 2L, "借阅记录"));
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("借阅记录"),
                    eq(Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN));
        }

        @Test
        @DisplayName("操作者记录不存在时应抛异常（防止 null 角色绕过）")
        void operatorNotFound_shouldThrow() {
            when(userMapper.selectById(9L)).thenReturn(null);
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(9L, 2L, "借阅记录"));
        }
    }
}
