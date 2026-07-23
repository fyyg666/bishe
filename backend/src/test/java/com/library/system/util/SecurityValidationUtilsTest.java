package com.library.system.util;

import com.library.system.base.BaseTest;
import com.library.system.common.Constants;
import com.library.system.entity.User;
import com.library.system.exception.ForbiddenException;
import com.library.system.exception.ResourceNotFoundException;
import com.library.system.mapper.UserMapper;
import com.library.system.security.SecurityAuditLogger;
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
 *
 * <p>该组件封装了所有 Service 层共用的权限校验逻辑（用户存在性/禁用态、资源归属、
 * 角色匹配、管理员越权），是下游被广泛调用的核心鉴权工具。任一分支错判都会
 * 直接导致越权访问或合法用户被误拒，因此每条鉴权路径都需要确定性覆盖。</p>
 */
@DisplayName("SecurityValidationUtils 权限校验测试")
class SecurityValidationUtilsTest extends BaseTest {

    @Mock
    private UserMapper userMapper;

    @Mock
    private SecurityAuditLogger securityAuditLogger;

    @InjectMocks
    private SecurityValidationUtils securityValidationUtils;

    private User activeReader() {
        User u = new User();
        u.setId(10L);
        u.setUsername("reader01");
        u.setRole(Constants.Role.READER);
        u.setStatus(Constants.UserStatus.NORMAL);
        return u;
    }

    // ========================================================================
    // 1. validateUser
    // ========================================================================
    @Nested
    @DisplayName("validateUser: 用户存在性与禁用态校验")
    class ValidateUserTests {

        @Test
        @DisplayName("正常用户 -> 返回 User 实体")
        void validateUser_normalReturnsUser() {
            User user = activeReader();
            when(userMapper.selectById(10L)).thenReturn(user);

            User result = securityValidationUtils.validateUser(10L);

            assertSame(user, result);
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("用户不存在 -> 抛 ResourceNotFoundException")
        void validateUser_notFoundThrows() {
            when(userMapper.selectById(999L)).thenReturn(null);

            assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(999L));
        }

        @Test
        @DisplayName("用户已禁用 -> 抛 ForbiddenException（鉴权失败，非未找到）")
        void validateUser_disabledThrowsForbidden() {
            User disabled = activeReader();
            disabled.setStatus(Constants.UserStatus.DISABLED);
            when(userMapper.selectById(10L)).thenReturn(disabled);

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(10L));
            assertEquals("用户已被禁用", ex.getMessage());
        }
    }

    // ========================================================================
    // 2. validateResourceOwnership
    // ========================================================================
    @Nested
    @DisplayName("validateResourceOwnership: 资源归属校验")
    class ValidateOwnershipTests {

        @Test
        @DisplayName("操作者即资源归属人 -> 放行，不记录审计")
        void validateResourceOwnership_sameOwnerAllowed() {
            securityValidationUtils.validateResourceOwnership(10L, 10L, "借阅记录");

            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("非归属人 -> 抛 ForbiddenException 并记录审计")
        void validateResourceOwnership_differentOwnerThrows() {
            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(10L, 20L, "借阅记录"));

            assertEquals("无权操作此借阅记录", ex.getMessage());
            verify(securityAuditLogger).logAccessDenied(eq(10L), eq("借阅记录"), eq("OWNER"));
        }
    }

    // ========================================================================
    // 3. validateRole / validateAnyRole
    // ========================================================================
    @Nested
    @DisplayName("validateRole / validateAnyRole: 角色匹配校验")
    class ValidateRoleTests {

        @Test
        @DisplayName("角色完全匹配 -> 放行")
        void validateRole_matchAllowed() {
            User user = activeReader();
            securityValidationUtils.validateRole(user, Constants.Role.READER);
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("角色不匹配 -> 抛 ForbiddenException 并记录所需角色")
        void validateRole_mismatchThrows() {
            User user = activeReader();

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(user, Constants.Role.ADMIN));

            assertEquals("需要ADMIN权限", ex.getMessage());
            verify(securityAuditLogger).logAccessDenied(eq(10L), eq("role_check"), eq("ADMIN"));
        }

        @Test
        @DisplayName("任意角色之一匹配 -> 放行（其余角色不再校验）")
        void validateAnyRole_oneMatchAllowed() {
            User user = activeReader();
            securityValidationUtils.validateAnyRole(user, Constants.Role.ADMIN, Constants.Role.READER);
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("全部不匹配 -> 抛 ForbiddenException，消息含候选角色列表")
        void validateAnyRole_noneMatchThrows() {
            User user = activeReader();

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(user, Constants.Role.ADMIN, Constants.Role.LIBRARIAN));

            assertTrue(ex.getMessage().contains("ADMIN"), ex.getMessage());
            assertTrue(ex.getMessage().contains("LIBRARIAN"), ex.getMessage());
            verify(securityAuditLogger).logAccessDenied(eq(10L), eq("role_check"),
                    eq("ADMIN, LIBRARIAN"));
        }
    }

    // ========================================================================
    // 4. validateOwnershipOrAdmin
    // ========================================================================
    @Nested
    @DisplayName("validateOwnershipOrAdmin: 归属人或管理员越权校验")
    class ValidateOwnershipOrAdminTests {

        @Test
        @DisplayName("归属人 -> 放行，不查询角色")
        void ownershipOrAdmin_ownerAllowedWithoutLookup() {
            securityValidationUtils.validateOwnershipOrAdmin(10L, 10L, "预约");

            verify(userMapper, never()).selectById(anyLong());
            verifyNoInteractions(securityAuditLogger);
        }

        @Test
        @DisplayName("管理员越权 -> 放行")
        void ownershipOrAdmin_adminAllowed() {
            User admin = activeReader();
            admin.setRole(Constants.Role.ADMIN);
            when(userMapper.selectById(10L)).thenReturn(admin);

            securityValidationUtils.validateOwnershipOrAdmin(10L, 20L, "预约");

            verify(securityAuditLogger, never()).logAccessDenied(anyLong(), anyString(), anyString());
        }

        @Test
        @DisplayName("图书管理员越权 -> 放行")
        void ownershipOrAdmin_librarianAllowed() {
            User librarian = activeReader();
            librarian.setRole(Constants.Role.LIBRARIAN);
            when(userMapper.selectById(10L)).thenReturn(librarian);

            securityValidationUtils.validateOwnershipOrAdmin(10L, 20L, "预约");
        }

        @Test
        @DisplayName("普通读者越权 -> 抛 ForbiddenException 并记录审计")
        void ownershipOrAdmin_readerThrows() {
            when(userMapper.selectById(10L)).thenReturn(activeReader());

            ForbiddenException ex = assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(10L, 20L, "预约"));

            assertEquals("无权操作此预约", ex.getMessage());
            verify(securityAuditLogger).logAccessDenied(eq(10L), eq("预约"),
                    eq("ADMIN/LIBRARIAN"));
        }

        @Test
        @DisplayName("操作者不存在（查询返回 null）-> 抛 ForbiddenException")
        void ownershipOrAdmin_operatorNotFoundThrows() {
            when(userMapper.selectById(10L)).thenReturn(null);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(10L, 20L, "预约"));
            verify(securityAuditLogger).logAccessDenied(eq(10L), eq("预约"),
                    eq("ADMIN/LIBRARIAN"));
        }
    }
}
