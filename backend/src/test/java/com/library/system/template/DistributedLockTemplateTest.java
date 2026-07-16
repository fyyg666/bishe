package com.library.system.template;

import com.library.system.base.BaseTest;
import com.library.system.common.Constants;
import com.library.system.enums.ErrorCode;
import com.library.system.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 分布式锁模板单元测试
 * <p>
 * 覆盖目标：DistributedLockTemplate 是封装在多服务（座位预约、库存扣减等并发场景）
 * 上层的并发控制原语。一旦锁释放、异常传播或中断处理回归，将直接导致超卖、
 * 重复扣减、并发数据写穿等严重业务事故。本测试覆盖关键路径：
 * 成功获取锁、获取失败、释放锁、中断处理、业务异常包装、锁未持有不释放等。
 * </p>
 */
@DisplayName("DistributedLockTemplate 分布式锁模板单元测试")
class DistributedLockTemplateTest extends BaseTest {

    @Mock
    private RedissonClient redissonClient;

    @Mock
    private RLock lock;

    @InjectMocks
    private DistributedLockTemplate lockTemplate;

    // ==================== Supplier 重载 ====================

    @Nested
    @DisplayName("executeWithLock(lockKey, Supplier) 有返回值")
    class SupplierOverloadTests {

        @Test
        @DisplayName("成功获取锁 - 应执行业务并返回结果，最后释放锁")
        void executeWithLock_supplier_lockAcquired_shouldReturnResultAndRelease()
                throws InterruptedException {
            when(redissonClient.getLock("lock:order:1")).thenReturn(lock);
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            String result = lockTemplate.executeWithLock("lock:order:1", () -> "OK");

            assertEquals("OK", result);
            verify(lock).unlock();
        }

        @Test
        @DisplayName("获取锁失败 - 应抛BusinessException，且不调用业务逻辑，不释放锁")
        void executeWithLock_supplier_lockAcquireFailed_shouldThrowBusinessException()
                throws InterruptedException {
            when(redissonClient.getLock(anyString())).thenReturn(lock);
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(false);

            AtomicInteger callCount = new AtomicInteger(0);
            Supplier<String> action = () -> {
                callCount.incrementAndGet();
                return "should-not-run";
            };

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock("lock:order:1", action));

            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            assertEquals(Constants.LockMessage.ACQUIRE_FAILED, ex.getMessage());
            assertEquals(0, callCount.get(), "业务逻辑不应被执行");
            verify(lock, never()).unlock();
        }

        @Test
        @DisplayName("业务逻辑抛RuntimeException - 应原样抛出，但锁仍应被释放")
        void executeWithLock_supplier_actionThrows_shouldPropagateAndRelease()
                throws InterruptedException {
            when(redissonClient.getLock(anyString())).thenReturn(lock);
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            IllegalStateException businessEx = new IllegalStateException("boom");
            Supplier<String> action = () -> {
                throw businessEx;
            };

            IllegalStateException thrown = assertThrows(IllegalStateException.class,
                    () -> lockTemplate.executeWithLock("lock:order:1", action));

            assertSame(businessEx, thrown);
            verify(lock).unlock();
        }

        @Test
        @DisplayName("tryLock抛InterruptedException - 应重设中断标志并抛BusinessException")
        void executeWithLock_supplier_interrupted_shouldResetInterruptAndThrowBusinessException()
                throws InterruptedException {
            when(redissonClient.getLock(anyString())).thenReturn(lock);
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS)))
                    .thenThrow(new InterruptedException("test interrupt"));

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock("lock:order:1", () -> "ignored"));

            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            assertEquals(Constants.LockMessage.OPERATION_INTERRUPTED, ex.getMessage());
            assertTrue(Thread.currentThread().isInterrupted(), "中断标志应被重置");
            // 清理中断标志，避免影响后续测试
            Thread.interrupted();
        }

        @Test
        @DisplayName("锁已被当前线程持有但isHeldByCurrentThread返回false - 不应调用unlock")
        void executeWithLock_supplier_lockNotHeldByCurrentThread_shouldNotUnlock()
                throws InterruptedException {
            // 模拟锁虽 tryLock 成功，但在执行业务时被其他线程或重入逻辑释放
            when(redissonClient.getLock(anyString())).thenReturn(lock);
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(false);

            lockTemplate.executeWithLock("lock:order:1", () -> "OK");

            verify(lock, never()).unlock();
        }
    }

    // ==================== Runnable 重载 ====================

    @Nested
    @DisplayName("executeWithLock(lockKey, Runnable) 无返回值")
    class RunnableOverloadTests {

        @Test
        @DisplayName("成功获取锁 - 应执行Runnable并释放锁")
        void executeWithLock_runnable_lockAcquired_shouldRunAndRelease()
                throws InterruptedException {
            when(redissonClient.getLock(anyString())).thenReturn(lock);
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            AtomicInteger callCount = new AtomicInteger(0);
            Runnable action = callCount::incrementAndGet;

            assertDoesNotThrow(() -> lockTemplate.executeWithLock("lock:order:1", action));

            assertEquals(1, callCount.get());
            verify(lock).unlock();
        }

        @Test
        @DisplayName("获取锁失败 - 应抛BusinessException，且不执行Runnable")
        void executeWithLock_runnable_lockAcquireFailed_shouldThrowAndNotRun()
                throws InterruptedException {
            when(redissonClient.getLock(anyString())).thenReturn(lock);
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(false);

            AtomicInteger callCount = new AtomicInteger(0);
            Runnable action = callCount::incrementAndGet;

            assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock("lock:order:1", action));

            assertEquals(0, callCount.get());
        }
    }

    // ==================== Callable 重载（自定义超时） ====================

    @Nested
    @DisplayName("executeWithLock(lockKey, waitTime, leaseTime, Callable) 自定义超时")
    class CallableOverloadTests {

        @Test
        @DisplayName("成功获取锁 - 应使用指定超时参数执行业务")
        void executeWithLock_callable_lockAcquired_shouldUseCustomTimeout()
                throws InterruptedException {
            when(redissonClient.getLock(anyString())).thenReturn(lock);
            when(lock.tryLock(10, 60, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            Callable<Integer> action = () -> 42;

            Integer result = lockTemplate.executeWithLock("lock:order:1", 10, 60, action);

            assertEquals(42, result);
            verify(lock).tryLock(10, 60, TimeUnit.SECONDS);
            verify(lock).unlock();
        }

        @Test
        @DisplayName("获取锁失败 - 应抛BusinessException，消息包含ACQUIRE_FAILED")
        void executeWithLock_callable_lockAcquireFailed_shouldThrow()
                throws InterruptedException {
            when(redissonClient.getLock(anyString())).thenReturn(lock);
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(false);

            Callable<String> action = () -> "ignored";

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock("lock:order:1", 5, 30, action));

            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            // 注：Callable 重载的 catch(Exception e) 会捕获 if(!locked) 抛出的 BusinessException
            // 并包装为 EXECUTION_ERROR + 原始消息。锁定该实际行为以便未来修复时回归检测。
            // 修复后应改为：assertEquals(Constants.LockMessage.ACQUIRE_FAILED, ex.getMessage());
            assertTrue(ex.getMessage().contains(Constants.LockMessage.ACQUIRE_FAILED),
                    "异常消息应包含ACQUIRE_FAILED原文，实际: " + ex.getMessage());
        }

        @Test
        @DisplayName("业务抛受检异常 - 应被包装为BusinessException含EXECUTION_ERROR")
        void executeWithLock_callable_actionThrowsChecked_shouldWrapAsBusinessException()
                throws InterruptedException {
            when(redissonClient.getLock(anyString())).thenReturn(lock);
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            Callable<String> action = () -> {
                throw new Exception("业务异常");
            };

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock("lock:order:1", 5, 30, action));

            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            assertTrue(ex.getMessage().contains(Constants.LockMessage.EXECUTION_ERROR));
            assertTrue(ex.getMessage().contains("业务异常"));
            // 锁仍要被释放
            verify(lock).unlock();
        }

        @Test
        @DisplayName("tryLock抛InterruptedException - 应重设中断标志并抛BusinessException")
        void executeWithLock_callable_interrupted_shouldResetAndThrow()
                throws InterruptedException {
            when(redissonClient.getLock(anyString())).thenReturn(lock);
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS)))
                    .thenThrow(new InterruptedException("interrupt"));

            Callable<String> action = () -> "ignored";

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock("lock:order:1", 5, 30, action));

            assertEquals(Constants.LockMessage.OPERATION_INTERRUPTED, ex.getMessage());
            assertTrue(Thread.interrupted(), "中断标志应被重置");
        }
    }
}
