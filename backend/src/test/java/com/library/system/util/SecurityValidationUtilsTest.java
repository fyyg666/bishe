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
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/**
 * SecurityValidationUtils 单元测试
 * <p>
 * 权限校验是系统安全的核心防线，错误的放行会导致越权访问，错误的拒绝会影响正常使用。
 * 本测试覆盖所有权限校验分支：用户存在性、禁用状态、资源归属、角色校验、归属或管理员放行。
 * <p>
 * 注：SecurityAuditLogger 为具体类，在 JDK25 下 Mockito inline mock maker 无法 mock，
 * 故使用真实实例（其方法仅记录日志，无请求上下文时 getClientIp 返回 "unknown"，可安全调用）。
 * 权限决策结果（抛出/不抛出异常）是核心断言；审计日志由真实实例正常执行。
 */
@DisplayName("SecurityValidationUtils 权限校验测试")
class SecurityValidationUtilsTest extends BaseTest {

    @Mock
    private UserMapper userMapper;

    private SecurityAuditLogger securityAuditLogger;
    private SecurityValidationUtils securityValidationUtils;

    @BeforeEach
    void setUpSecurity() {
        securityAuditLogger = new SecurityAuditLogger();
        securityValidationUtils = new SecurityValidationUtils(userMapper, securityAuditLogger);
    }

    private User buildUser(Long id, String role, String status) {
        User user = new User();
        user.setId(id);
        user.setUsername("user" + id);
        user.setRole(role);
        user.setStatus(status);
        return user;
    }

    @Nested
    @DisplayName("validateUser 用户存在性与状态校验")
    class ValidateUserTest {

        @Test
        void validateUser_normal_shouldReturnUser() {
            User user = buildUser(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);
            when(userMapper.selectById(1L)).thenReturn(user);

            User result = securityValidationUtils.validateUser(1L);

            assertSame(user, result);
        }

        @Test
        void validateUser_notFound_shouldThrowResourceNotFound() {
            when(userMapper.selectById(99L)).thenReturn(null);

            ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(99L));
            assertTrue(ex.getMessage().contains("用户不存在"));
        }

        @Test
        void validateUser_disabled_shouldThrowForbidden() {
            User user = buildUser(2L, Constants.Role.READER, Constants.UserStatus.DISABLED);
            when(userMapper.selectById(2L)).thenReturn(user);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(2L));
            assertTrue(ex.getMessage().contains("禁用"));
        }

        @Test
        void validateUser_locked_shouldReturnUser() {
            // LOCKED 状态不等于 DISABLED，应允许通过（锁定由登录流程单独处理）
            User user = buildUser(3L, Constants.Role.READER, Constants.UserStatus.LOCKED);
            when(userMapper.selectById(3L)).thenReturn(user);

            User result = securityValidationUtils.validateUser(3L);
            assertSame(user, result);
        }
    }

    @Nested
    @DisplayName("validateResourceOwnership 资源归属校验")
    class ValidateResourceOwnershipTest {

        @Test
        void validateOwnership_sameUser_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateResourceOwnership(1L, 1L, "公告"));
        }

        @Test
        void validateOwnership_differentUser_shouldThrow() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "公告"));
            assertTrue(ex.getMessage().contains("公告"));
        }

        @Test
        void validateOwnership_sameUser_shouldNotQueryDb() {
            securityValidationUtils.validateResourceOwnership(5L, 5L, "通知");
            verify(userMapper, never()).selectById(anyLong());
        }
    }

    @Nested
    @DisplayName("validateRole 角色校验")
    class ValidateRoleTest {

        @Test
        void validateRole_match_shouldPass() {
            User user = buildUser(1L, Constants.Role.ADMIN, Constants.UserStatus.NORMAL);
            assertDoesNotThrow(() -> securityValidationUtils.validateRole(user, Constants.Role.ADMIN));
        }

        @Test
        void validateRole_mismatch_shouldThrow() {
            User user = buildUser(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(user, Constants.Role.ADMIN));
            assertTrue(ex.getMessage().contains(Constants.Role.ADMIN));
        }
    }

    @Nested
    @DisplayName("validateAnyRole 任意角色校验")
    class ValidateAnyRoleTest {

        @Test
        void validateAnyRole_matchesOne_shouldPass() {
            User user = buildUser(1L, Constants.Role.LIBRARIAN, Constants.UserStatus.NORMAL);
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(user, Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
        }

        @Test
        void validateAnyRole_matchesNone_shouldThrow() {
            User user = buildUser(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(user, Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
            assertTrue(ex.getMessage().contains(Constants.Role.ADMIN));
            assertTrue(ex.getMessage().contains(Constants.Role.LIBRARIAN));
        }

        @Test
        void validateAnyRole_emptyRoles_shouldThrow() {
            // 边界：未提供任何角色，必然不匹配
            User user = buildUser(1L, Constants.Role.ADMIN, Constants.UserStatus.NORMAL);
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(user));
        }
    }

    @Nested
    @DisplayName("validateOwnershipOrAdmin 归属或管理员放行")
    class ValidateOwnershipOrAdminTest {

        @Test
        void ownershipOrAdmin_sameUser_shouldPassWithoutDbLookup() {
            // 操作者即资源归属者，不应查询数据库
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "借阅记录"));
            verify(userMapper, never()).selectById(anyLong());
        }

        @Test
        void ownershipOrAdmin_admin_shouldPass() {
            User admin = buildUser(2L, Constants.Role.ADMIN, Constants.UserStatus.NORMAL);
            when(userMapper.selectById(2L)).thenReturn(admin);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(2L, 1L, "借阅记录"));
        }

        @Test
        void ownershipOrAdmin_librarian_shouldPass() {
            User librarian = buildUser(3L, Constants.Role.LIBRARIAN, Constants.UserStatus.NORMAL);
            when(userMapper.selectById(3L)).thenReturn(librarian);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(3L, 1L, "借阅记录"));
        }

        @Test
        void ownershipOrAdmin_readerNotOwner_shouldThrow() {
            User reader = buildUser(4L, Constants.Role.READER, Constants.UserStatus.NORMAL);
            when(userMapper.selectById(4L)).thenReturn(reader);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(4L, 1L, "借阅记录"));
            assertTrue(ex.getMessage().contains("借阅记录"));
        }

        @Test
        void ownershipOrAdmin_operatorNotFound_shouldThrow() {
            // 边界：操作者不存在于数据库，应拒绝而非放行
            when(userMapper.selectById(5L)).thenReturn(null);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(5L, 1L, "借阅记录"));
        }
    }
}
