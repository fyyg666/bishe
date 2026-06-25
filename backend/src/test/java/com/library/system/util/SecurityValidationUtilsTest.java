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
 * {@link SecurityValidationUtils} 单元测试
 * <p>
 * 该工具被多个 Service（借阅、座位、读者、赔偿等）共享用于权限校验，是水平越权防御的核心入口。
 * 一旦 {@code validateResourceOwnership} / {@code validateOwnershipOrAdmin} 回归（例如把 equals 写反、
 * 漏掉管理员放行分支），将直接导致水平越权或垂直越权漏洞。本测试锁定每条判定分支。
 * <p>
 * 采用 Mockito 隔离 UserMapper 与 SecurityAuditLogger，与 {@code DefectExposureTest} 保持一致的风格。
 */
@DisplayName("SecurityValidationUtils — 权限/归属校验分支")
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
        librarianUser.setId(11L);
        librarianUser.setUsername("librarian");
        librarianUser.setRole(Constants.Role.LIBRARIAN);
        librarianUser.setStatus(Constants.UserStatus.NORMAL);

        disabledUser = new User();
        disabledUser.setId(2L);
        disabledUser.setUsername("disabled");
        disabledUser.setRole(Constants.Role.READER);
        disabledUser.setStatus(Constants.UserStatus.DISABLED);
    }

    // ==================== validateUser ====================
    @Nested
    @DisplayName("validateUser 用户存在性与状态校验")
    class ValidateUser {

        @Test
        @DisplayName("用户存在且状态正常：返回 User 实体")
        void validateUser_normal_returnUser() {
            when(userMapper.selectById(1L)).thenReturn(normalReader);
            User result = securityValidationUtils.validateUser(1L);
            assertNotNull(result);
            assertEquals(1L, result.getId());
        }

        @Test
        @DisplayName("用户不存在：抛 ResourceNotFoundException(READER_NOT_FOUND)")
        void validateUser_notFound_throw() {
            when(userMapper.selectById(999L)).thenReturn(null);
            ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(999L));
            assertEquals(ErrorCode.READER_NOT_FOUND, ex.getErrorCode());
        }

        @Test
        @DisplayName("用户被禁用：抛 ForbiddenException(INSUFFICIENT_PERMISSION)")
        void validateUser_disabled_throw() {
            when(userMapper.selectById(2L)).thenReturn(disabledUser);
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(2L));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
        }

        @Test
        @DisplayName("用户锁定状态(LOCKED)：非DISABLED，应放行返回用户")
        void validateUser_lockedStatus_passThrough() {
            // 仅 DISABLED 被拦截，LOCKED 等其他状态不在此处校验
            User lockedUser = new User();
            lockedUser.setId(3L);
            lockedUser.setStatus(Constants.UserStatus.LOCKED);
            when(userMapper.selectById(3L)).thenReturn(lockedUser);
            User result = securityValidationUtils.validateUser(3L);
            assertNotNull(result);
        }
    }

    // ==================== validateResourceOwnership ====================
    @Nested
    @DisplayName("validateResourceOwnership 资源归属校验")
    class ValidateResourceOwnership {

        @Test
        @DisplayName("操作者即资源归属者：放行，不记录审计")
        void validateResourceOwnership_sameOwner_pass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateResourceOwnership(1L, 1L, "借阅记录"));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("操作者非资源归属者：抛 ForbiddenException 并记录审计")
        void validateResourceOwnership_differentOwner_throwAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "借阅记录"));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("借阅记录"), eq("OWNER"));
        }
    }

    // ==================== validateRole ====================
    @Nested
    @DisplayName("validateRole 单角色校验")
    class ValidateRole {

        @Test
        @DisplayName("角色匹配：放行，不记录审计")
        void validateRole_match_pass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateRole(adminUser, Constants.Role.ADMIN));
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("角色不匹配：抛 ForbiddenException 并记录审计")
        void validateRole_mismatch_throwAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(normalReader, Constants.Role.ADMIN));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("role_check"), eq(Constants.Role.ADMIN));
        }
    }

    // ==================== validateAnyRole ====================
    @Nested
    @DisplayName("validateAnyRole 多角色之一校验")
    class ValidateAnyRole {

        @Test
        @DisplayName("匹配其中一个角色：放行")
        void validateAnyRole_oneMatch_pass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(librarianUser,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
        }

        @Test
        @DisplayName("全部不匹配：抛 ForbiddenException")
        void validateAnyRole_noneMatch_throw() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(normalReader,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
        }

        @Test
        @DisplayName("空角色列表：读者不匹配，抛 ForbiddenException")
        void validateAnyRole_emptyRoles_readerThrows() {
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(normalReader));
        }
    }

    // ==================== validateOwnershipOrAdmin ====================
    @Nested
    @DisplayName("validateOwnershipOrAdmin 归属或管理员放行")
    class ValidateOwnershipOrAdmin {

        @Test
        @DisplayName("操作者即归属者：放行，不查询DB，不记录审计")
        void ownershipOrAdmin_sameOwner_pass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "借阅记录"));
            verifyNoInteractions(userMapper);
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("操作者为 ADMIN：放行")
        void ownershipOrAdmin_admin_pass() {
            when(userMapper.selectById(10L)).thenReturn(adminUser);
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(10L, 1L, "借阅记录"));
        }

        @Test
        @DisplayName("操作者为 LIBRARIAN：放行")
        void ownershipOrAdmin_librarian_pass() {
            when(userMapper.selectById(11L)).thenReturn(librarianUser);
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(11L, 1L, "借阅记录"));
        }

        @Test
        @DisplayName("操作者为普通读者且非归属者：抛 ForbiddenException 并记录审计")
        void ownershipOrAdmin_readerNotOwner_throwAndAudit() {
            when(userMapper.selectById(1L)).thenReturn(normalReader);
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(1L, 2L, "借阅记录"));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("借阅记录"),
                    eq(Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN));
        }

        @Test
        @DisplayName("操作者不存在(selectById返回null)：抛 ForbiddenException")
        void ownershipOrAdmin_operatorNotFound_throw() {
            when(userMapper.selectById(99L)).thenReturn(null);
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(99L, 2L, "借阅记录"));
            verify(securityAuditLogger).logAccessDenied(eq(99L), eq("借阅记录"),
                    eq(Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN));
        }
    }
}
