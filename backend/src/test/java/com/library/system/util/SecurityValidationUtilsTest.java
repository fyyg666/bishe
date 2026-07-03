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
 * <p>
 * 该工具类封装了系统内被广泛复用的权限校验逻辑（用户存在性/禁用态校验、
 * 资源归属校验、角色校验、管理员越权校验）。这些方法被多个 Service 调用，
 * 一旦校验路径失效将直接导致越权访问或水平/垂直越权漏洞。本测试覆盖
 * 每个校验方法的"通过"与"拒绝"两条主路径及关键边界条件。
 * </p>
 */
@DisplayName("SecurityValidationUtils 权限校验测试")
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
    private User readerUser;

    @BeforeEach
    void setUp() {
        normalUser = new User();
        normalUser.setId(1L);
        normalUser.setUsername("normal");
        normalUser.setRole(Constants.Role.READER);
        normalUser.setStatus(Constants.UserStatus.NORMAL);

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

        readerUser = new User();
        readerUser.setId(20L);
        readerUser.setUsername("reader");
        readerUser.setRole(Constants.Role.READER);
        readerUser.setStatus(Constants.UserStatus.NORMAL);
    }

    @Nested
    @DisplayName("validateUser 用户存在性与状态校验")
    class ValidateUserTests {
        @Test
        @DisplayName("用户存在且状态正常时返回User实体")
        void validateUser_existsAndNormal_shouldReturnUser() {
            when(userMapper.selectById(1L)).thenReturn(normalUser);

            User result = securityValidationUtils.validateUser(1L);

            assertNotNull(result);
            assertEquals(1L, result.getId());
            assertEquals(Constants.UserStatus.NORMAL, result.getStatus());
        }

        @Test
        @DisplayName("用户不存在时抛ResourceNotFoundException")
        void validateUser_notExists_shouldThrowResourceNotFound() {
            when(userMapper.selectById(999L)).thenReturn(null);

            ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(999L));
            assertEquals("用户不存在", ex.getMessage());
        }

        @Test
        @DisplayName("用户已禁用时抛ForbiddenException（即使存在也不放行）")
        void validateUser_disabled_shouldThrowForbidden() {
            when(userMapper.selectById(2L)).thenReturn(disabledUser);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(2L));
            assertEquals("用户已被禁用", ex.getMessage());
        }
    }

    @Nested
    @DisplayName("validateResourceOwnership 资源归属校验")
    class ValidateOwnershipTests {
        @Test
        @DisplayName("操作者与资源归属人一致时放行不抛异常")
        void validateOwnership_sameUser_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateResourceOwnership(1L, 1L, "公告"));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("操作者与资源归属人不一致时抛ForbiddenException并记录审计日志")
        void validateOwnership_differentUser_shouldThrowAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "公告"));
            assertEquals("无权操作此公告", ex.getMessage());
            verify(securityAuditLogger).logAccessDenied(1L, "公告", "OWNER");
        }
    }

    @Nested
    @DisplayName("validateRole 角色校验")
    class ValidateRoleTests {
        @Test
        @DisplayName("用户角色与所需角色一致时放行")
        void validateRole_matchingRole_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateRole(adminUser, Constants.Role.ADMIN));
        }

        @Test
        @DisplayName("用户角色与所需角色不一致时抛ForbiddenException并审计")
        void validateRole_mismatchedRole_shouldThrowAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(readerUser, Constants.Role.ADMIN));
            assertEquals("需要" + Constants.Role.ADMIN + "权限", ex.getMessage());
            verify(securityAuditLogger).logAccessDenied(20L, "role_check", Constants.Role.ADMIN);
        }
    }

    @Nested
    @DisplayName("validateAnyRole 多角色校验")
    class ValidateAnyRoleTests {
        @Test
        @DisplayName("用户角色命中任一所需角色时放行")
        void validateAnyRole_userHasOneOfRequired_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(librarianUser,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
        }

        @Test
        @DisplayName("用户角色均不命中所需角色时抛ForbiddenException")
        void validateAnyRole_userHasNoneRequired_shouldThrow() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(readerUser,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
            assertTrue(ex.getMessage().contains(Constants.Role.ADMIN));
            assertTrue(ex.getMessage().contains(Constants.Role.LIBRARIAN));
            // 注意（已发现的不一致）：validateRole 在拒绝时会调用 securityAuditLogger.logAccessDenied，
            // 但 validateAnyRole 在拒绝时未调用审计日志。当前测试锁定现有行为，
            // 修复该审计缺口后需将下行的 verifyNoInteractions 改为 verify(...).logAccessDenied(...)。
            verifyNoInteractions(securityAuditLogger);
        }
    }

    @Nested
    @DisplayName("validateOwnershipOrAdmin 归属或管理员越权校验")
    class ValidateOwnershipOrAdminTests {
        @Test
        @DisplayName("操作者即资源归属人时放行，不查询UserMapper")
        void validateOwnershipOrAdmin_owner_shouldPassWithoutDbLookup() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "通知"));
            verify(userMapper, never()).selectById(anyLong());
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("操作者为ADMIN时放行（垂直越权允许）")
        void validateOwnershipOrAdmin_admin_shouldPass() {
            when(userMapper.selectById(10L)).thenReturn(adminUser);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(10L, 1L, "通知"));
            verify(userMapper).selectById(10L);
        }

        @Test
        @DisplayName("操作者为LIBRARIAN时放行（垂直越权允许）")
        void validateOwnershipOrAdmin_librarian_shouldPass() {
            when(userMapper.selectById(11L)).thenReturn(librarianUser);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(11L, 1L, "通知"));
            verify(userMapper).selectById(11L);
        }

        @Test
        @DisplayName("非管理员且非归属人时抛ForbiddenException并审计")
        void validateOwnershipOrAdmin_nonAdminNonOwner_shouldThrowAndAudit() {
            when(userMapper.selectById(20L)).thenReturn(readerUser);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(20L, 1L, "通知"));
            assertEquals("无权操作此通知", ex.getMessage());
            verify(securityAuditLogger).logAccessDenied(eq(20L), eq("通知"), anyString());
        }

        @Test
        @DisplayName("操作者不存在于数据库时抛ForbiddenException（防御性）")
        void validateOwnershipOrAdmin_operatorNotInDb_shouldThrow() {
            when(userMapper.selectById(999L)).thenReturn(null);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(999L, 1L, "通知"));
        }
    }
}
