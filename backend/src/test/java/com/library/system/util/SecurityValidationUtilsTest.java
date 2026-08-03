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
 *
 * <p>该组件封装了 Service 层共用的权限校验逻辑（validateUser / validateResourceOwnership /
 * validateRole / validateAnyRole / validateOwnershipOrAdmin），被多个 Controller-Service
 * 链路依赖。任何分支回归都会直接造成越权或误拒，是安全网的关键节点。</p>
 */
@DisplayName("SecurityValidationUtils 权限校验测试")
class SecurityValidationUtilsTest extends BaseTest {

    @Mock
    private UserMapper userMapper;

    @Mock
    private SecurityAuditLogger securityAuditLogger;

    @InjectMocks
    private SecurityValidationUtils securityValidationUtils;

    private User normalUser() {
        User u = new User();
        u.setId(1L);
        u.setUsername("alice");
        u.setRole(Constants.Role.READER);
        u.setStatus(Constants.UserStatus.NORMAL);
        return u;
    }

    // ==================== validateUser ====================

    @Nested
    @DisplayName("validateUser - 用户存在性与状态校验")
    class ValidateUserTests {

        @Test
        @DisplayName("用户存在且状态正常应原样返回")
        void returnsUserWhenNormal() {
            User user = normalUser();
            when(userMapper.selectById(1L)).thenReturn(user);

            User result = securityValidationUtils.validateUser(1L);

            assertSame(user, result);
            verify(securityAuditLogger, never()).logAccessDenied(anyLong(), anyString(), anyString());
        }

        @Test
        @DisplayName("用户不存在应抛 ResourceNotFoundException(READER_NOT_FOUND)")
        void throwsWhenUserMissing() {
            when(userMapper.selectById(99L)).thenReturn(null);

            ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(99L));

            assertEquals(ErrorCode.READER_NOT_FOUND, ex.getErrorCode());
            verify(userMapper).selectById(99L);
        }

        @Test
        @DisplayName("用户被禁用应抛 ForbiddenException(INSUFFICIENT_PERMISSION)")
        void throwsWhenDisabled() {
            User user = normalUser();
            user.setStatus(Constants.UserStatus.DISABLED);
            when(userMapper.selectById(1L)).thenReturn(user);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(1L));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            assertTrue(ex.getMessage().contains("禁用"));
        }

        @Test
        @DisplayName("用户状态为 LOCKED（非 DISABLED）应放行（仅 DISABLED 被拦截）")
        void lockedUserIsAllowed() {
            User user = normalUser();
            user.setStatus(Constants.UserStatus.LOCKED);
            when(userMapper.selectById(1L)).thenReturn(user);

            User result = securityValidationUtils.validateUser(1L);

            assertSame(user, result);
        }
    }

    // ==================== validateResourceOwnership ====================

    @Nested
    @DisplayName("validateResourceOwnership - 资源归属校验")
    class ValidateOwnershipTests {

        @Test
        @DisplayName("操作者与资源属主相同应放行且不记录审计")
        void sameOwnerAllowed() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateResourceOwnership(1L, 1L, "profile"));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("操作者与资源属主不同应抛 ForbiddenException 并记录 OWNER 审计")
        void differentOwnerDenied() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "profile"));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            assertTrue(ex.getMessage().contains("profile"));
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("profile"), eq("OWNER"));
        }
    }

    // ==================== validateRole ====================

    @Nested
    @DisplayName("validateRole - 单角色校验")
    class ValidateRoleTests {

        @Test
        @DisplayName("用户角色匹配应放行")
        void matchingRoleAllowed() {
            User user = normalUser();
            user.setRole(Constants.Role.ADMIN);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateRole(user, Constants.Role.ADMIN));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("用户角色不匹配应抛 ForbiddenException 并记录所需角色")
        void mismatchedRoleDenied() {
            User user = normalUser();
            user.setRole(Constants.Role.READER);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(user, Constants.Role.ADMIN));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            assertTrue(ex.getMessage().contains(Constants.Role.ADMIN));
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("role_check"), eq(Constants.Role.ADMIN));
        }
    }

    // ==================== validateAnyRole ====================

    @Nested
    @DisplayName("validateAnyRole - 多角色任一匹配校验")
    class ValidateAnyRoleTests {

        @Test
        @DisplayName("用户角色命中角色集合中任一即放行")
        void anyRoleMatchesAllowed() {
            User user = normalUser();
            user.setRole(Constants.Role.LIBRARIAN);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(user,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("用户角色均不匹配应抛 ForbiddenException")
        void noRoleMatchesDenied() {
            User user = normalUser();
            user.setRole(Constants.Role.READER);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(user,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            assertTrue(ex.getMessage().contains(Constants.Role.ADMIN));
            assertTrue(ex.getMessage().contains(Constants.Role.LIBRARIAN));
        }

        @Test
        @DisplayName("空角色数组应直接拒绝（无任何匹配项）")
        void emptyRoleArrayDenied() {
            User user = normalUser();
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(user));
        }
    }

    // ==================== validateOwnershipOrAdmin ====================

    @Nested
    @DisplayName("validateOwnershipOrAdmin - 归属或管理员放行")
    class ValidateOwnershipOrAdminTests {

        @Test
        @DisplayName("操作者即资源属主应直接放行，不查询用户表")
        void ownerAllowedWithoutDbHit() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "borrow"));
            verify(userMapper, never()).selectById(anyLong());
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("非属主但为 ADMIN 应放行")
        void adminAllowed() {
            User admin = normalUser();
            admin.setRole(Constants.Role.ADMIN);
            when(userMapper.selectById(1L)).thenReturn(admin);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 2L, "borrow"));
            verify(userMapper).selectById(1L);
        }

        @Test
        @DisplayName("非属主但为 LIBRARIAN 应放行")
        void librarianAllowed() {
            User librarian = normalUser();
            librarian.setRole(Constants.Role.LIBRARIAN);
            when(userMapper.selectById(1L)).thenReturn(librarian);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 2L, "borrow"));
        }

        @Test
        @DisplayName("非属主且为普通读者应抛 ForbiddenException 并记录审计")
        void readerDenied() {
            User reader = normalUser();
            reader.setRole(Constants.Role.READER);
            when(userMapper.selectById(1L)).thenReturn(reader);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(1L, 2L, "borrow"));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("borrow"),
                    eq(Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN));
        }

        @Test
        @DisplayName("非属主且操作者在用户表中不存在应抛 ForbiddenException（不抛 NPE）")
        void missingOperatorDeniedWithoutNpe() {
            when(userMapper.selectById(1L)).thenReturn(null);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(1L, 2L, "borrow"));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            assertTrue(ex.getMessage().contains("borrow"));
        }
    }
}
