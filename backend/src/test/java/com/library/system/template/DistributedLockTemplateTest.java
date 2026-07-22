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
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * DistributedLockTemplate 单元测试
 * <p>
 * 分布式锁模板被座位预约、借阅、信用积分等关键写路径调用，任何 finally 释放逻辑
 * 或中断处理的回归都会引发锁泄漏或业务异常被吞掉。此前仅在 Service 测试中以 Mock
 * 形式出现，未对其内部 acquire/release/InterruptedException 分支做覆盖。
 * </p>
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
    void setUp() throws InterruptedException {
        when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
    }

    // ==================== Supplier 版本 ====================

    @Nested
    @DisplayName("executeWithLock(key, Supplier<T>)")
    class SupplierVersionTests {

        @Test
        void executeWithLock_lockAcquired_shouldRunActionAndReturnResult() throws InterruptedException {
            when(lock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            String result = lockTemplate.executeWithLock(LOCK_KEY, () -> "ok");

            assertEquals("ok", result);
            verify(lock).unlock();
        }

        @Test
        void executeWithLock_acquireFailed_shouldThrowBusinessException() throws InterruptedException {
            when(lock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(false);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, () -> "never"));
            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            assertEquals(Constants.LockMessage.ACQUIRE_FAILED, ex.getMessage());
            verify(lock, never()).unlock();
        }

        @Test
        void executeWithLock_actionThrows_shouldStillReleaseLock() throws InterruptedException {
            when(lock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            RuntimeException actionError = new RuntimeException("业务异常");
            assertThrows(RuntimeException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, () -> {
                        throw actionError;
                    }));

            // 关键回归点：action 抛出异常时锁仍必须被释放，避免泄漏
            verify(lock).unlock();
        }

        @Test
        void executeWithLock_interrupted_shouldRestoreInterruptFlagAndThrow() throws InterruptedException {
            when(lock.tryLock(5, 30, TimeUnit.SECONDS)).thenThrow(new InterruptedException("interrupted"));

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, () -> "never"));
            assertEquals(Constants.LockMessage.OPERATION_INTERRUPTED, ex.getMessage());
            assertTrue(Thread.currentThread().isInterrupted(),
                    "InterruptedException 应当恢复线程中断标志");

            // 中断时 locked 仍为 false，不应调用 unlock
            verify(lock, never()).unlock();
            // 清理标志位以避免影响后续测试
            Thread.interrupted();
        }

        @Test
        void executeWithLock_lockNotHeldByCurrentThread_shouldNotUnlock() throws InterruptedException {
            // 锁虽 acquire 成功但 isHeldByCurrentThread 返回 false（如锁租约过期），不应调用 unlock
            when(lock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(false);

            String result = lockTemplate.executeWithLock(LOCK_KEY, () -> "ok");
            assertEquals("ok", result);
            verify(lock, never()).unlock();
        }
    }

    // ==================== Runnable 版本 ====================

    @Nested
    @DisplayName("executeWithLock(key, Runnable)")
    class RunnableVersionTests {

        @Test
        void executeWithLock_runnable_shouldExecuteAndRelease() throws InterruptedException {
            when(lock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            AtomicBoolean executed = new AtomicBoolean(false);
            lockTemplate.executeWithLock(LOCK_KEY, () -> executed.set(true));

            assertTrue(executed.get());
            verify(lock).unlock();
        }

        @Test
        void executeWithLock_runnable_acquireFailed_shouldThrowAndNotRun() throws InterruptedException {
            when(lock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(false);

            AtomicBoolean executed = new AtomicBoolean(false);
            assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, () -> executed.set(true)));
            assertFalse(executed.get());
        }
    }

    // ==================== Callable + 自定义超时版本 ====================

    @Nested
    @DisplayName("executeWithLock(key, waitTime, leaseTime, Callable<T>)")
    class CustomTimeoutVersionTests {

        @Test
        void executeWithLock_customTimeouts_shouldPassTimeoutsToTryLock() throws Exception {
            when(lock.tryLock(10, 60, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            Callable<String> action = () -> "custom-result";
            String result = lockTemplate.executeWithLock(LOCK_KEY, 10, 60, action);

            assertEquals("custom-result", result);
            verify(lock).tryLock(10, 60, TimeUnit.SECONDS);
            verify(lock).unlock();
        }

        @Test
        void executeWithLock_callableThrowsException_shouldWrapAsBusinessException() throws Exception {
            when(lock.tryLock(anyInt(), anyInt(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            Callable<String> failingAction = () -> {
                throw new IllegalStateException("业务错误");
            };

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, 5, 30, failingAction));
            // 关键：原始异常信息应嵌入消息中以便排查
            assertTrue(ex.getMessage().contains(Constants.LockMessage.EXECUTION_ERROR));
            assertTrue(ex.getMessage().contains("业务错误"));
            verify(lock).unlock();
        }

        @Test
        void executeWithLock_acquireFailed_shouldThrowBeforeCallingAction() throws Exception {
            when(lock.tryLock(anyInt(), anyInt(), eq(TimeUnit.SECONDS))).thenReturn(false);

            AtomicBoolean executed = new AtomicBoolean(false);
            assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, 1, 1,
                            () -> { executed.set(true); return null; }));
            assertFalse(executed.get());
        }

        @Test
        void executeWithLock_interruptedCallable_shouldThrowBusinessException() throws Exception {
            when(lock.tryLock(anyInt(), anyInt(), eq(TimeUnit.SECONDS)))
                    .thenThrow(new InterruptedException("interrupt"));

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, 5, 30, () -> "never"));
            assertEquals(Constants.LockMessage.OPERATION_INTERRUPTED, ex.getMessage());
            Thread.interrupted(); // 清理
        }
    }

    // ==================== 释放锁异常隔离 ====================

    @Nested
    @DisplayName("releaseLock 异常处理")
    class ReleaseLockTests {

        @Test
        void releaseLock_unlockThrows_shouldNotPropagateException() throws InterruptedException {
            when(lock.tryLock(anyInt(), anyInt(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);
            // unlock 内部抛异常不应影响业务返回
            doThrow(new IllegalStateException("already released"))
                    .when(lock).unlock();

            String result = lockTemplate.executeWithLock(LOCK_KEY, 5, 30, () -> "ok");
            assertEquals("ok", result);
            verify(lock).unlock();
        }
    }
}
