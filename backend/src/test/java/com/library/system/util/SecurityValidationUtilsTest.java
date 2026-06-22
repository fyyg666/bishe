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
 * 该工具封装了权限校验逻辑，被多个 Service 下游调用。一旦校验回归（如漏校禁用用户、
 * 越权判断失效），会导致水平/垂直越权漏洞。本测试覆盖每个校验方法的通过/失败路径。
 * </p>
 */
@DisplayName("SecurityValidationUtils 权限校验工具测试")
class SecurityValidationUtilsTest extends BaseTest {

    @Mock
    private UserMapper userMapper;

    @Mock
    private SecurityAuditLogger securityAuditLogger;

    @InjectMocks
    private SecurityValidationUtils securityValidationUtils;

    private User activeUser;
    private User disabledUser;
    private User adminUser;
    private User librarianUser;

    @BeforeEach
    void setUp() {
        activeUser = new User();
        activeUser.setId(1L);
        activeUser.setUsername("reader01");
        activeUser.setRole(Constants.Role.READER);
        activeUser.setStatus(Constants.UserStatus.NORMAL);

        disabledUser = new User();
        disabledUser.setId(2L);
        disabledUser.setUsername("banned");
        disabledUser.setRole(Constants.Role.READER);
        disabledUser.setStatus(Constants.UserStatus.DISABLED);

        adminUser = new User();
        adminUser.setId(3L);
        adminUser.setUsername("admin");
        adminUser.setRole(Constants.Role.ADMIN);
        adminUser.setStatus(Constants.UserStatus.NORMAL);

        librarianUser = new User();
        librarianUser.setId(4L);
        librarianUser.setUsername("librarian");
        librarianUser.setRole(Constants.Role.LIBRARIAN);
        librarianUser.setStatus(Constants.UserStatus.NORMAL);
    }

    @Nested
    @DisplayName("validateUser 用户存在性与状态校验")
    class ValidateUserTests {

        @Test
        @DisplayName("用户存在且正常 - 返回User")
        void validateUser_active_shouldReturnUser() {
            when(userMapper.selectById(1L)).thenReturn(activeUser);

            User result = securityValidationUtils.validateUser(1L);

            assertSame(activeUser, result);
        }

        @Test
        @DisplayName("用户不存在 - 抛ResourceNotFoundException")
        void validateUser_notFound_shouldThrow() {
            when(userMapper.selectById(99L)).thenReturn(null);

            ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(99L));
            assertTrue(ex.getMessage().contains("用户不存在"));
        }

        @Test
        @DisplayName("用户已被禁用 - 抛ForbiddenException")
        void validateUser_disabled_shouldThrow() {
            when(userMapper.selectById(2L)).thenReturn(disabledUser);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(2L));
            assertTrue(ex.getMessage().contains("已被禁用"));
        }
    }

    @Nested
    @DisplayName("validateResourceOwnership 资源归属校验")
    class ValidateOwnershipTests {

        @Test
        @DisplayName("操作者即资源所有者 - 通过")
        void validateResourceOwnership_sameOwner_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateResourceOwnership(1L, 1L, "借阅记录"));
        }

        @Test
        @DisplayName("操作者非资源所有者 - 抛ForbiddenException并记录审计日志")
        void validateResourceOwnership_differentOwner_shouldThrowAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "借阅记录"));
            assertTrue(ex.getMessage().contains("无权操作此借阅记录"));
            verify(securityAuditLogger).logAccessDenied(1L, "借阅记录", "OWNER");
        }
    }

    @Nested
    @DisplayName("validateRole 单角色校验")
    class ValidateRoleTests {

        @Test
        @DisplayName("角色匹配 - 通过")
        void validateRole_matching_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateRole(adminUser, Constants.Role.ADMIN));
        }

        @Test
        @DisplayName("角色不匹配 - 抛ForbiddenException并记录审计日志")
        void validateRole_mismatch_shouldThrowAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(activeUser, Constants.Role.ADMIN));
            assertTrue(ex.getMessage().contains("需要ADMIN权限"));
            verify(securityAuditLogger).logAccessDenied(1L, "role_check", Constants.Role.ADMIN);
        }
    }

    @Nested
    @DisplayName("validateAnyRole 多角色校验")
    class ValidateAnyRoleTests {

        @Test
        @DisplayName("用户角色在允许列表中 - 通过")
        void validateAnyRole_userRoleInList_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(librarianUser,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
        }

        @Test
        @DisplayName("用户角色不在允许列表中 - 抛ForbiddenException")
        void validateAnyRole_userRoleNotInList_shouldThrow() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(activeUser,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
            assertTrue(ex.getMessage().contains("权限不足"));
            assertTrue(ex.getMessage().contains("ADMIN"));
            assertTrue(ex.getMessage().contains("LIBRARIAN"));
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("role_check"), anyString());
        }
    }

    @Nested
    @DisplayName("validateOwnershipOrAdmin 归属或管理员校验")
    class ValidateOwnershipOrAdminTests {

        @Test
        @DisplayName("操作者即所有者 - 通过，不查询用户角色")
        void validateOwnershipOrAdmin_sameOwner_shouldPassWithoutDbLookup() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "借阅记录"));
            verify(userMapper, never()).selectById(anyLong());
        }

        @Test
        @DisplayName("管理员操作他人资源 - 通过")
        void validateOwnershipOrAdmin_admin_shouldPass() {
            when(userMapper.selectById(3L)).thenReturn(adminUser);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(3L, 1L, "借阅记录"));
        }

        @Test
        @DisplayName("图书管理员操作他人资源 - 通过")
        void validateOwnershipOrAdmin_librarian_shouldPass() {
            when(userMapper.selectById(4L)).thenReturn(librarianUser);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(4L, 1L, "借阅记录"));
        }

        @Test
        @DisplayName("普通读者操作他人资源 - 抛ForbiddenException并审计")
        void validateOwnershipOrAdmin_readerOnOthers_shouldThrowAndAudit() {
            when(userMapper.selectById(1L)).thenReturn(activeUser);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(1L, 2L, "借阅记录"));
            assertTrue(ex.getMessage().contains("无权操作此借阅记录"));
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("借阅记录"), anyString());
        }

        @Test
        @DisplayName("操作者用户记录不存在 - 抛ForbiddenException（防止未知用户越权）")
        void validateOwnershipOrAdmin_operatorNotFound_shouldThrow() {
            when(userMapper.selectById(99L)).thenReturn(null);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(99L, 2L, "借阅记录"));
        }
    }
}
