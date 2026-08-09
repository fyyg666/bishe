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

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/**
 * 安全验证工具单元测试
 *
 * 覆盖风险：SecurityValidationUtils 封装了全系统复用的权限校验（用户存在性/资源归属/角色校验），
 * 被多个 Service 在写操作前调用。其判定分支（归属、管理员放行、角色匹配）此前无任何覆盖，
 * 回归将直接造成越权读写或正常操作被误拒。
 *
 * 说明：审计日志通过手写 RecordingSecurityAuditLogger 桩记录调用，避免在较新 JDK 下 mock 具体类
 * （Mockito 内联 mock maker 对 SecurityAuditLogger 的字节码增强在此环境不可用）。
 */
@DisplayName("SecurityValidationUtils 单元测试")
class SecurityValidationUtilsTest extends BaseTest {

    @Mock
    private UserMapper userMapper;

    private RecordingSecurityAuditLogger auditLogger;
    private SecurityValidationUtils securityValidationUtils;

    private User activeUser;
    private User disabledUser;

    @BeforeEach
    void setUp() {
        auditLogger = new RecordingSecurityAuditLogger();
        securityValidationUtils = new SecurityValidationUtils(userMapper, auditLogger);

        activeUser = new User();
        activeUser.setId(100L);
        activeUser.setUsername("alice");
        activeUser.setRole(Constants.Role.READER);
        activeUser.setStatus(Constants.UserStatus.NORMAL);

        disabledUser = new User();
        disabledUser.setId(200L);
        disabledUser.setUsername("bob");
        disabledUser.setRole(Constants.Role.READER);
        disabledUser.setStatus(Constants.UserStatus.DISABLED);
    }

    /** 记录 logAccessDenied 调用的审计日志桩 */
    static class RecordingSecurityAuditLogger extends SecurityAuditLogger {
        final List<String> deniedCalls = new ArrayList<>();

        @Override
        public void logAccessDenied(Long userId, String resource, String requiredRole) {
            deniedCalls.add(userId + "|" + resource + "|" + requiredRole);
        }
    }

    @Nested
    @DisplayName("用户存在性与状态校验")
    class ValidateUserTests {

        @Test
        @DisplayName("用户存在且正常 - 返回用户")
        void validateUser_normal_shouldReturnUser() {
            when(userMapper.selectById(100L)).thenReturn(activeUser);

            User result = securityValidationUtils.validateUser(100L);

            assertSame(activeUser, result);
            assertTrue(auditLogger.deniedCalls.isEmpty());
        }

        @Test
        @DisplayName("用户不存在 - 抛出 ResourceNotFoundException")
        void validateUser_notFound_shouldThrow() {
            when(userMapper.selectById(999L)).thenReturn(null);

            assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(999L));
        }

        @Test
        @DisplayName("用户已禁用 - 抛出 ForbiddenException")
        void validateUser_disabled_shouldThrow() {
            when(userMapper.selectById(200L)).thenReturn(disabledUser);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(200L));
        }
    }

    @Nested
    @DisplayName("资源归属校验")
    class ValidateResourceOwnershipTests {

        @Test
        @DisplayName("操作者即资源所有者 - 通过且不记审计")
        void validateResourceOwnership_owner_shouldPass() {
            securityValidationUtils.validateResourceOwnership(100L, 100L, "公告");

            assertTrue(auditLogger.deniedCalls.isEmpty());
        }

        @Test
        @DisplayName("非所有者 - 抛出 ForbiddenException 并记审计(OWNER)")
        void validateResourceOwnership_notOwner_shouldThrowAndAudit() {
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(100L, 200L, "公告"));

            assertEquals(1, auditLogger.deniedCalls.size());
            assertEquals("100|公告|OWNER", auditLogger.deniedCalls.get(0));
        }
    }

    @Nested
    @DisplayName("单角色校验")
    class ValidateRoleTests {

        @Test
        @DisplayName("角色匹配 - 通过且不记审计")
        void validateRole_match_shouldPass() {
            securityValidationUtils.validateRole(activeUser, Constants.Role.READER);

            assertTrue(auditLogger.deniedCalls.isEmpty());
        }

        @Test
        @DisplayName("角色不匹配 - 抛出 ForbiddenException 并记审计(role_check/ADMIN)")
        void validateRole_mismatch_shouldThrowAndAudit() {
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(activeUser, Constants.Role.ADMIN));

            assertEquals(1, auditLogger.deniedCalls.size());
            assertEquals("100|role_check|ADMIN", auditLogger.deniedCalls.get(0));
        }
    }

    @Nested
    @DisplayName("多角色校验")
    class ValidateAnyRoleTests {

        @Test
        @DisplayName("命中其中一个角色 - 通过")
        void validateAnyRole_matchOne_shouldPass() {
            securityValidationUtils.validateAnyRole(activeUser, Constants.Role.ADMIN, Constants.Role.READER);

            assertTrue(auditLogger.deniedCalls.isEmpty());
        }

        @Test
        @DisplayName("全部不命中 - 抛出 ForbiddenException")
        void validateAnyRole_matchNone_shouldThrow() {
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(activeUser,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));

            // validateAnyRole 仅 log.warn，不走安全审计日志（与 validateRole 不同）
            assertTrue(auditLogger.deniedCalls.isEmpty());
        }
    }

    @Nested
    @DisplayName("归属或管理员放行校验")
    class ValidateOwnershipOrAdminTests {

        @Test
        @DisplayName("操作者即资源所有者 - 直接通过，不查操作者")
        void validateOwnershipOrAdmin_owner_shouldPassWithoutLookup() {
            securityValidationUtils.validateOwnershipOrAdmin(100L, 100L, "借阅记录");

            assertTrue(auditLogger.deniedCalls.isEmpty());
        }

        @Test
        @DisplayName("非所有者但为 ADMIN - 通过")
        void validateOwnershipOrAdmin_admin_shouldPass() {
            User admin = new User();
            admin.setId(300L);
            admin.setRole(Constants.Role.ADMIN);
            when(userMapper.selectById(300L)).thenReturn(admin);

            securityValidationUtils.validateOwnershipOrAdmin(300L, 100L, "借阅记录");

            assertTrue(auditLogger.deniedCalls.isEmpty());
        }

        @Test
        @DisplayName("非所有者但为 LIBRARIAN - 通过")
        void validateOwnershipOrAdmin_librarian_shouldPass() {
            User librarian = new User();
            librarian.setId(400L);
            librarian.setRole(Constants.Role.LIBRARIAN);
            when(userMapper.selectById(400L)).thenReturn(librarian);

            securityValidationUtils.validateOwnershipOrAdmin(400L, 100L, "借阅记录");

            assertTrue(auditLogger.deniedCalls.isEmpty());
        }

        @Test
        @DisplayName("非所有者且为普通读者 - 抛出 ForbiddenException 并记审计(ADMIN/LIBRARIAN)")
        void validateOwnershipOrAdmin_readerNotOwner_shouldThrowAndAudit() {
            when(userMapper.selectById(100L)).thenReturn(activeUser);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(100L, 200L, "借阅记录"));

            assertEquals(1, auditLogger.deniedCalls.size());
            assertEquals("100|借阅记录|" + Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN,
                    auditLogger.deniedCalls.get(0));
        }

        @Test
        @DisplayName("非所有者且操作者不存在 - 抛出 ForbiddenException")
        void validateOwnershipOrAdmin_operatorNotFound_shouldThrow() {
            when(userMapper.selectById(999L)).thenReturn(null);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(999L, 100L, "借阅记录"));
        }
    }
}
