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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 安全验证工具类单元测试
 * <p>
 * SecurityValidationUtils 封装了用户存在性、禁用状态、资源归属、角色校验等
 * 权限关键判断，被多个 Service 共享调用。此前无任何测试覆盖，一旦分支被改反
 * （例如把 ADMIN 放行条件写错）将直接导致越权或误拒。本测试锁定每条分支。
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

    private User activeReader;
    private User disabledUser;
    private User adminUser;
    private User librarianUser;

    @BeforeEach
    void setUp() {
        activeReader = new User();
        activeReader.setId(1L);
        activeReader.setUsername("reader01");
        activeReader.setRole(Constants.Role.READER);
        activeReader.setStatus(Constants.UserStatus.NORMAL);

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

    // ============================== validateUser ==============================
    @Nested
    @DisplayName("validateUser 用户存在性与状态校验")
    class ValidateUserTests {

        @Test
        @DisplayName("用户不存在抛 ResourceNotFoundException")
        void validateUser_notFoundThrows() {
            when(userMapper.selectById(99L)).thenReturn(null);
            ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(99L));
            assertEquals(ErrorCode.READER_NOT_FOUND, ex.getErrorCode());
        }

        @Test
        @DisplayName("用户被禁用抛 ForbiddenException")
        void validateUser_disabledThrows() {
            when(userMapper.selectById(2L)).thenReturn(disabledUser);
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(2L));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
        }

        @Test
        @DisplayName("正常用户原样返回")
        void validateUser_normalReturnsUser() {
            when(userMapper.selectById(1L)).thenReturn(activeReader);
            User result = securityValidationUtils.validateUser(1L);
            assertSame(activeReader, result);
        }
    }

    // ============================== validateResourceOwnership ==============================
    @Nested
    @DisplayName("validateResourceOwnership 资源归属校验")
    class ValidateOwnershipTests {

        @Test
        @DisplayName("操作者即资源所有者放行且不记录审计")
        void validateOwnership_sameOwnerPasses() {
            securityValidationUtils.validateResourceOwnership(1L, 1L, "公告");
            verify(securityAuditLogger, never()).logAccessDenied(eq(1L), eq("公告"), eq("OWNER"));
        }

        @Test
        @DisplayName("非所有者抛 ForbiddenException 并记录 OWNER 审计")
        void validateOwnership_differentOwnerThrows() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "公告"));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("公告"), eq("OWNER"));
        }
    }

    // ============================== validateRole ==============================
    @Nested
    @DisplayName("validateRole 单角色校验")
    class ValidateRoleTests {

        @Test
        @DisplayName("角色匹配放行")
        void validateRole_matchPasses() {
            securityValidationUtils.validateRole(adminUser, Constants.Role.ADMIN);
            verify(securityAuditLogger, never())
                    .logAccessDenied(eq(3L), eq("role_check"), eq(Constants.Role.ADMIN));
        }

        @Test
        @DisplayName("角色不匹配抛异常并记录所需角色")
        void validateRole_mismatchThrows() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(activeReader, Constants.Role.ADMIN));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("role_check"), eq(Constants.Role.ADMIN));
        }
    }

    // ============================== validateAnyRole ==============================
    @Nested
    @DisplayName("validateAnyRole 多角色任一匹配校验")
    class ValidateAnyRoleTests {

        @Test
        @DisplayName("命中其中一个角色即放行")
        void validateAnyRole_hitOnePasses() {
            securityValidationUtils.validateAnyRole(librarianUser,
                    Constants.Role.ADMIN, Constants.Role.LIBRARIAN);
        }

        @Test
        @DisplayName("全部不命中抛异常")
        void validateAnyRole_noneMatchThrows() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(activeReader,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
        }

        @Test
        @DisplayName("空角色数组必然拒绝(读者无任何角色可匹配)")
        void validateAnyRole_emptyRolesThrows() {
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(activeReader));
        }
    }

    // ============================== validateOwnershipOrAdmin ==============================
    @Nested
    @DisplayName("validateOwnershipOrAdmin 归属或管理员放行")
    class ValidateOwnershipOrAdminTests {

        @Test
        @DisplayName("操作者即资源所有者放行且不查询数据库")
        void ownerPassesWithoutDbLookup() {
            securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "借阅记录");
            verify(userMapper, never()).selectById(eq(1L));
        }

        @Test
        @DisplayName("ADMIN 操作他人资源放行")
        void adminCanOperateOthersResource() {
            when(userMapper.selectById(3L)).thenReturn(adminUser);
            securityValidationUtils.validateOwnershipOrAdmin(3L, 1L, "借阅记录");
        }

        @Test
        @DisplayName("LIBRARIAN 操作他人资源放行")
        void librarianCanOperateOthersResource() {
            when(userMapper.selectById(4L)).thenReturn(librarianUser);
            securityValidationUtils.validateOwnershipOrAdmin(4L, 1L, "借阅记录");
        }

        @Test
        @DisplayName("普通读者操作他人资源抛异常并记录审计")
        void readerCannotOperateOthersResource() {
            when(userMapper.selectById(1L)).thenReturn(activeReader);
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(1L, 2L, "借阅记录"));
            assertEquals(ErrorCode.INSUFFICIENT_PERMISSION, ex.getErrorCode());
            verify(securityAuditLogger).logAccessDenied(eq(1L), eq("借阅记录"),
                    eq(Constants.Role.ADMIN + "/" + Constants.Role.LIBRARIAN));
        }

        @Test
        @DisplayName("操作者用户不存在抛异常(不因 null 放行)")
        void nonExistentOperatorThrows() {
            when(userMapper.selectById(999L)).thenReturn(null);
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(999L, 1L, "借阅记录"));
        }
    }
}
