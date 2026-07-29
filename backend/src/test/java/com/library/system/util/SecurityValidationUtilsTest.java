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
import org.mockito.Mock;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * SecurityValidationUtils 单元测试
 * <p>
 * 该工具类封装了系统内统一使用的权限校验逻辑（用户存在性、角色匹配、资源归属），
 * 被多个 Service 调用。任何回归都会直接导致越权访问或正常用户被拒，
 * 属于安全敏感的核心路径，必须有确定性的回归保护。
 * </p>
 *
 * <p>实现说明：SecurityAuditLogger 不使用 Mockito mock，原因有二：
 * <ol>
 *   <li>该类的 {@code logAccessDenied} 等方法只是写日志，对 SecurityValidationUtils
 *       的核心校验行为无影响，使用真实实例更接近生产行为；</li>
 *   <li>当前 Mockito 5.7.0 + byte-buddy 1.14.13 不支持 Java 25 的 inline mock，
 *       直接 mock 该类会抛 {@code Could not modify all classes}。</li>
 * </ol>
 * 这里通过 {@link TrackingSecurityAuditLogger} 子类捕获审计调用，保留可观测性。
 * </p>
 */
@DisplayName("SecurityValidationUtils 单元测试")
class SecurityValidationUtilsTest extends BaseTest {

    @Mock
    private UserMapper userMapper;

    private TrackingSecurityAuditLogger auditLogger;

    private SecurityValidationUtils securityValidationUtils;

    private User activeReader;
    private User activeAdmin;
    private User activeLibrarian;
    private User disabledUser;

    @BeforeEach
    void setUp() {
        auditLogger = new TrackingSecurityAuditLogger();
        // SecurityValidationUtils 使用 @RequiredArgsConstructor，可直接构造注入
        securityValidationUtils = new SecurityValidationUtils(userMapper, auditLogger);

        activeReader = new User();
        activeReader.setId(1L);
        activeReader.setUsername("reader01");
        activeReader.setRole(Constants.Role.READER);
        activeReader.setStatus(Constants.UserStatus.NORMAL);

        activeAdmin = new User();
        activeAdmin.setId(2L);
        activeAdmin.setUsername("admin01");
        activeAdmin.setRole(Constants.Role.ADMIN);
        activeAdmin.setStatus(Constants.UserStatus.NORMAL);

        activeLibrarian = new User();
        activeLibrarian.setId(3L);
        activeLibrarian.setUsername("librarian01");
        activeLibrarian.setRole(Constants.Role.LIBRARIAN);
        activeLibrarian.setStatus(Constants.UserStatus.NORMAL);

        disabledUser = new User();
        disabledUser.setId(4L);
        disabledUser.setUsername("disabled01");
        disabledUser.setRole(Constants.Role.READER);
        disabledUser.setStatus(Constants.UserStatus.DISABLED);
    }

    /** 捕获 SecurityAuditLogger 关键调用，便于在不 mock 的情况下验证审计行为 */
    static class TrackingSecurityAuditLogger extends SecurityAuditLogger {
        final List<String> accessDeniedCalls = new ArrayList<>();

        @Override
        public void logAccessDenied(Long userId, String resource, String requiredRole) {
            accessDeniedCalls.add(userId + "|" + resource + "|" + requiredRole);
        }
    }

    @Nested
    @DisplayName("validateUser 用户存在性与状态校验")
    class ValidateUserTests {

        @Test
        @DisplayName("用户存在且状态正常时应返回User实体且不记录审计日志")
        void validateUser_activeUser_returnsUser() {
            when(userMapper.selectById(1L)).thenReturn(activeReader);

            User result = securityValidationUtils.validateUser(1L);

            assertEquals(1L, result.getId());
            assertTrue(auditLogger.accessDeniedCalls.isEmpty());
        }

        @Test
        @DisplayName("用户不存在时应抛出ResourceNotFoundException且不写审计日志")
        void validateUser_userNotFound_throwsResourceNotFoundException() {
            when(userMapper.selectById(99L)).thenReturn(null);

            ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(99L));

            assertEquals(ErrorCode.READER_NOT_FOUND, ex.getErrorCode());
            assertTrue(auditLogger.accessDeniedCalls.isEmpty());
        }

        @Test
        @DisplayName("用户被禁用时应抛出ForbiddenException且不写ACCESS_DENIED审计日志")
        void validateUser_disabled_throwsForbiddenException() {
            when(userMapper.selectById(4L)).thenReturn(disabledUser);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(4L));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            // validateUser 不应调用 logAccessDenied（仅校验，非越权）
            assertTrue(auditLogger.accessDeniedCalls.isEmpty());
        }
    }

    @Nested
    @DisplayName("validateResourceOwnership 资源归属校验")
    class ValidateResourceOwnershipTests {

        @Test
        @DisplayName("操作者与资源属主一致时应直接通过且不写审计日志")
        void validateResourceOwnership_owner_passes() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateResourceOwnership(1L, 1L, "公告"));
            assertTrue(auditLogger.accessDeniedCalls.isEmpty());
        }

        @Test
        @DisplayName("操作者与资源属主不一致时应抛ForbiddenException并记录审计日志")
        void validateResourceOwnership_notOwner_throwsForbidden() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "公告"));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            assertEquals(1, auditLogger.accessDeniedCalls.size());
            assertEquals("1|公告|OWNER", auditLogger.accessDeniedCalls.get(0));
        }
    }

    @Nested
    @DisplayName("validateRole 角色校验")
    class ValidateRoleTests {

        @Test
        @DisplayName("用户角色与所需角色一致时应通过")
        void validateRole_matchingRole_passes() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateRole(activeAdmin, Constants.Role.ADMIN));
            assertTrue(auditLogger.accessDeniedCalls.isEmpty());
        }

        @Test
        @DisplayName("用户角色与所需角色不一致时应抛ForbiddenException并记录所需角色")
        void validateRole_mismatchingRole_throwsForbidden() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(activeReader, Constants.Role.ADMIN));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            assertEquals(1, auditLogger.accessDeniedCalls.size());
            assertEquals("1|role_check|" + Constants.Role.ADMIN,
                    auditLogger.accessDeniedCalls.get(0));
        }
    }

    @Nested
    @DisplayName("validateAnyRole 多角色校验")
    class ValidateAnyRoleTests {

        @Test
        @DisplayName("用户角色在所需角色列表中时应通过")
        void validateAnyRole_userHasOneOfRoles_passes() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(activeLibrarian,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
            assertTrue(auditLogger.accessDeniedCalls.isEmpty());
        }

        @Test
        @DisplayName("用户角色不在所需角色列表中时应抛ForbiddenException")
        void validateAnyRole_userHasNoneOfRoles_throwsForbidden() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(activeReader,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            // 注意：validateAnyRole 实现只通过 log.warn 记录，未调用 securityAuditLogger.logAccessDenied
            // （与 validateRole 不同，这是一个待改进的不一致点，但当前测试断言实际行为）
            assertTrue(auditLogger.accessDeniedCalls.isEmpty());
        }

        @Test
        @DisplayName("空角色数组时应抛ForbiddenException（无任何角色可匹配）")
        void validateAnyRole_emptyRoles_throwsForbidden() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(activeReader));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
        }
    }

    @Nested
    @DisplayName("validateOwnershipOrAdmin 归属或管理员校验")
    class ValidateOwnershipOrAdminTests {

        @Test
        @DisplayName("操作者即资源属主时应直接通过，不查询DB")
        void validateOwnershipOrAdmin_owner_passesWithoutDbLookup() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "借阅记录"));

            verify(userMapper, never()).selectById(anyLong());
            assertTrue(auditLogger.accessDeniedCalls.isEmpty());
        }

        @Test
        @DisplayName("非属主但拥有ADMIN角色时应通过")
        void validateOwnershipOrAdmin_admin_passes() {
            when(userMapper.selectById(2L)).thenReturn(activeAdmin);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(2L, 1L, "借阅记录"));

            verify(userMapper).selectById(eq(2L));
            assertTrue(auditLogger.accessDeniedCalls.isEmpty());
        }

        @Test
        @DisplayName("非属主但拥有LIBRARIAN角色时应通过")
        void validateOwnershipOrAdmin_librarian_passes() {
            when(userMapper.selectById(3L)).thenReturn(activeLibrarian);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(3L, 1L, "借阅记录"));

            verify(userMapper).selectById(eq(3L));
            assertTrue(auditLogger.accessDeniedCalls.isEmpty());
        }

        @Test
        @DisplayName("非属主且为普通读者时应抛ForbiddenException并记录审计日志")
        void validateOwnershipOrAdmin_readerNotOwner_throwsForbidden() {
            when(userMapper.selectById(1L)).thenReturn(activeReader);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(1L, 99L, "借阅记录"));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            assertEquals(1, auditLogger.accessDeniedCalls.size());
            assertEquals("1|借阅记录|" + Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN,
                    auditLogger.accessDeniedCalls.get(0));
        }

        @Test
        @DisplayName("非属主且DB中查不到操作者时应抛ForbiddenException（不NPE）")
        void validateOwnershipOrAdmin_operatorNotFound_throwsForbidden() {
            when(userMapper.selectById(99L)).thenReturn(null);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(99L, 1L, "借阅记录"));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            assertEquals(1, auditLogger.accessDeniedCalls.size());
            assertEquals("99|借阅记录|" + Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN,
                    auditLogger.accessDeniedCalls.get(0));
        }
    }
}
