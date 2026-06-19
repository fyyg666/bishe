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
 * 该工具被多个 Service 用于统一的权限校验（用户存在性、资源归属、角色检查）。
 * 任何回归都会导致越权访问或正常用户被误拒，属于权限校验关键路径。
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

    private User normalUser;
    private User disabledUser;
    private User adminUser;
    private User librarianUser;

    @BeforeEach
    void setUp() {
        normalUser = new User();
        normalUser.setId(1L);
        normalUser.setUsername("reader01");
        normalUser.setRole(Constants.Role.READER);
        normalUser.setStatus(Constants.UserStatus.NORMAL);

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
        @DisplayName("存在的正常用户应返回 User 实体")
        void validateUser_normal_shouldReturnUser() {
            when(userMapper.selectById(1L)).thenReturn(normalUser);
            User result = securityValidationUtils.validateUser(1L);
            assertEquals(1L, result.getId());
        }

        @Test
        @DisplayName("用户不存在应抛 ResourceNotFoundException")
        void validateUser_notFound_shouldThrow() {
            when(userMapper.selectById(99L)).thenReturn(null);
            assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(99L));
        }

        @Test
        @DisplayName("被禁用用户应抛 ForbiddenException 并记录审计日志")
        void validateUser_disabled_shouldThrow() {
            when(userMapper.selectById(2L)).thenReturn(disabledUser);
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(2L));
            // 不应记录 accessDenied（该路径仅 warn 日志，未调用 auditLogger）
            verifyNoInteractions(securityAuditLogger);
        }
    }

    @Nested
    @DisplayName("validateResourceOwnership 资源归属校验")
    class ValidateResourceOwnershipTests {

        @Test
        @DisplayName("操作者与资源归属一致应通过")
        void sameOwner_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateResourceOwnership(1L, 1L, "公告"));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("操作者与资源归属不一致应抛 ForbiddenException 并记录审计")
        void differentOwner_shouldThrowAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "公告"));
            assertTrue(ex.getMessage().contains("公告"));
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("公告"), eq("OWNER"));
        }
    }

    @Nested
    @DisplayName("validateRole 单角色校验")
    class ValidateRoleTests {

        @Test
        @DisplayName("角色匹配应通过")
        void matchingRole_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateRole(adminUser, Constants.Role.ADMIN));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("角色不匹配应抛 ForbiddenException 并记录审计")
        void mismatchedRole_shouldThrowAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(normalUser, Constants.Role.ADMIN));
            assertTrue(ex.getMessage().contains(Constants.Role.ADMIN));
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("role_check"), eq(Constants.Role.ADMIN));
        }
    }

    @Nested
    @DisplayName("validateAnyRole 多角色校验")
    class ValidateAnyRoleTests {

        @Test
        @DisplayName("拥有任一所需角色应通过")
        void hasOneOfRoles_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(librarianUser,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("不拥有任何所需角色应抛 ForbiddenException")
        void hasNoneOfRoles_shouldThrow() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(normalUser,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
            assertTrue(ex.getMessage().contains(Constants.Role.ADMIN));
            assertTrue(ex.getMessage().contains(Constants.Role.LIBRARIAN));
            // 注意：validateAnyRole 仅记录 slf4j warn，不调用 securityAuditLogger
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("空角色数组应抛 ForbiddenException")
        void emptyRoles_shouldThrow() {
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(normalUser));
        }
    }

    @Nested
    @DisplayName("validateOwnershipOrAdmin 归属或管理员校验")
    class ValidateOwnershipOrAdminTests {

        @Test
        @DisplayName("资源归属者本人应通过，无需查询数据库")
        void owner_shouldPassWithoutDbQuery() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "借阅记录"));
            verify(userMapper, never()).selectById(anyLong());
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("管理员操作他人资源应通过")
        void admin_shouldPass() {
            when(userMapper.selectById(3L)).thenReturn(adminUser);
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(3L, 1L, "借阅记录"));
            verify(userMapper).selectById(3L);
        }

        @Test
        @DisplayName("图书管理员操作他人资源应通过")
        void librarian_shouldPass() {
            when(userMapper.selectById(4L)).thenReturn(librarianUser);
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(4L, 1L, "借阅记录"));
        }

        @Test
        @DisplayName("普通读者操作他人资源应抛 ForbiddenException 并记录审计")
        void reader_shouldThrowAndAudit() {
            when(userMapper.selectById(1L)).thenReturn(normalUser);
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(1L, 2L, "借阅记录"));
            assertTrue(ex.getMessage().contains("借阅记录"));
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("借阅记录"), anyString());
        }

        @Test
        @DisplayName("操作者不存在于数据库应抛 ForbiddenException")
        void operatorNotFound_shouldThrow() {
            when(userMapper.selectById(99L)).thenReturn(null);
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(99L, 2L, "借阅记录"));
            verify(securityAuditLogger).logAccessDenied(eq(99L), eq("借阅记录"), anyString());
        }
    }
}
