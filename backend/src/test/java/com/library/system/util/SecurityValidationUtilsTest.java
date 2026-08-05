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
 * SecurityValidationUtils 单元测试
 *
 * 覆盖风险点：
 * - 权限校验工具被多个 Service 调用（借阅/赔偿/座位/读者等），是水平越权防护的核心
 * - validateOwnershipOrAdmin 的三路分支（owner / admin / librarian / 拒绝）此前无测试
 * - validateAnyRole 的可变参数匹配逻辑此前无测试
 * - 错误的角色判断会导致越权或正常用户被拒，回归风险高
 */
@DisplayName("SecurityValidationUtils 权限校验工具测试")
class SecurityValidationUtilsTest extends BaseTest {

    @Mock
    private UserMapper userMapper;

    @Mock
    private SecurityAuditLogger securityAuditLogger;

    @InjectMocks
    private SecurityValidationUtils securityValidationUtils;

    private User normalReader;
    private User adminUser;
    private User librarianUser;
    private User disabledUser;

    @BeforeEach
    void setUp() {
        normalReader = new User();
        normalReader.setId(1L);
        normalReader.setUsername("reader1");
        normalReader.setRole(Constants.Role.READER);
        normalReader.setStatus(Constants.UserStatus.NORMAL);

        adminUser = new User();
        adminUser.setId(10L);
        adminUser.setUsername("admin");
        adminUser.setRole(Constants.Role.ADMIN);
        adminUser.setStatus(Constants.UserStatus.NORMAL);

        librarianUser = new User();
        librarianUser.setId(20L);
        librarianUser.setUsername("librarian");
        librarianUser.setRole(Constants.Role.LIBRARIAN);
        librarianUser.setStatus(Constants.UserStatus.NORMAL);

        disabledUser = new User();
        disabledUser.setId(30L);
        disabledUser.setUsername("disabled");
        disabledUser.setRole(Constants.Role.READER);
        disabledUser.setStatus(Constants.UserStatus.DISABLED);
    }

    // ========================================================================
    // validateUser
    // ========================================================================
    @Nested
    @DisplayName("validateUser 验证用户存在且未禁用")
    class ValidateUserTests {

        @Test
        @DisplayName("正常用户应返回User实体")
        void validateUser_normal_returnsUser() {
            when(userMapper.selectById(1L)).thenReturn(normalReader);
            User result = securityValidationUtils.validateUser(1L);
            assertNotNull(result);
            assertEquals(1L, result.getId());
        }

        @Test
        @DisplayName("用户不存在应抛 ResourceNotFoundException")
        void validateUser_notFound_throwsResourceNotFound() {
            when(userMapper.selectById(999L)).thenReturn(null);
            ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(999L));
            assertEquals(ErrorCode.READER_NOT_FOUND, ex.getErrorCode());
        }

        @Test
        @DisplayName("已禁用用户应抛 ForbiddenException")
        void validateUser_disabled_throwsForbidden() {
            when(userMapper.selectById(30L)).thenReturn(disabledUser);
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(30L));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
        }

        @Test
        @DisplayName("LOCKED 状态用户不视为禁用，应正常返回")
        void validateUser_lockedStatus_returnsUser() {
            User lockedUser = new User();
            lockedUser.setId(40L);
            lockedUser.setStatus(Constants.UserStatus.LOCKED);
            when(userMapper.selectById(40L)).thenReturn(lockedUser);
            User result = securityValidationUtils.validateUser(40L);
            assertNotNull(result);
        }
    }

    // ========================================================================
    // validateResourceOwnership
    // ========================================================================
    @Nested
    @DisplayName("validateResourceOwnership 资源归属校验")
    class ValidateResourceOwnershipTests {

        @Test
        @DisplayName("操作者与资源所有者ID相同：通过，不记录审计日志")
        void sameOwner_passes_noAuditLog() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateResourceOwnership(1L, 1L, "预约"));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("操作者与资源所有者ID不同：抛 ForbiddenException 并记录审计日志")
        void differentOwner_throwsForbidden_logsAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "预约"));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(1L, "预约", "OWNER");
        }
    }

    // ========================================================================
    // validateRole
    // ========================================================================
    @Nested
    @DisplayName("validateRole 单角色校验")
    class ValidateRoleTests {

        @Test
        @DisplayName("角色匹配：通过，不记录审计日志")
        void matchingRole_passes() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateRole(adminUser, Constants.Role.ADMIN));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("角色不匹配：抛 ForbiddenException 并记录审计日志")
        void nonMatchingRole_throwsForbidden() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(normalReader, Constants.Role.ADMIN));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            assertTrue(ex.getMessage().contains(Constants.Role.ADMIN));
            verify(securityAuditLogger).logAccessDenied(1L, "role_check", Constants.Role.ADMIN);
        }
    }

    // ========================================================================
    // validateAnyRole
    // ========================================================================
    @Nested
    @DisplayName("validateAnyRole 多角色任一匹配校验")
    class ValidateAnyRoleTests {

        @Test
        @DisplayName("匹配第一个角色：通过")
        void matchesFirstRole_passes() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(adminUser, Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
        }

        @Test
        @DisplayName("匹配后续角色：通过")
        void matchesSecondRole_passes() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(librarianUser, Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
        }

        @Test
        @DisplayName("不匹配任何角色：抛 ForbiddenException")
        void matchesNone_throwsForbidden() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(normalReader, Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            // 注意：当前 validateAnyRole 实现与 validateRole 行为不一致——
            // validateRole 在权限不足时会调用 securityAuditLogger.logAccessDenied，
            // 而 validateAnyRole 不会。此处显式断言该现状，若后续统一行为需同步更新本断言。
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("空角色数组：抛 ForbiddenException（边界）")
        void emptyRoles_throwsForbidden() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(normalReader));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
        }
    }

    // ========================================================================
    // validateOwnershipOrAdmin
    // ========================================================================
    @Nested
    @DisplayName("validateOwnershipOrAdmin 归属或管理员校验")
    class ValidateOwnershipOrAdminTests {

        @Test
        @DisplayName("操作者即资源所有者：通过，不查询UserMapper")
        void owner_passes_noMapperCall() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "借阅记录"));
            verify(userMapper, never()).selectById(anyLong());
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("管理员操作他人资源：通过")
        void admin_passes() {
            when(userMapper.selectById(10L)).thenReturn(adminUser);
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(10L, 1L, "借阅记录"));
            verify(securityAuditLogger, never()).logAccessDenied(anyLong(), anyString(), anyString());
        }

        @Test
        @DisplayName("图书管理员操作他人资源：通过")
        void librarian_passes() {
            when(userMapper.selectById(20L)).thenReturn(librarianUser);
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(20L, 1L, "借阅记录"));
        }

        @Test
        @DisplayName("普通读者操作他人资源：抛 ForbiddenException")
        void reader_throwsForbidden() {
            when(userMapper.selectById(1L)).thenReturn(normalReader);
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(1L, 2L, "借阅记录"));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger)
                    .logAccessDenied(eq(1L), eq("借阅记录"), contains(Constants.Role.ADMIN));
        }

        @Test
        @DisplayName("操作者不存在（selectById返回null）：抛 ForbiddenException")
        void operatorNotFound_throwsForbidden() {
            when(userMapper.selectById(999L)).thenReturn(null);
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(999L, 1L, "借阅记录"));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger)
                    .logAccessDenied(eq(999L), eq("借阅记录"), anyString());
        }
    }
}
