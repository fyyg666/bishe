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
import org.mockito.InjectMocks;
import org.mockito.Mock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * {@link SecurityValidationUtils} 单元测试。
 * <p>
 * 该组件封装权限校验、资源归属校验与角色校验，被多个 Service 用于消除重复的权限检查代码，
 * 属下游使用广泛的安全核心逻辑。一旦回归将导致越权访问，风险极高。
 * 本测试覆盖每个校验方法的通过/拒绝路径及审计日志副作用。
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

    private User activeUser;
    private User disabledUser;
    private User adminUser;
    private User librarianUser;
    private User readerUser;

    @BeforeEach
    void setUp() {
        activeUser = new User();
        activeUser.setId(1L);
        activeUser.setUsername("active");
        activeUser.setRole(Constants.Role.READER);
        activeUser.setStatus(Constants.UserStatus.NORMAL);
        activeUser.setDeleted(0);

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
        readerUser.setId(12L);
        readerUser.setUsername("reader");
        readerUser.setRole(Constants.Role.READER);
        readerUser.setStatus(Constants.UserStatus.NORMAL);
    }

    // ==================== validateUser ====================

    @Nested
    @DisplayName("validateUser 验证用户存在且未禁用")
    class ValidateUserTests {

        @Test
        @DisplayName("用户存在且状态正常 - 返回用户实体")
        void validateUser_normal_shouldReturnUser() {
            when(userMapper.selectById(1L)).thenReturn(activeUser);

            User result = securityValidationUtils.validateUser(1L);

            assertSame(activeUser, result);
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("用户不存在 - 抛 ResourceNotFoundException")
        void validateUser_notExists_shouldThrow() {
            when(userMapper.selectById(999L)).thenReturn(null);

            ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(999L));
            assertEquals(ErrorCode.READER_NOT_FOUND, ex.getErrorCode());
        }

        @Test
        @DisplayName("用户已被禁用 - 抛 ForbiddenException")
        void validateUser_disabled_shouldThrow() {
            when(userMapper.selectById(2L)).thenReturn(disabledUser);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(2L));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
        }
    }

    // ==================== validateResourceOwnership ====================

    @Nested
    @DisplayName("validateResourceOwnership 资源归属校验")
    class ValidateOwnershipTests {

        @Test
        @DisplayName("操作者即资源归属者 - 校验通过，不记录审计日志")
        void validateResourceOwnership_sameOwner_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateResourceOwnership(1L, 1L, "公告"));

            verifyNoInteractions(securityAuditLogger, userMapper);
        }

        @Test
        @DisplayName("操作者非资源归属者 - 抛 ForbiddenException 并记录访问拒绝审计")
        void validateResourceOwnership_differentOwner_shouldThrowAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "公告"));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("公告"), eq("OWNER"));
        }

        @Test
        @DisplayName("Long 型 ID 为 null 时不抛 NPE - operatorId.equals(null) 返回 false 走拒绝分支")
        void validateResourceOwnership_nullResourceUserId_shouldThrow() {
            // operatorId.equals(null) → false，进入拒绝分支
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, null, "公告"));
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("公告"), eq("OWNER"));
        }
    }

    // ==================== validateRole ====================

    @Nested
    @DisplayName("validateRole 单角色校验")
    class ValidateRoleTests {

        @Test
        @DisplayName("角色匹配 - 校验通过")
        void validateRole_match_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateRole(adminUser, Constants.Role.ADMIN));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("角色不匹配 - 抛 ForbiddenException 并记录审计")
        void validateRole_mismatch_shouldThrowAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(readerUser, Constants.Role.ADMIN));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(12L), eq("role_check"), eq(Constants.Role.ADMIN));
        }
    }

    // ==================== validateAnyRole ====================

    @Nested
    @DisplayName("validateAnyRole 多角色任一匹配校验")
    class ValidateAnyRoleTests {

        @Test
        @DisplayName("匹配第一个角色 - 校验通过")
        void validateAnyRole_matchFirst_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(adminUser,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("匹配后续角色 - 校验通过")
        void validateAnyRole_matchSecond_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(librarianUser,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("无任何角色匹配 - 抛 ForbiddenException 并记录审计")
        void validateAnyRole_noMatch_shouldThrowAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(readerUser,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(12L), eq("role_check"),
                    eq(Constants.Role.ADMIN + ", " + Constants.Role.LIBRARIAN));
        }

        @Test
        @DisplayName("空角色数组 - 拒绝并记录审计")
        void validateAnyRole_emptyRoles_shouldThrow() {
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(readerUser));
            verify(securityAuditLogger).logAccessDenied(eq(12L), eq("role_check"), eq(""));
        }
    }

    // ==================== validateOwnershipOrAdmin ====================

    @Nested
    @DisplayName("validateOwnershipOrAdmin 归属或管理员校验")
    class ValidateOwnershipOrAdminTests {

        @Test
        @DisplayName("操作者即归属者 - 直接通过，不查询用户表")
        void ownerIsOperator_shouldPassWithoutDbLookup() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "借阅记录"));

            verify(userMapper, never()).selectById(anyLong());
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("操作者为 ADMIN - 通过")
        void adminOperator_shouldPass() {
            when(userMapper.selectById(10L)).thenReturn(adminUser);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(10L, 1L, "借阅记录"));

            verify(userMapper).selectById(10L);
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("操作者为 LIBRARIAN - 通过")
        void librarianOperator_shouldPass() {
            when(userMapper.selectById(11L)).thenReturn(librarianUser);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(11L, 1L, "借阅记录"));

            verify(userMapper).selectById(11L);
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("操作者为普通读者且非归属者 - 抛 ForbiddenException 并记录审计")
        void readerOperatorNotOwner_shouldThrowAndAudit() {
            when(userMapper.selectById(12L)).thenReturn(readerUser);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(12L, 1L, "借阅记录"));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(12L), eq("借阅记录"),
                    eq(Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN));
        }

        @Test
        @DisplayName("操作者在用户表中不存在 - 抛 ForbiddenException（不抛 NPE）")
        void operatorNotFound_shouldThrowForbiddenNotNpe() {
            when(userMapper.selectById(99L)).thenReturn(null);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(99L, 1L, "借阅记录"));

            verify(securityAuditLogger).logAccessDenied(eq(99L), eq("借阅记录"),
                    eq(Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN));
        }
    }
}
