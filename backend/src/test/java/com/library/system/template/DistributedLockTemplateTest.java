package com.library.system.template;

import com.library.system.base.BaseTest;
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
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 分布式锁模板测试
 * <p>
 * 该模板被座位预约、借阅等高并发场景用于串行化关键操作。锁获取失败、中断处理、
 * 锁释放时机一旦回归，将导致并发冲突或锁泄漏（持锁不释放）。重点验证：
 * <ul>
 *   <li>获取失败抛业务异常且不执行业务逻辑</li>
 *   <li>中断时恢复中断标志并抛业务异常</li>
 *   <li>仅当持锁时才释放，避免 IllegalMonitorStateException</li>
 *   <li>业务异常被包装为统一业务异常</li>
 * </ul>
 * </p>
 */
@DisplayName("DistributedLockTemplate 分布式锁测试")
class DistributedLockTemplateTest extends BaseTest {

    @Mock
    private RedissonClient redissonClient;

    @Mock
    private RLock lock;

    @InjectMocks
    private DistributedLockTemplate lockTemplate;

    @BeforeEach
    void setUp() {
        when(redissonClient.getLock(anyString())).thenReturn(lock);
    }

    @Nested
    @DisplayName("Supplier 变体 executeWithLock(key, Supplier)")
    class SupplierVariantTest {
        @Test
        void shouldExecuteActionAndReleaseLockOnSuccess() throws Exception {
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            String result = lockTemplate.executeWithLock("lock:order:1", () -> "done");

            assertEquals("done", result);
            verify(lock).tryLock(5, 30, TimeUnit.SECONDS);
            verify(lock).unlock();
        }

        @Test
        void shouldThrowBusinessExceptionWhenLockAcquireFails() throws Exception {
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(false);

            AtomicBoolean actionCalled = new AtomicBoolean(false);
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock("lock:order:1", () -> {
                        actionCalled.set(true);
                        return "should-not-run";
                    }));

            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            assertFalse(actionCalled.get(), "获取锁失败时不应执行业务逻辑");
            verify(lock, never()).unlock();
        }

        @Test
        void shouldHandleInterruptedExceptionAndRestoreFlag() throws Exception {
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS)))
                    .thenThrow(new InterruptedException("interrupted"));
            // 预置中断状态被消费前的线程状态
            Thread.currentThread().interrupt();

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock("lock:order:1", () -> "x"));

            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            // 中断标志必须被恢复，供上层处理
            assertTrue(Thread.interrupted(), "中断标志应被恢复");
            verify(lock, never()).unlock();
        }

        @Test
        void shouldNotReleaseLockWhenNotHeldByCurrentThread() throws Exception {
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(false);

            lockTemplate.executeWithLock("lock:order:1", () -> "done");

            // 锁虽获取成功但已不属于当前线程时不应调用 unlock，避免 IllegalMonitorStateException
            verify(lock, never()).unlock();
        }

        @Test
        void shouldPropagateActionRuntimeExceptionAndStillReleaseLock() throws Exception {
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            Supplier<String> failingAction = () -> {
                throw new IllegalStateException("business error");
            };

            assertThrows(IllegalStateException.class,
                    () -> lockTemplate.executeWithLock("lock:order:1", failingAction));

            // 即使业务抛异常，锁也必须被释放，避免锁泄漏
            verify(lock).unlock();
        }
    }

    @Nested
    @DisplayName("Runnable 变体 executeWithLock(key, Runnable)")
    class RunnableVariantTest {
        @Test
        void shouldExecuteRunnableAndReleaseLock() throws Exception {
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            AtomicBoolean executed = new AtomicBoolean(false);
            lockTemplate.executeWithLock("lock:seat:1", () -> executed.set(true));

            assertTrue(executed.get());
            verify(lock).unlock();
        }
    }

    @Nested
    @DisplayName("Callable 变体 executeWithLock(key, waitTime, leaseTime, Callable)")
    class CallableVariantTest {
        @Test
        void shouldUseCustomWaitAndLeaseTime() throws Exception {
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            Callable<Integer> action = () -> 42;
            Integer result = lockTemplate.executeWithLock("lock:seat:1", 10, 60, action);

            assertEquals(42, result);
            verify(lock).tryLock(10, 60, TimeUnit.SECONDS);
            verify(lock).unlock();
        }

        @Test
        void shouldWrapCheckedExceptionIntoBusinessException() throws Exception {
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            Callable<String> action = () -> {
                throw new Exception("checked failure");
            };

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock("lock:seat:1", 10, 60, action));

            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            assertTrue(ex.getMessage().contains("checked failure"));
            // 异常路径同样必须释放锁
            verify(lock).unlock();
        }

        @Test
        void shouldThrowAcquireFailedAndNotReleaseWhenLockUnavailable() throws Exception {
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(false);

            assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock("lock:seat:1", 1, 1, () -> "x"));

            verify(lock, never()).unlock();
        }
    }
}
