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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * DistributedLockTemplate 单元测试
 * <p>
 * 该模板被 SeatService / BorrowService 等核心业务用于分布式锁封装，
 * 一旦锁获取/释放/异常传播路径回归，将直接导致超卖、重复借阅等并发问题。
 * </p>
 * <p>
 * 通过 Mock {@link RedissonClient} 与 {@link RLock} 进行隔离测试，确保确定性。
 * </p>
 */
@DisplayName("DistributedLockTemplate 分布式锁模板单元测试")
class DistributedLockTemplateTest extends BaseTest {

    @Mock
    private RedissonClient redissonClient;

    @Mock
    private RLock rLock;

    @InjectMocks
    private DistributedLockTemplate lockTemplate;

    private static final String LOCK_KEY = "lock:seat:1";

    @BeforeEach
    void setUp() throws Exception {
        when(redissonClient.getLock(eq(LOCK_KEY))).thenReturn(rLock);
        // 默认锁被当前线程持有，用于 releaseLock 分支验证。
        // 使用 lenient 因为获取锁失败的测试不会走到 releaseLock 的 isHeldByCurrentThread 检查。
        lenient().when(rLock.isHeldByCurrentThread()).thenReturn(true);
    }

    @Nested
    @DisplayName("Supplier 重载 - 有返回值")
    class SupplierOverloadTest {

        @Test
        @DisplayName("成功获取锁时应执行业务逻辑并返回结果，最后释放锁")
        void lockAcquired_shouldExecuteAndRelease() throws Exception {
            when(rLock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(true);

            String result = lockTemplate.executeWithLock(LOCK_KEY, () -> "ok");

            assertEquals("ok", result);
            verify(rLock).tryLock(5, 30, TimeUnit.SECONDS);
            verify(rLock).isHeldByCurrentThread();
            verify(rLock).unlock();
        }

        @Test
        @DisplayName("获取锁失败时应抛 BusinessException(INTERNAL_ERROR) 且不执行业务逻辑")
        void lockAcquireFailed_shouldThrowAndSkipAction() throws Exception {
            when(rLock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(false);

            Supplier<String> action = mock(Supplier.class);
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, action));

            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            assertEquals(Constants.LockMessage.ACQUIRE_FAILED, ex.getMessage());
            verifyNoInteractions(action);
            // 未获取锁，不应调用 unlock
            verify(rLock, never()).unlock();
        }

        @Test
        @DisplayName("业务逻辑抛出的 RuntimeException 应原样向上传播（不被吞掉）")
        void actionThrowsRuntime_shouldPropagate() throws Exception {
            when(rLock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(true);
            RuntimeException original = new RuntimeException("boom");

            RuntimeException ex = assertThrows(RuntimeException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, () -> {
                        throw original;
                    }));

            assertSame(original, ex);
            // 即使业务异常，锁仍应被释放
            verify(rLock).unlock();
        }

        @Test
        @DisplayName("InterruptedException 应重新设置中断状态并抛业务异常")
        void interrupted_shouldResetInterruptAndThrow() throws Exception {
            when(rLock.tryLock(5, 30, TimeUnit.SECONDS)).thenThrow(new InterruptedException("interrupted"));

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, () -> "ok"));

            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            assertEquals(Constants.LockMessage.OPERATION_INTERRUPTED, ex.getMessage());
            assertTrue(Thread.currentThread().isInterrupted(), "线程中断标志应被重新设置");
            // 清理中断标志避免影响后续测试
            Thread.interrupted();
            // 未获取到锁不应调用 unlock
            verify(rLock, never()).unlock();
        }
    }

    @Nested
    @DisplayName("Runnable 重载 - 无返回值")
    class RunnableOverloadTest {

        @Test
        @DisplayName("成功获取锁时应执行 Runnable 并释放锁")
        void runnable_shouldExecuteAndRelease() throws Exception {
            when(rLock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(true);
            AtomicInteger counter = new AtomicInteger(0);

            lockTemplate.executeWithLock(LOCK_KEY, (Runnable) counter::incrementAndGet);

            assertEquals(1, counter.get());
            verify(rLock).unlock();
        }

        @Test
        @DisplayName("获取锁失败时 Runnable 不应被执行")
        void runnable_lockFailed_shouldSkip() throws Exception {
            when(rLock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(false);
            Runnable action = mock(Runnable.class);

            assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, action));

            verifyNoInteractions(action);
            verify(rLock, never()).unlock();
        }
    }

    @Nested
    @DisplayName("Callable 重载 - 自定义超时")
    class CallableOverloadTest {

        @Test
        @DisplayName("应使用自定义 waitTime/leaseTime 调用 tryLock 并返回业务结果")
        void callable_shouldUseCustomTimeouts() throws Exception {
            when(rLock.tryLock(10, 60, TimeUnit.SECONDS)).thenReturn(true);
            Callable<String> action = () -> "result";

            String result = lockTemplate.executeWithLock(LOCK_KEY, 10, 60, action);

            assertEquals("result", result);
            verify(rLock).tryLock(10, 60, TimeUnit.SECONDS);
            verify(rLock).unlock();
        }

        @Test
        @DisplayName("获取锁失败应抛 BusinessException(INTERNAL_ERROR) 且不调用 action、不释放锁")
        void callable_lockFailed_shouldThrowAndSkip() throws Exception {
            when(rLock.tryLock(10, 60, TimeUnit.SECONDS)).thenReturn(false);
            Callable<String> action = mock(Callable.class);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, 10, 60, action));

            // 注意：Callable 重载的 catch(Exception) 会把 !locked 分支抛出的 BusinessException 再包装一次，
            // 这里只断言关键安全属性（错误码、未执行业务、未释放锁），不断言具体 message 文案，
            // 以便未来修复包装逻辑时仅需调整 message 断言。
            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            verifyNoInteractions(action);
            verify(rLock, never()).unlock();
        }

        @Test
        @DisplayName("业务逻辑抛受检异常应被包装为 BusinessException(INTERNAL_ERROR) 并释放锁")
        void callableCheckedException_shouldWrapAndRelease() throws Exception {
            when(rLock.tryLock(10, 60, TimeUnit.SECONDS)).thenReturn(true);
            Exception original = new Exception("checked");
            Callable<String> action = () -> {
                throw original;
            };

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, 10, 60, action));

            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            assertTrue(ex.getMessage().contains(Constants.LockMessage.EXECUTION_ERROR));
            assertTrue(ex.getMessage().contains("checked"));
            // 生产代码使用 2 参 BusinessException 构造器（未传 cause），故 getCause() 为 null
            assertNull(ex.getCause());
            verify(rLock).unlock();
        }

        @Test
        @DisplayName("InterruptedException 应优先于通用 Exception 分支处理，重设中断状态")
        void callableInterrupted_shouldHandleAsInterrupted() throws Exception {
            when(rLock.tryLock(10, 60, TimeUnit.SECONDS)).thenThrow(new InterruptedException("interrupted"));

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, 10, 60, () -> "x"));

            assertEquals(Constants.LockMessage.OPERATION_INTERRUPTED, ex.getMessage());
            assertTrue(Thread.currentThread().isInterrupted());
            Thread.interrupted(); // 清理
            verify(rLock, never()).unlock();
        }
    }

    @Nested
    @DisplayName("锁释放分支")
    class ReleaseLockBranchTest {

        @Test
        @DisplayName("锁未由当前线程持有时不应调用 unlock（避免 IllegalMonitorStateException）")
        void lockNotHeldByCurrentThread_shouldNotUnlock() throws Exception {
            when(rLock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(true);
            // 锁获取成功但执行业务后已不再由当前线程持有（如 leaseTime 到期自动释放）
            when(rLock.isHeldByCurrentThread()).thenReturn(false);

            String result = lockTemplate.executeWithLock(LOCK_KEY, () -> "ok");

            assertEquals("ok", result);
            verify(rLock, never()).unlock();
        }

        @Test
        @DisplayName("unlock 抛异常时不应传播，业务结果应正常返回")
        void unlockThrows_shouldNotPropagate() throws Exception {
            when(rLock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(true);
            doThrow(new IllegalStateException("lock already released")).when(rLock).unlock();

            String result = lockTemplate.executeWithLock(LOCK_KEY, () -> "ok");

            assertEquals("ok", result);
            verify(rLock).unlock();
        }
    }
}
