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
 * <p>
 * 该工具类被多个 Service 注入用于用户存在性、资源归属、角色权限校验，
 * 任何回归都会直接导致越权或正常用户被拒。此前无任何直接测试覆盖。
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
        normalUser.setId(100L);
        normalUser.setUsername("reader1");
        normalUser.setRole(Constants.Role.READER);
        normalUser.setStatus(Constants.UserStatus.NORMAL);

        disabledUser = new User();
        disabledUser.setId(101L);
        disabledUser.setUsername("banned");
        disabledUser.setRole(Constants.Role.READER);
        disabledUser.setStatus(Constants.UserStatus.DISABLED);

        adminUser = new User();
        adminUser.setId(200L);
        adminUser.setUsername("admin");
        adminUser.setRole(Constants.Role.ADMIN);
        adminUser.setStatus(Constants.UserStatus.NORMAL);

        librarianUser = new User();
        librarianUser.setId(201L);
        librarianUser.setUsername("librarian");
        librarianUser.setRole(Constants.Role.LIBRARIAN);
        librarianUser.setStatus(Constants.UserStatus.NORMAL);
    }

    // ==================== validateUser ====================

    @Nested
    @DisplayName("validateUser 用户存在性与状态校验")
    class ValidateUserTests {

        @Test
        void validateUser_existingNormalUser_shouldReturnUser() {
            when(userMapper.selectById(100L)).thenReturn(normalUser);
            User result = securityValidationUtils.validateUser(100L);
            assertSame(normalUser, result);
        }

        @Test
        void validateUser_userNotFound_shouldThrowResourceNotFound() {
            when(userMapper.selectById(999L)).thenReturn(null);
            ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(999L));
            assertEquals(ErrorCode.READER_NOT_FOUND, ex.getErrorCode());
        }

        @Test
        void validateUser_disabledUser_shouldThrowForbidden() {
            when(userMapper.selectById(101L)).thenReturn(disabledUser);
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(101L));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
        }

        @Test
        void validateUser_lockedUser_shouldNotBeTreatedAsDisabled() {
            // 当前实现只拒绝 DISABLED，LOCKED 状态用户应被放行（解锁逻辑由调用方处理）
            User lockedUser = new User();
            lockedUser.setId(102L);
            lockedUser.setStatus(Constants.UserStatus.LOCKED);
            when(userMapper.selectById(102L)).thenReturn(lockedUser);
            assertDoesNotThrow(() -> securityValidationUtils.validateUser(102L));
        }
    }

    // ==================== validateResourceOwnership ====================

    @Nested
    @DisplayName("validateResourceOwnership 资源归属校验")
    class ValidateResourceOwnershipTests {

        @Test
        void validateResourceOwnership_sameUser_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateResourceOwnership(100L, 100L, "公告"));
            // 同一用户不应触发审计日志
            verify(securityAuditLogger, never()).logAccessDenied(anyLong(), anyString(), anyString());
        }

        @Test
        void validateResourceOwnership_differentUser_shouldThrowAndLog() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(100L, 200L, "公告"));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            // 关键回归点：越权尝试应触发安全审计日志
            verify(securityAuditLogger).logAccessDenied(eq(100L), eq("公告"), eq("OWNER"));
        }

        @Test
        void validateResourceOwnership_nullIds_shouldThrowNpe() {
            // 因 operatorId.equals(null) 在 Long 比较时不会进入 true 分支
            assertThrows(NullPointerException.class,
                    () -> securityValidationUtils.validateResourceOwnership(null, 100L, "公告"));
        }

        @Test
        void validateResourceOwnership_resourceUserIdNull_shouldThrowAndLog() {
            // operatorId.equals(null) -> false → 进入越权分支
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(100L, null, "公告"));
            verify(securityAuditLogger).logAccessDenied(eq(100L), eq("公告"), eq("OWNER"));
        }
    }

    // ==================== validateRole ====================

    @Nested
    @DisplayName("validateRole 单一角色校验")
    class ValidateRoleTests {

        @Test
        void validateRole_matchingRole_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateRole(adminUser, Constants.Role.ADMIN));
            verify(securityAuditLogger, never()).logAccessDenied(anyLong(), anyString(), anyString());
        }

        @Test
        void validateRole_mismatchedRole_shouldThrowAndLog() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(normalUser, Constants.Role.ADMIN));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(100L), eq("role_check"), eq(Constants.Role.ADMIN));
        }

        @Test
        void validateRole_userRoleNull_shouldThrow() {
            User user = new User();
            user.setId(1L);
            user.setRole(null);
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(user, Constants.Role.READER));
        }
    }

    // ==================== validateAnyRole ====================

    @Nested
    @DisplayName("validateAnyRole 多角色任一校验")
    class ValidateAnyRoleTests {

        @Test
        void validateAnyRole_userMatchesOne_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(adminUser,
                            Constants.Role.READER, Constants.Role.LIBRARIAN, Constants.Role.ADMIN));
        }

        @Test
        void validateAnyRole_noMatch_shouldThrowAndLogAllRoles() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(normalUser,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
            // 关键：错误消息中应包含所有候选角色，方便排查
            assertTrue(ex.getMessage().contains(Constants.Role.ADMIN));
            assertTrue(ex.getMessage().contains(Constants.Role.LIBRARIAN));
            verify(securityAuditLogger).logAccessDenied(eq(100L), eq("role_check"),
                    contains(Constants.Role.ADMIN));
        }

        @Test
        void validateAnyRole_emptyRolesArray_shouldThrow() {
            // 空角色数组等价于没有任何角色可匹配
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(adminUser));
        }
    }

    // ==================== validateOwnershipOrAdmin ====================

    @Nested
    @DisplayName("validateOwnershipOrAdmin 归属或管理员校验")
    class ValidateOwnershipOrAdminTests {

        @Test
        void validateOwnershipOrAdmin_sameOwner_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(100L, 100L, "借阅记录"));
            verify(userMapper, never()).selectById(anyLong());
        }

        @Test
        void validateOwnershipOrAdmin_admin_shouldPass() {
            when(userMapper.selectById(200L)).thenReturn(adminUser);
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(200L, 100L, "借阅记录"));
        }

        @Test
        void validateOwnershipOrAdmin_librarian_shouldPass() {
            when(userMapper.selectById(201L)).thenReturn(librarianUser);
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(201L, 100L, "借阅记录"));
        }

        @Test
        void validateOwnershipOrAdmin_readerAccessingOtherRecord_shouldThrowAndLog() {
            when(userMapper.selectById(100L)).thenReturn(normalUser);
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(100L, 200L, "借阅记录"));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(100L), eq("借阅记录"),
                    eq(Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN));
        }

        @Test
        void validateOwnershipOrAdmin_operatorNotFound_shouldThrow() {
            // 操作者不存在（被删除）时不应误判为通过
            when(userMapper.selectById(999L)).thenReturn(null);
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(999L, 100L, "借阅记录"));
        }

        @Test
        void validateOwnershipOrAdmin_operatorDisabledAdmin_shouldStillPass() {
            // 关键回归点：被禁用的管理员仍按角色允许通过——validateUser 由调用方先行调用
            User disabledAdmin = new User();
            disabledAdmin.setId(202L);
            disabledAdmin.setRole(Constants.Role.ADMIN);
            disabledAdmin.setStatus(Constants.UserStatus.DISABLED);
            when(userMapper.selectById(202L)).thenReturn(disabledAdmin);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(202L, 100L, "记录"));
        }
    }
}
