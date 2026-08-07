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

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 安全验证工具单元测试。
 *
 * 覆盖动机：SecurityValidationUtils 封装了用户存在性、资源归属、角色权限等校验，
 * 被 Service 层广泛复用。其“校验失败即抛 ForbiddenException 并记录审计日志”的
 * 契约一旦回归，将导致越权或误拒。此前无任何测试覆盖。
 */
@DisplayName("SecurityValidationUtils 权限校验测试")
class SecurityValidationUtilsTest extends BaseTest {

    @Mock
    private UserMapper userMapper;

    @Mock
    private SecurityAuditLogger securityAuditLogger;

    @InjectMocks
    private SecurityValidationUtils securityValidationUtils;

    private User activeUser;

    @BeforeEach
    void setUp() {
        activeUser = new User();
        activeUser.setId(1L);
        activeUser.setUsername("alice");
        activeUser.setRole(Constants.Role.READER);
        activeUser.setStatus(Constants.UserStatus.NORMAL);
    }

    @Nested
    @DisplayName("validateUser 用户存在性与状态")
    class ValidateUser {

        @Test
        void userExistsAndNormal_shouldReturnUser() {
            when(userMapper.selectById(1L)).thenReturn(activeUser);

            User result = securityValidationUtils.validateUser(1L);

            assertSame(activeUser, result);
        }

        @Test
        void userNotFound_shouldThrowResourceNotFound() {
            when(userMapper.selectById(99L)).thenReturn(null);

            ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(99L));
            assertTrue(ex.getMessage().contains("用户不存在"));
        }

        @Test
        void userDisabled_shouldThrowForbidden() {
            activeUser.setStatus(Constants.UserStatus.DISABLED);
            when(userMapper.selectById(1L)).thenReturn(activeUser);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(1L));
        }
    }

    @Nested
    @DisplayName("validateResourceOwnership 资源归属")
    class ValidateOwnership {

        @Test
        void sameOwner_shouldNotThrowAndNotLog() {
            securityValidationUtils.validateResourceOwnership(1L, 1L, "公告");

            verify(securityAuditLogger, never())
                    .logAccessDenied(anyLong(), eq("公告"), eq("OWNER"));
        }

        @Test
        void differentOwner_shouldThrowAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "公告"));
            assertTrue(ex.getMessage().contains("公告"));
            verify(securityAuditLogger).logAccessDenied(1L, "公告", "OWNER");
        }
    }

    @Nested
    @DisplayName("validateRole / validateAnyRole 角色校验")
    class ValidateRole {

        @Test
        void matchingRole_shouldNotThrow() {
            securityValidationUtils.validateRole(activeUser, Constants.Role.READER);
        }

        @Test
        void nonMatchingRole_shouldThrowAndAudit() {
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(activeUser, Constants.Role.ADMIN));
            verify(securityAuditLogger).logAccessDenied(1L, "role_check", Constants.Role.ADMIN);
        }

        @Test
        void anyRoleMatchingFirst_shouldReturnWithoutAudit() {
            securityValidationUtils.validateAnyRole(activeUser,
                    Constants.Role.READER, Constants.Role.ADMIN);
            verify(securityAuditLogger, never())
                    .logAccessDenied(anyLong(), eq("role_check"), org.mockito.ArgumentMatchers.anyString());
        }

        @Test
        void anyRoleNoneMatch_shouldThrowAndAudit() {
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(activeUser,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
            verify(securityAuditLogger).logAccessDenied(1L, "role_check",
                    Constants.Role.ADMIN + ", " + Constants.Role.LIBRARIAN);
        }
    }

    @Nested
    @DisplayName("validateOwnershipOrAdmin 归属或管理员")
    class ValidateOwnershipOrAdmin {

        @Test
        void owner_shouldReturnWithoutDbLookup() {
            securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "借阅记录");
            verify(userMapper, never()).selectById(anyLong());
        }

        @Test
        void admin_shouldReturnWithoutThrow() {
            User admin = new User();
            admin.setId(2L);
            admin.setRole(Constants.Role.ADMIN);
            when(userMapper.selectById(2L)).thenReturn(admin);

            securityValidationUtils.validateOwnershipOrAdmin(2L, 1L, "借阅记录");
        }

        @Test
        void librarian_shouldReturnWithoutThrow() {
            User librarian = new User();
            librarian.setId(3L);
            librarian.setRole(Constants.Role.LIBRARIAN);
            when(userMapper.selectById(3L)).thenReturn(librarian);

            securityValidationUtils.validateOwnershipOrAdmin(3L, 1L, "借阅记录");
        }

        @Test
        void operatorNotFound_shouldThrowForbidden() {
            when(userMapper.selectById(5L)).thenReturn(null);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(5L, 1L, "借阅记录"));
            verify(securityAuditLogger).logAccessDenied(5L, "借阅记录",
                    Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN);
        }

        @Test
        void readerNotOwner_shouldThrowForbidden() {
            when(userMapper.selectById(2L)).thenReturn(activeUser); // reader, not owner

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(2L, 1L, "借阅记录"));
        }
    }
}
