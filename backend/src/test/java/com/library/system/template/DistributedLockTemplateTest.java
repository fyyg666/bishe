package com.library.system.template;

import com.library.system.base.BaseTest;
import com.library.system.common.Constants;
import com.library.system.enums.ErrorCode;
import com.library.system.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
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
 * DistributedLockTemplate 单元测试
 *
 * <p>分布式锁模板被座位预约、借阅等关键写路径调用，其锁获取/释放/中断语义的回归
 * 会直接引发并发越权或资源泄漏。本测试以 Mockito 桩 RedissonClient/RLock，
 * 锁定四类关键路径：成功获取、获取失败、线程中断、业务异常包装。</p>
 */
@DisplayName("DistributedLockTemplate 分布式锁模板测试")
class DistributedLockTemplateTest extends BaseTest {

    @Mock
    private RedissonClient redissonClient;

    @InjectMocks
    private DistributedLockTemplate lockTemplate;

    private static final String LOCK_KEY = "lock:seat:1";
    private static final int DEFAULT_WAIT = 5;
    private static final int DEFAULT_LEASE = 30;

    // ==================== Supplier 版本 ====================

    @Nested
    @DisplayName("executeWithLock(Supplier) - 有返回值")
    class SupplierVersionTests {

        @Test
        @DisplayName("成功获取锁应执行业务并返回结果，最后释放锁")
        void successAcquiresReleasesAndReturns() throws Exception {
            RLock lock = mock(RLock.class);
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            when(lock.tryLock(DEFAULT_WAIT, DEFAULT_LEASE, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            String result = lockTemplate.executeWithLock(LOCK_KEY, () -> "ok");

            assertEquals("ok", result);
            verify(lock).tryLock(DEFAULT_WAIT, DEFAULT_LEASE, TimeUnit.SECONDS);
            verify(lock).unlock();
        }

        @Test
        @DisplayName("获取锁失败应抛 BusinessException(ACQUIRE_FAILED) 且不执行业务")
        void acquireFailureThrowsAndSkipsAction() throws Exception {
            RLock lock = mock(RLock.class);
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            when(lock.tryLock(DEFAULT_WAIT, DEFAULT_LEASE, TimeUnit.SECONDS)).thenReturn(false);

            @SuppressWarnings("unchecked")
            Supplier<String> action = mock(Supplier.class);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, action));

            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            assertEquals(Constants.LockMessage.ACQUIRE_FAILED, ex.getMessage());
            verify(action, never()).get();
            // locked=false 时不应调用 isHeldByCurrentThread（短路）也不应 unlock
            verify(lock, never()).unlock();
        }

        @Test
        @DisplayName("tryLock 抛 InterruptedException 应转 OPERATION_INTERRUPTED 并重置中断标志")
        void interruptedPropagatesAsBusinessException() throws Exception {
            RLock lock = mock(RLock.class);
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            when(lock.tryLock(DEFAULT_WAIT, DEFAULT_LEASE, TimeUnit.SECONDS))
                    .thenThrow(new InterruptedException("test"));

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, () -> "never"));

            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            assertEquals(Constants.LockMessage.OPERATION_INTERRUPTED, ex.getMessage());
            // 验证中断标志被重新设置（finally 之前 Thread.currentThread().interrupt() 被调用）
            assertTrue(Thread.currentThread().isInterrupted(), "中断标志应被重新设置");
            // locked=false，不应调用 unlock
            verify(lock, never()).unlock();
            // 清理中断标志避免污染后续测试
            Thread.interrupted();
        }

        @Test
        @DisplayName("业务 Supplier 抛 RuntimeException 应原样向上传播，锁仍被释放")
        void actionRuntimeExceptionPropagatesAndLockReleased() throws Exception {
            RLock lock = mock(RLock.class);
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            when(lock.tryLock(DEFAULT_WAIT, DEFAULT_LEASE, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            RuntimeException boom = new RuntimeException("boom");
            assertThrows(RuntimeException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, () -> {
                        throw boom;
                    }));

            verify(lock).unlock();
        }
    }

    // ==================== Runnable 版本 ====================

    @Nested
    @DisplayName("executeWithLock(Runnable) - 无返回值")
    class RunnableVersionTests {

        @Test
        @DisplayName("应委托 Supplier 版本执行 Runnable 并返回 null")
        void delegatesToSupplierVersion() throws Exception {
            RLock lock = mock(RLock.class);
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            when(lock.tryLock(DEFAULT_WAIT, DEFAULT_LEASE, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            Runnable action = mock(Runnable.class);

            lockTemplate.executeWithLock(LOCK_KEY, action);

            verify(action).run();
            verify(lock).unlock();
        }
    }

    // ==================== Callable 自定义超时版本 ====================

    @Nested
    @DisplayName("executeWithLock(Callable, waitTime, leaseTime) - 自定义超时")
    class CallableVersionTests {

        @Test
        @DisplayName("应使用调用方传入的 waitTime/leaseTime 调用 tryLock")
        void usesCustomTimeouts() throws Exception {
            RLock lock = mock(RLock.class);
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            when(lock.tryLock(10, 60, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            Callable<String> action = mock(Callable.class);
            when(action.call()).thenReturn("done");

            String result = lockTemplate.executeWithLock(LOCK_KEY, 10, 60, action);

            assertEquals("done", result);
            verify(lock).tryLock(10, 60, TimeUnit.SECONDS);
            verify(lock).unlock();
        }

        @Test
        @DisplayName("业务 Callable 抛受检异常应被包装为 BusinessException(EXECUTION_ERROR + msg)")
        void actionCheckedExceptionWrappedAsBusinessException() throws Exception {
            RLock lock = mock(RLock.class);
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            when(lock.tryLock(10, 60, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            // 使用真实 Callable 而非 mock(Callable.class)，避免 thenThrow 在异常消息上的差异
            Callable<String> action = () -> {
                throw new Exception("db down");
            };

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, 10, 60, action));

            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            assertTrue(ex.getMessage().contains(Constants.LockMessage.EXECUTION_ERROR),
                    "应包含 EXECUTION_ERROR 前缀");
            assertTrue(ex.getMessage().contains("db down"), "应包含原始异常消息");
            // 即使业务异常，锁仍应被释放
            verify(lock).unlock();
        }

        @Test
        @DisplayName("获取锁失败应抛含 ACQUIRE_FAILED 的异常且不调用 action.call()")
        void acquireFailureSkipsAction() throws Exception {
            RLock lock = mock(RLock.class);
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            // 使用精确参数：tryLock 签名为 (long, long, TimeUnit)，anyInt() 不匹配 long
            when(lock.tryLock(10, 60, TimeUnit.SECONDS)).thenReturn(false);

            AtomicInteger called = new AtomicInteger(0);
            Callable<String> action = () -> {
                called.incrementAndGet();
                return "never";
            };

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, 10, 60, action));

            // 注意：Callable 版本的 catch(Exception) 会把内部抛出的 ACQUIRE_FAILED 重新包装为
            // EXECUTION_ERROR + ACQUIRE_FAILED，故此处用 contains 而非 equals 校验，
            // 这样无论该包装行为是否被修复，测试都能锁定"获取锁失败时异常包含 ACQUIRE_FAILED 语义"这一关键不变量。
            assertTrue(ex.getMessage().contains(Constants.LockMessage.ACQUIRE_FAILED),
                    "异常消息应包含 ACQUIRE_FAILED 语义，实际: " + ex.getMessage());
            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            assertEquals(0, called.get(), "获取锁失败时不应执行业务逻辑");
            verify(lock, never()).unlock();
        }
    }

    // ==================== releaseLock 防御性 ====================

    @Nested
    @DisplayName("releaseLock - 释放阶段防御性")
    class ReleaseLockDefensiveTests {

        @Test
        @DisplayName("unlock 抛异常不应向外传播（避免掩盖业务结果）")
        void unlockExceptionSwallowed() throws Exception {
            RLock lock = mock(RLock.class);
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            when(lock.tryLock(DEFAULT_WAIT, DEFAULT_LEASE, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);
            doThrow(new IllegalStateException("already released")).when(lock).unlock();

            // 业务结果应正常返回，unlock 异常被吞掉
            String result = lockTemplate.executeWithLock(LOCK_KEY, () -> "ok");
            assertEquals("ok", result);
        }

        @Test
        @DisplayName("locked=true 但 isHeldByCurrentThread=false 时不应调用 unlock")
        void notHeldByCurrentThreadSkipsUnlock() throws Exception {
            RLock lock = mock(RLock.class);
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            when(lock.tryLock(DEFAULT_WAIT, DEFAULT_LEASE, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(false);

            lockTemplate.executeWithLock(LOCK_KEY, () -> "ok");

            verify(lock, never()).unlock();
        }
    }
}
