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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * SecurityValidationUtils 单元测试
 * <p>
 * 该组件封装权限校验逻辑，被 SeatServiceImpl 等业务模块用于资源归属与角色校验。
 * 校验逻辑回归会直接导致越权访问，因此覆盖每种校验的成功与失败路径。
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

    @BeforeEach
    void setUp() {
        normalUser = new User();
        normalUser.setId(1L);
        normalUser.setUsername("reader01");
        normalUser.setRole(Constants.Role.READER);
        normalUser.setStatus(Constants.UserStatus.NORMAL);
    }

    @Nested
    @DisplayName("validateUser 用户存在与状态校验")
    class ValidateUserTests {

        @Test
        @DisplayName("用户存在且状态正常应返回该用户")
        void validateUser_existsAndNormal_shouldReturnUser() {
            when(userMapper.selectById(1L)).thenReturn(normalUser);

            User result = securityValidationUtils.validateUser(1L);

            assertSame(normalUser, result);
        }

        @Test
        @DisplayName("用户不存在应抛出 ResourceNotFoundException 且不记录访问拒绝")
        void validateUser_notExists_shouldThrowResourceNotFound() {
            when(userMapper.selectById(99L)).thenReturn(null);

            ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(99L));

            verify(securityAuditLogger, never()).logAccessDenied(
                    org.mockito.ArgumentMatchers.anyLong(), anyString(), anyString());
        }

        @Test
        @DisplayName("用户已被禁用应抛出 ForbiddenException")
        void validateUser_disabled_shouldThrowForbidden() {
            normalUser.setStatus(Constants.UserStatus.DISABLED);
            when(userMapper.selectById(1L)).thenReturn(normalUser);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(1L));
        }
    }

    @Nested
    @DisplayName("validateResourceOwnership 资源归属校验")
    class ValidateOwnershipTests {

        @Test
        @DisplayName("操作者与资源归属一致应通过且不记录审计")
        void validateResourceOwnership_sameOwner_shouldPass() {
            securityValidationUtils.validateResourceOwnership(1L, 1L, "公告");

            verify(securityAuditLogger, never()).logAccessDenied(
                    org.mockito.ArgumentMatchers.anyLong(), anyString(), anyString());
        }

        @Test
        @DisplayName("操作者与资源归属不一致应抛 ForbiddenException 并记录审计")
        void validateResourceOwnership_differentOwner_shouldThrowAndAudit() {
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "公告"));

            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("公告"), eq("OWNER"));
        }
    }

    @Nested
    @DisplayName("validateRole 单角色校验")
    class ValidateRoleTests {

        @Test
        @DisplayName("角色匹配应通过")
        void validateRole_matching_shouldPass() {
            securityValidationUtils.validateRole(normalUser, Constants.Role.READER);

            verify(securityAuditLogger, never()).logAccessDenied(
                    org.mockito.ArgumentMatchers.anyLong(), anyString(), anyString());
        }

        @Test
        @DisplayName("角色不匹配应抛 ForbiddenException 并记录所需角色")
        void validateRole_mismatch_shouldThrowAndAudit() {
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(normalUser, Constants.Role.ADMIN));

            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("role_check"), eq(Constants.Role.ADMIN));
        }
    }

    @Nested
    @DisplayName("validateAnyRole 多角色任一匹配校验")
    class ValidateAnyRoleTests {

        @Test
        @DisplayName("拥有所需角色之一应通过")
        void validateAnyRole_hasOne_shouldPass() {
            securityValidationUtils.validateAnyRole(normalUser, Constants.Role.ADMIN, Constants.Role.READER);

            verify(securityAuditLogger, never()).logAccessDenied(
                    org.mockito.ArgumentMatchers.anyLong(), anyString(), anyString());
        }

        @Test
        @DisplayName("不拥有任何所需角色应抛 ForbiddenException")
        void validateAnyRole_hasNone_shouldThrow() {
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(normalUser,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));

            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("role_check"),
                    eq(Constants.Role.ADMIN + ", " + Constants.Role.LIBRARIAN));
        }
    }

    @Nested
    @DisplayName("validateOwnershipOrAdmin 归属或管理员校验")
    class ValidateOwnershipOrAdminTests {

        @Test
        @DisplayName("操作者即资源归属人应直接通过，不查询用户表")
        void validateOwnershipOrAdmin_sameOwner_shouldPassWithoutDbLookup() {
            securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "座位预约");

            verify(userMapper, never()).selectById(org.mockito.ArgumentMatchers.anyLong());
        }

        @Test
        @DisplayName("管理员操作他人资源应通过")
        void validateOwnershipOrAdmin_admin_shouldPass() {
            User admin = new User();
            admin.setId(2L);
            admin.setRole(Constants.Role.ADMIN);
            when(userMapper.selectById(2L)).thenReturn(admin);

            securityValidationUtils.validateOwnershipOrAdmin(2L, 1L, "座位预约");
        }

        @Test
        @DisplayName("图书管理员操作他人资源应通过")
        void validateOwnershipOrAdmin_librarian_shouldPass() {
            User librarian = new User();
            librarian.setId(2L);
            librarian.setRole(Constants.Role.LIBRARIAN);
            when(userMapper.selectById(2L)).thenReturn(librarian);

            securityValidationUtils.validateOwnershipOrAdmin(2L, 1L, "座位预约");
        }

        @Test
        @DisplayName("普通读者操作他人资源应抛 ForbiddenException 并记录审计")
        void validateOwnershipOrAdmin_readerMismatch_shouldThrowAndAudit() {
            when(userMapper.selectById(2L)).thenReturn(normalUser);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(2L, 1L, "座位预约"));

            verify(securityAuditLogger).logAccessDenied(eq(2L), eq("座位预约"),
                    eq(Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN));
        }

        @Test
        @DisplayName("操作者不存在于用户表应抛 ForbiddenException")
        void validateOwnershipOrAdmin_operatorNotFound_shouldThrow() {
            when(userMapper.selectById(99L)).thenReturn(null);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(99L, 1L, "座位预约"));
        }
    }
}
