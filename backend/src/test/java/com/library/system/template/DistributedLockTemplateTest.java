package com.library.system.template;

import com.library.system.base.BaseTest;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 分布式锁模板单元测试。
 *
 * 覆盖动机：DistributedLockTemplate 是并发安全原语，被座位预约等核心流程复用。
 * 此前 SeatServiceTest 等仅以 @Mock 替换，其获取/释放/中断/异常分支从未被验证。
 * 锁未释放或中断标志未恢复是最高风险的并发回归。
 */
@DisplayName("DistributedLockTemplate 分布式锁测试")
class DistributedLockTemplateTest extends BaseTest {

    private static final String LOCK_KEY = "lock:seat:1";

    @Mock
    private RedissonClient redissonClient;

    @Mock
    private RLock lock;

    @InjectMocks
    private DistributedLockTemplate lockTemplate;

    @BeforeEach
    void setUp() {
        when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
    }

    @Nested
    @DisplayName("Supplier 变体 executeWithLock(key, Supplier)")
    class SupplierVariant {

        @Test
        void acquired_shouldRunActionAndRelease() throws Exception {
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            String result = lockTemplate.executeWithLock(LOCK_KEY, () -> "done");

            assertEquals("done", result);
            verify(lock).tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS));
            verify(lock).unlock();
        }

        @Test
        void acquireFailed_shouldThrowBusinessExceptionAndNotRunAction() throws Exception {
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(false);

            AtomicBoolean ran = new AtomicBoolean(false);
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, () -> {
                        ran.set(true);
                        return "never";
                    }));

            assertFalse(ran.get());
            assertTrue(ex.getMessage().contains("系统繁忙"));
            verify(lock, never()).unlock();
        }

        @Test
        void interrupted_shouldThrowBusinessExceptionAndRestoreInterruptFlag() throws Exception {
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS)))
                    .thenThrow(new InterruptedException("boom"));

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, () -> "never"));

            assertTrue(ex.getMessage().contains("操作被中断"));
            assertTrue(Thread.currentThread().isInterrupted(),
                    "中断标志应被恢复");
            // 清理中断标志，避免影响后续测试
            Thread.interrupted();
        }

        @Test
        void actionThrows_shouldPropagateAndStillReleaseLock() throws Exception {
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            assertThrows(IllegalStateException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, () -> {
                        throw new IllegalStateException("biz error");
                    }));

            verify(lock).unlock();
        }
    }

    @Nested
    @DisplayName("Runnable 变体 executeWithLock(key, Runnable)")
    class RunnableVariant {

        @Test
        void acquired_shouldRunAndRelease() throws Exception {
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            AtomicBoolean ran = new AtomicBoolean(false);
            lockTemplate.executeWithLock(LOCK_KEY, () -> ran.set(true));

            assertTrue(ran.get());
            verify(lock).unlock();
        }
    }

    @Nested
    @DisplayName("Callable 变体（自定义超时）")
    class CallableVariant {

        @Test
        void acquired_shouldRunCallableAndRelease() throws Exception {
            when(lock.tryLock(eq(3L), eq(10L), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            Callable<Integer> action = () -> 42;
            Integer result = lockTemplate.executeWithLock(LOCK_KEY, 3, 10, action);

            assertEquals(42, result);
            verify(lock).tryLock(3L, 10L, TimeUnit.SECONDS);
            verify(lock).unlock();
        }

        @Test
        void callableThrowsCheckedException_shouldWrapAsBusinessException() throws Exception {
            when(lock.tryLock(eq(3L), eq(10L), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            Callable<Integer> action = () -> {
                throw new Exception("checked failure");
            };

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, 3, 10, action));

            assertTrue(ex.getMessage().contains("业务逻辑执行异常"));
            verify(lock).unlock();
        }

        @Test
        void acquireFailed_shouldThrowAndNotRunCallable() throws Exception {
            when(lock.tryLock(eq(3L), eq(10L), eq(TimeUnit.SECONDS))).thenReturn(false);

            Callable<Integer> action = () -> 42;
            assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, 3, 10, action));

            verify(lock, never()).unlock();
        }
    }

    @Nested
    @DisplayName("releaseLock 释放保护")
    class ReleaseGuard {

        @Test
        void lockNotHeldByCurrentThread_shouldNotCallUnlock() throws Exception {
            // 获取成功但执行后已不由当前线程持有（异常场景），不应抛错
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(false);

            lockTemplate.executeWithLock(LOCK_KEY, () -> "ok");

            verify(lock, never()).unlock();
        }
    }
}
