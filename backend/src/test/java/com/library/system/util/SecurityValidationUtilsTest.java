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
 * 该工具被多个 Service 用于集中执行权限校验（用户存在性、归属、角色）。
 * 一旦校验逻辑回归（例如把"非本人且非管理员"误判为通过），将直接造成越权访问。
 * </p>
 */
@DisplayName("SecurityValidationUtils 权限校验工具单元测试")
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
        normalUser.setUsername("reader1");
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
    class ValidateUserTest {

        @Test
        @DisplayName("存在的正常用户应返回 User 实体")
        void validateUser_normal_shouldReturnUser() {
            when(userMapper.selectById(1L)).thenReturn(normalUser);

            User result = securityValidationUtils.validateUser(1L);

            assertSame(normalUser, result);
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("用户不存在应抛 ResourceNotFoundException 并使用 READER_NOT_FOUND 错误码")
        void validateUser_notFound_shouldThrow() {
            when(userMapper.selectById(99L)).thenReturn(null);

            ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(99L));

            assertEquals(ErrorCode.READER_NOT_FOUND, ex.getErrorCode());
            // 不应触发访问拒绝审计
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("已禁用用户应抛 ForbiddenException 并使用 INSUFFICIENT_PERMISSION 错误码")
        void validateUser_disabled_shouldThrow() {
            when(userMapper.selectById(2L)).thenReturn(disabledUser);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(2L));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("锁定状态用户不应被判定为禁用（仅 DISABLED 才拒绝）")
        void validateUser_locked_shouldPass() {
            // 业务规则只对 DISABLED 报错；LOCKED 由账户锁定服务单独处理
            User lockedUser = new User();
            lockedUser.setId(5L);
            lockedUser.setUsername("locked");
            lockedUser.setRole(Constants.Role.READER);
            lockedUser.setStatus(Constants.UserStatus.LOCKED);
            when(userMapper.selectById(5L)).thenReturn(lockedUser);

            User result = securityValidationUtils.validateUser(5L);

            assertSame(lockedUser, result);
        }
    }

    @Nested
    @DisplayName("validateResourceOwnership 资源归属校验")
    class ValidateResourceOwnershipTest {

        @Test
        @DisplayName("操作者与资源所属用户一致应放行")
        void sameOwner_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateResourceOwnership(1L, 1L, "公告"));

            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("操作者与资源所属用户不一致应抛 ForbiddenException 并审计")
        void differentOwner_shouldThrowAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "公告"));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(1L, "公告", "OWNER");
        }

        @Test
        @DisplayName("资源名称应拼接进异常消息")
        void differentOwner_messageShouldContainResourceName() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "借阅记录"));

            assertTrue(ex.getMessage().contains("借阅记录"));
        }
    }

    @Nested
    @DisplayName("validateRole 单角色校验")
    class ValidateRoleTest {

        @Test
        @DisplayName("用户角色与所需角色一致应放行")
        void matchingRole_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateRole(adminUser, Constants.Role.ADMIN));

            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("用户角色与所需角色不一致应抛 ForbiddenException 并审计")
        void mismatchedRole_shouldThrowAndAudit() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(normalUser, Constants.Role.ADMIN));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(1L, "role_check", Constants.Role.ADMIN);
        }

        @Test
        @DisplayName("异常消息应包含所需角色名")
        void mismatchedRole_messageShouldContainRequiredRole() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(normalUser, Constants.Role.LIBRARIAN));

            assertTrue(ex.getMessage().contains(Constants.Role.LIBRARIAN));
        }
    }

    @Nested
    @DisplayName("validateAnyRole 多角色任一匹配校验")
    class ValidateAnyRoleTest {

        @Test
        @DisplayName("用户角色命中任一所需角色应放行")
        void matchesOneRole_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(adminUser,
                            Constants.Role.READER, Constants.Role.ADMIN));

            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("用户角色未命中任何所需角色应抛 ForbiddenException（注意：与 validateRole 不同，此方法不调用审计日志）")
        void matchesNone_shouldThrow() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(normalUser,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            // 注意：validateAnyRole 仅 log.warn，不像 validateRole 那样调用 securityAuditLogger.logAccessDenied。
            // 这里 pin 住该现状，未来若补齐审计调用，本断言会失败提示同步更新。
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("异常消息应包含所有所需角色列表")
        void matchesNone_messageShouldContainAllRoles() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(normalUser,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));

            assertTrue(ex.getMessage().contains(Constants.Role.ADMIN));
            assertTrue(ex.getMessage().contains(Constants.Role.LIBRARIAN));
        }

        @Test
        @DisplayName("传入单个角色且匹配应放行（可变参数边界）")
        void singleRoleMatches_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(librarianUser, Constants.Role.LIBRARIAN));
        }
    }

    @Nested
    @DisplayName("validateOwnershipOrAdmin 归属或管理员放行")
    class ValidateOwnershipOrAdminTest {

        @Test
        @DisplayName("操作者即资源所属者应直接放行，不查询数据库")
        void owner_shouldPassWithoutDb() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "公告"));

            verify(userMapper, never()).selectById(anyLong());
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("管理员操作他人资源应放行")
        void admin_shouldPass() {
            when(userMapper.selectById(3L)).thenReturn(adminUser);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(3L, 1L, "公告"));

            verify(userMapper).selectById(3L);
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("图书管理员操作他人资源应放行")
        void librarian_shouldPass() {
            when(userMapper.selectById(4L)).thenReturn(librarianUser);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(4L, 1L, "公告"));
        }

        @Test
        @DisplayName("非本人且非管理员/图书管理员应抛 ForbiddenException 并审计")
        void neitherOwnerNorAdmin_shouldThrowAndAudit() {
            when(userMapper.selectById(1L)).thenReturn(normalUser);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(1L, 2L, "公告"));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(1L, "公告",
                    Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN);
        }

        @Test
        @DisplayName("操作者不存在（selectById 返回 null）应抛 ForbiddenException，不NPE")
        void operatorNotFound_shouldThrowWithoutNpe() {
            when(userMapper.selectById(999L)).thenReturn(null);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(999L, 1L, "公告"));

            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(999L, "公告",
                    Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN);
        }
    }
}
