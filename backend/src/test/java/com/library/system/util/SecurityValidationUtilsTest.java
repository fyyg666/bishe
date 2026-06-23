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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/**
 * SecurityValidationUtils 单元测试
 * <p>
 * 该工具封装了用户存在性/状态校验、资源归属校验、角色权限校验等安全关键逻辑，
 * 被多个 Service 用于消除重复的权限检查代码。校验逻辑的回归会直接导致越权访问
 * （校验过松）或正常操作被拒（校验过严），属于权限边界关键路径。
 * </p>
 * <p>
 * 注：SecurityAuditLogger 为纯日志组件（无返回值、无副作用），此处使用真实实例而非
 * Mock，以聚焦验证安全 enforcement（异常抛出/放行）这一核心行为。
 * </p>
 */
@DisplayName("SecurityValidationUtils 安全校验工具测试")
class SecurityValidationUtilsTest extends BaseTest {

    @Mock
    private UserMapper userMapper;

    private SecurityValidationUtils securityValidationUtils;

    @BeforeEach
    void setUp() {
        // 使用真实 SecurityAuditLogger（仅记录日志，无副作用），避免在 JDK25 上 mock 具体类
        securityValidationUtils = new SecurityValidationUtils(userMapper, new SecurityAuditLogger());
    }

    private User buildUser(Long id, String role, String status) {
        User user = new User();
        user.setId(id);
        user.setUsername("user" + id);
        user.setRole(role);
        user.setStatus(status);
        return user;
    }

    @Nested
    @DisplayName("validateUser 用户存在性与状态校验")
    class ValidateUserTests {

        @Test
        @DisplayName("用户存在且状态正常 - 返回User实体")
        void validateUser_normal_shouldReturnUser() {
            User user = buildUser(1L, Constants.Role.READER, Constants.UserStatus.NORMAL);
            when(userMapper.selectById(1L)).thenReturn(user);

            User result = securityValidationUtils.validateUser(1L);

            assertNotNull(result);
            assertEquals(1L, result.getId());
        }

        @Test
        @DisplayName("用户不存在 - 抛ResourceNotFoundException")
        void validateUser_notFound_shouldThrowResourceNotFound() {
            when(userMapper.selectById(999L)).thenReturn(null);

            assertThrows(ResourceNotFoundException.class,
                    () -> securityValidationUtils.validateUser(999L));
        }

        @Test
        @DisplayName("用户已被禁用 - 抛ForbiddenException")
        void validateUser_disabled_shouldThrowForbidden() {
            User disabled = buildUser(2L, Constants.Role.READER, Constants.UserStatus.DISABLED);
            when(userMapper.selectById(2L)).thenReturn(disabled);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateUser(2L));
        }
    }

    @Nested
    @DisplayName("validateResourceOwnership 资源归属校验")
    class ValidateResourceOwnershipTests {

        @Test
        @DisplayName("操作者即资源归属者 - 校验通过")
        void validateResourceOwnership_owner_shouldPass() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateResourceOwnership(1L, 1L, "借阅记录"));
        }

        @Test
        @DisplayName("操作者非资源归属者 - 抛ForbiddenException（越权拦截）")
        void validateResourceOwnership_notOwner_shouldThrow() {
            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateResourceOwnership(1L, 2L, "借阅记录"));
        }
    }

    @Nested
    @DisplayName("validateRole 单角色校验")
    class ValidateRoleTests {

        @Test
        @DisplayName("角色匹配 - 校验通过")
        void validateRole_matching_shouldPass() {
            User admin = buildUser(1L, Constants.Role.ADMIN, Constants.UserStatus.NORMAL);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateRole(admin, Constants.Role.ADMIN));
        }

        @Test
        @DisplayName("角色不匹配 - 抛ForbiddenException")
        void validateRole_mismatch_shouldThrow() {
            User reader = buildUser(2L, Constants.Role.READER, Constants.UserStatus.NORMAL);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateRole(reader, Constants.Role.ADMIN));
        }
    }

    @Nested
    @DisplayName("validateAnyRole 多角色任一匹配校验")
    class ValidateAnyRoleTests {

        @Test
        @DisplayName("用户角色在允许列表中 - 校验通过")
        void validateAnyRole_oneMatch_shouldPass() {
            User librarian = buildUser(1L, Constants.Role.LIBRARIAN, Constants.UserStatus.NORMAL);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateAnyRole(librarian,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
        }

        @Test
        @DisplayName("用户角色不在允许列表中 - 抛ForbiddenException")
        void validateAnyRole_noneMatch_shouldThrow() {
            User reader = buildUser(3L, Constants.Role.READER, Constants.UserStatus.NORMAL);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(reader,
                            Constants.Role.ADMIN, Constants.Role.LIBRARIAN));
        }

        @Test
        @DisplayName("空角色列表 - 必然抛ForbiddenException，避免误放行")
        void validateAnyRole_emptyRoles_shouldThrow() {
            User reader = buildUser(4L, Constants.Role.READER, Constants.UserStatus.NORMAL);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateAnyRole(reader));
        }
    }

    @Nested
    @DisplayName("validateOwnershipOrAdmin 归属或管理员校验")
    class ValidateOwnershipOrAdminTests {

        @Test
        @DisplayName("操作者即资源归属者 - 校验通过，不查询DB")
        void validateOwnershipOrAdmin_owner_shouldPassWithoutDbLookup() {
            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(1L, 1L, "通知"));

            verify(userMapper, never()).selectById(anyLong());
        }

        @Test
        @DisplayName("非归属者但为ADMIN - 校验通过")
        void validateOwnershipOrAdmin_admin_shouldPass() {
            User admin = buildUser(10L, Constants.Role.ADMIN, Constants.UserStatus.NORMAL);
            when(userMapper.selectById(10L)).thenReturn(admin);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(10L, 20L, "通知"));
        }

        @Test
        @DisplayName("非归属者但为LIBRARIAN - 校验通过")
        void validateOwnershipOrAdmin_librarian_shouldPass() {
            User librarian = buildUser(11L, Constants.Role.LIBRARIAN, Constants.UserStatus.NORMAL);
            when(userMapper.selectById(11L)).thenReturn(librarian);

            assertDoesNotThrow(() ->
                    securityValidationUtils.validateOwnershipOrAdmin(11L, 20L, "通知"));
        }

        @Test
        @DisplayName("非归属者且为普通读者 - 抛ForbiddenException（越权拦截）")
        void validateOwnershipOrAdmin_reader_shouldThrow() {
            User reader = buildUser(12L, Constants.Role.READER, Constants.UserStatus.NORMAL);
            when(userMapper.selectById(12L)).thenReturn(reader);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(12L, 20L, "通知"));
        }

        @Test
        @DisplayName("非归属者且操作者不存在于DB - 抛ForbiddenException（按最小权限原则拒绝）")
        void validateOwnershipOrAdmin_operatorNotFound_shouldThrow() {
            when(userMapper.selectById(13L)).thenReturn(null);

            assertThrows(ForbiddenException.class,
                    () -> securityValidationUtils.validateOwnershipOrAdmin(13L, 20L, "通知"));
        }
    }
}
