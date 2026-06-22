package com.library.system.service;

import com.library.system.base.BaseTest;
import com.library.system.service.impl.InMemoryAccountLockServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * InMemoryAccountLockServiceImpl 单元测试
 * <p>
 * 现有 {@code AccountLockServiceTest} 仅覆盖 Redis 实现，本测试专门覆盖 no-redis 模式下的
 * 内存实现。该实现自维护失败计数与锁定到期时间，锁定到期自动失效、达到阈值自动锁定、
 * 解锁清零等逻辑一旦回归将直接影响登录安全策略。
 * </p>
 */
@DisplayName("InMemoryAccountLockService 内存账户锁定测试")
class InMemoryAccountLockServiceTest extends BaseTest {

    private InMemoryAccountLockServiceImpl accountLockService;

    @BeforeEach
    void setUp() {
        accountLockService = new InMemoryAccountLockServiceImpl();
    }

    @Nested
    @DisplayName("锁定状态检测 isLocked")
    class IsLockedTests {

        @Test
        @DisplayName("未记录过失败 - 未锁定")
        void isLocked_neverFailed_shouldReturnFalse() {
            assertFalse(accountLockService.isLocked(1L));
        }

        @Test
        @DisplayName("达到最大失败次数后 - 已锁定")
        void isLocked_afterMaxFailures_shouldReturnTrue() {
            for (int i = 0; i < AccountLockService.MAX_LOGIN_FAILURES; i++) {
                accountLockService.recordLoginFailure(1L, "user");
            }
            assertTrue(accountLockService.isLocked(1L));
        }

        @Test
        @DisplayName("未达最大失败次数 - 未锁定")
        void isLocked_belowMaxFailures_shouldReturnFalse() {
            for (int i = 0; i < AccountLockService.MAX_LOGIN_FAILURES - 1; i++) {
                accountLockService.recordLoginFailure(1L, "user");
            }
            assertFalse(accountLockService.isLocked(1L));
        }
    }

    @Nested
    @DisplayName("用户名锁定检测 isLockedByUsername")
    class IsLockedByUsernameTests {

        @Test
        @DisplayName("内存实现始终返回false（仅按userId锁定）")
        void isLockedByUsername_alwaysFalse() {
            accountLockService.recordLoginFailure(1L, "user");
            for (int i = 0; i < AccountLockService.MAX_LOGIN_FAILURES; i++) {
                accountLockService.recordLoginFailure(1L, "user");
            }
            assertFalse(accountLockService.isLockedByUsername("user"));
        }
    }

    @Nested
    @DisplayName("登录失败记录 recordLoginFailure")
    class RecordLoginFailureTests {

        @Test
        @DisplayName("首次失败 - 返回1")
        void recordLoginFailure_first_shouldReturn1() {
            assertEquals(1, accountLockService.recordLoginFailure(1L, "user"));
        }

        @Test
        @DisplayName("多次失败 - 计数递增")
        void recordLoginFailure_multiple_shouldIncrement() {
            accountLockService.recordLoginFailure(1L, "user");
            accountLockService.recordLoginFailure(1L, "user");
            assertEquals(3, accountLockService.recordLoginFailure(1L, "user"));
        }

        @Test
        @DisplayName("达到阈值时自动锁定 - 返回计数且账户进入锁定")
        void recordLoginFailure_reachesMax_shouldAutoLock() {
            int count = 0;
            for (int i = 0; i < AccountLockService.MAX_LOGIN_FAILURES; i++) {
                count = accountLockService.recordLoginFailure(1L, "user");
            }
            assertEquals(AccountLockService.MAX_LOGIN_FAILURES, count);
            assertTrue(accountLockService.isLocked(1L));
        }

        @Test
        @DisplayName("不同用户失败计数互不影响")
        void recordLoginFailure_differentUsers_shouldNotInterfere() {
            accountLockService.recordLoginFailure(1L, "user1");
            accountLockService.recordLoginFailure(1L, "user1");
            accountLockService.recordLoginFailure(2L, "user2");

            assertEquals(2, accountLockService.getLoginFailCount(1L));
            assertEquals(1, accountLockService.getLoginFailCount(2L));
        }
    }

    @Nested
    @DisplayName("清除失败计数 clearLoginFailures")
    class ClearLoginFailuresTests {

        @Test
        @DisplayName("清除后计数归零")
        void clearLoginFailures_shouldResetCount() {
            accountLockService.recordLoginFailure(1L, "user");
            accountLockService.recordLoginFailure(1L, "user");

            accountLockService.clearLoginFailures(1L);

            assertEquals(0, accountLockService.getLoginFailCount(1L));
        }

        @Test
        @DisplayName("清除未锁定用户的计数不影响锁定状态")
        void clearLoginFailures_shouldNotLock() {
            accountLockService.recordLoginFailure(1L, "user");
            accountLockService.clearLoginFailures(1L);
            assertFalse(accountLockService.isLocked(1L));
        }
    }

    @Nested
    @DisplayName("剩余锁定时间 getRemainingLockSeconds")
    class RemainingLockSecondsTests {

        @Test
        @DisplayName("未锁定 - 返回0")
        void getRemainingLockSeconds_notLocked_shouldReturn0() {
            assertEquals(0, accountLockService.getRemainingLockSeconds(1L));
        }

        @Test
        @DisplayName("已锁定 - 返回不超过锁定时长的正数")
        void getRemainingLockSeconds_locked_shouldReturnPositiveWithinDuration() {
            for (int i = 0; i < AccountLockService.MAX_LOGIN_FAILURES; i++) {
                accountLockService.recordLoginFailure(1L, "user");
            }
            long remaining = accountLockService.getRemainingLockSeconds(1L);
            assertTrue(remaining > 0, "锁定后剩余时间应为正数");
            assertTrue(remaining <= AccountLockService.LOCK_DURATION_MINUTES * 60L,
                    "剩余时间不应超过总锁定时长");
        }
    }

    @Nested
    @DisplayName("手动解锁 unlockAccount")
    class UnlockAccountTests {

        @Test
        @DisplayName("解锁后 - 账户不再锁定")
        void unlockAccount_shouldRemoveLock() {
            for (int i = 0; i < AccountLockService.MAX_LOGIN_FAILURES; i++) {
                accountLockService.recordLoginFailure(1L, "user");
            }
            assertTrue(accountLockService.isLocked(1L));

            accountLockService.unlockAccount(1L);

            assertFalse(accountLockService.isLocked(1L));
        }

        @Test
        @DisplayName("解锁后 - 失败计数归零")
        void unlockAccount_shouldResetFailCount() {
            accountLockService.recordLoginFailure(1L, "user");
            accountLockService.recordLoginFailure(1L, "user");

            accountLockService.unlockAccount(1L);

            assertEquals(0, accountLockService.getLoginFailCount(1L));
        }

        @Test
        @DisplayName("解锁后重新失败 - 计数从1开始")
        void unlockAccount_thenFailAgain_shouldStartFrom1() {
            for (int i = 0; i < AccountLockService.MAX_LOGIN_FAILURES; i++) {
                accountLockService.recordLoginFailure(1L, "user");
            }
            accountLockService.unlockAccount(1L);

            assertEquals(1, accountLockService.recordLoginFailure(1L, "user"));
            assertFalse(accountLockService.isLocked(1L));
        }
    }

    @Nested
    @DisplayName("失败计数查询 getLoginFailCount")
    class GetLoginFailCountTests {

        @Test
        @DisplayName("未记录过 - 返回0")
        void getLoginFailCount_neverFailed_shouldReturn0() {
            assertEquals(0, accountLockService.getLoginFailCount(1L));
        }
    }
}
