package com.library.system.template;

import com.library.system.base.BaseTest;
import com.library.system.common.Constants;
import com.library.system.enums.ErrorCode;
import com.library.system.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * DistributedLockTemplate 单元测试
 * <p>
 * 分布式锁模板是座位预约等并发场景的正确性原语。此前仅在被测代码中以 @Mock 形式
 * 被绕过（thenAnswer 直接执行 action），模板自身的锁获取/释放/中断/异常包装逻辑
 * 零覆盖。一个 releaseLock 守卫或 InterruptedException 重中断的回归会导致
 * 双重预约或锁泄漏。本测试覆盖三个 executeWithLock 重载的成功/失败/中断/异常分支，
 * 以及 releaseLock 的 isHeldByCurrentThread 守卫。
 */
@DisplayName("DistributedLockTemplate 单元测试")
class DistributedLockTemplateTest extends BaseTest {

    @Mock
    private RedissonClient redissonClient;

    @Mock
    private RLock lock;

    @InjectMocks
    private DistributedLockTemplate lockTemplate;

    private static final String LOCK_KEY = "lock:seat:1";

    @BeforeEach
    void setUp() {
        lenient().when(redissonClient.getLock(anyString())).thenReturn(lock);
    }

    @Nested
    @DisplayName("Supplier 重载")
    class SupplierOverloadTests {

        @Test
        @DisplayName("获取锁成功时应执行 action、返回结果并释放锁")
        void acquireSuccess_shouldExecuteAndRelease() throws Exception {
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            String result = lockTemplate.executeWithLock(LOCK_KEY, () -> "done");

            assertEquals("done", result);
            verify(lock).unlock();
        }

        @Test
        @DisplayName("获取锁失败时应抛 ACQUIRE_FAILED 且不调用 unlock")
        void acquireFail_shouldThrowAndNotUnlock() throws Exception {
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(false);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, () -> "x"));
            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            assertTrue(ex.getMessage().contains(Constants.LockMessage.ACQUIRE_FAILED));
            verify(lock, never()).unlock();
        }

        @Test
        @DisplayName("tryLock 被中断时应重置中断标志并抛 OPERATION_INTERRUPTED")
        void interrupted_shouldReInterruptAndThrow() throws Exception {
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS)))
                    .thenThrow(new InterruptedException("interrupted"));

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, () -> "x"));
            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            assertTrue(ex.getMessage().contains(Constants.LockMessage.OPERATION_INTERRUPTED));
            assertTrue(Thread.currentThread().isInterrupted(), "应重新设置中断标志");
            // 清理中断标志，避免影响后续测试
            assertTrue(Thread.interrupted());
            verify(lock, never()).unlock();
        }

        @Test
        @DisplayName("action 抛出 RuntimeException 时应向上传播并仍释放锁")
        void actionThrowsRuntime_shouldPropagateAndRelease() throws Exception {
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            assertThrows(IllegalStateException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, () -> {
                        throw new IllegalStateException("boom");
                    }));
            verify(lock).unlock();
        }
    }

    @Nested
    @DisplayName("Runnable 重载")
    class RunnableOverloadTests {

        @Test
        @DisplayName("无返回值重载应在获取锁后执行并释放锁")
        void runnable_shouldExecuteAndRelease() throws Exception {
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            boolean[] ran = {false};
            lockTemplate.executeWithLock(LOCK_KEY, () -> ran[0] = true);

            assertTrue(ran[0], "Runnable 应被执行");
            verify(lock).unlock();
        }
    }

    @Nested
    @DisplayName("Callable 重载（自定义超时）")
    class CallableOverloadTests {

        @Test
        @DisplayName("应使用传入的 waitTime/leaseTime 并返回结果")
        void callable_shouldUseCustomTimeoutAndReturn() throws Exception {
            when(lock.tryLock(10, 60, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            Callable<Integer> action = () -> 42;
            Integer result = lockTemplate.executeWithLock(LOCK_KEY, 10, 60, action);

            assertEquals(42, result);
            verify(lock).tryLock(10, 60, TimeUnit.SECONDS);
            verify(lock).unlock();
        }

        @Test
        @DisplayName("Callable 抛出受检异常应被包装为 EXECUTION_ERROR（区别于 Supplier 重载）")
        void callableThrowsChecked_shouldWrapAsExecutionError() throws Exception {
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            Callable<String> action = () -> { throw new Exception("db down"); };
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, 5, 30, action));
            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            assertTrue(ex.getMessage().contains(Constants.LockMessage.EXECUTION_ERROR),
                    "Callable 重载应包装为 EXECUTION_ERROR");
            assertTrue(ex.getMessage().contains("db down"));
            verify(lock).unlock();
        }

        @Test
        @DisplayName("获取锁失败时应抛 ACQUIRE_FAILED（与 Supplier 一致）")
        void callableAcquireFail_shouldThrow() throws Exception {
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(false);

            assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, 5, 30, () -> "x"));
            verify(lock, never()).unlock();
        }
    }

    @Nested
    @DisplayName("releaseLock 守卫")
    class ReleaseGuardTests {

        @Test
        @DisplayName("锁虽已获取但 isHeldByCurrentThread=false 时不应调用 unlock")
        void notHeldByCurrentThread_shouldNotUnlock() throws Exception {
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            // 锁在当前线程未持有（如租约到期自动释放），unlock 会抛 IllegalMonitorStateException
            when(lock.isHeldByCurrentThread()).thenReturn(false);

            lockTemplate.executeWithLock(LOCK_KEY, (Supplier<String>) () -> "done");

            verify(lock, never()).unlock();
        }
    }
}
