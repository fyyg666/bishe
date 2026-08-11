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
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import org.junit.jupiter.api.BeforeEach;

import static org.mockito.Mockito.*;

/**
 * {@link DistributedLockTemplate} 单元测试。
 * <p>
 * 该模板封装了 Redisson 分布式锁的获取/执行/释放通用模式，被座位预约、借阅、库存扣减等
 * 多个并发敏感业务复用。其正确性依赖三个关键不变量：
 * <ol>
 *   <li>锁获取失败时抛出 {@link BusinessException} 而非静默执行业务</li>
 *   <li>{@link InterruptedException} 被捕获后必须重新设置中断标志（避免中断信号丢失）</li>
 *   <li>{@code releaseLock} 仅在 {@code lock.isHeldByCurrentThread()} 为 true 时调用 unlock，
 *       避免抛出 {@code IllegalMonitorStateException}</li>
 * </ol>
 * 此前完全无测试覆盖，任一不变量回归将导致并发业务数据错乱或锁泄漏。
 * 本测试以 mock 的 {@link RedissonClient}/{@link RLock} 隔离 Redis 依赖，
 * 覆盖三个 {@code executeWithLock} 重载的所有者成功/失败/中断/异常路径。
 * </p>
 */
@DisplayName("DistributedLockTemplate 分布式锁模板测试")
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
        when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
    }

    // ==================== Supplier 版本 ====================

    @Nested
    @DisplayName("executeWithLock(String, Supplier<T>) 有返回值版本")
    class SupplierVersionTests {

        @Test
        @DisplayName("锁获取成功且业务正常 - 返回业务结果，锁被释放")
        void success_returnsResultAndReleasesLock() throws Exception {
            when(lock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);
            Supplier<String> action = () -> "ok";

            String result = lockTemplate.executeWithLock(LOCK_KEY, action);

            assertEquals("ok", result);
            verify(redissonClient).getLock(LOCK_KEY);
            verify(lock).tryLock(5, 30, TimeUnit.SECONDS);
            verify(lock).isHeldByCurrentThread();
            verify(lock).unlock();
        }

        @Test
        @DisplayName("锁获取失败 - 抛 BusinessException(ACQUIRE_FAILED)，不调用业务，不调用 unlock")
        void acquireFails_throwsBusinessException() throws Exception {
            when(lock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(false);
            Supplier<String> action = mock(Supplier.class);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, action));

            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            assertEquals(Constants.LockMessage.ACQUIRE_FAILED, ex.getMessage());
            verifyNoInteractions(action);
            // locked=false，releaseLock 不应调用 unlock
            verify(lock, never()).unlock();
        }

        @Test
        @DisplayName("tryLock 抛 InterruptedException - 重新设置中断标志并抛 BusinessException")
        void interrupted_resetsInterruptFlagAndThrows() throws Exception {
            when(lock.tryLock(5, 30, TimeUnit.SECONDS))
                    .thenThrow(new InterruptedException("test"));
            Supplier<String> action = mock(Supplier.class);

            // 测试前确保中断状态干净
            assertFalse(Thread.currentThread().isInterrupted(),
                    "测试前线程不应处于中断状态");

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, action));

            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            assertEquals(Constants.LockMessage.OPERATION_INTERRUPTED, ex.getMessage());
            // 关键不变量：中断标志应被重新设置
            assertTrue(Thread.currentThread().isInterrupted(),
                    "InterruptedException 被捕获后必须重新设置中断标志");
            // 清理中断状态以免影响后续测试
            Thread.interrupted();
            verifyNoInteractions(action);
            // locked 仍为 false，不应 unlock
            verify(lock, never()).unlock();
        }

        @Test
        @DisplayName("业务抛出 RuntimeException - 异常向上传播，但锁仍被释放")
        void businessThrows_propagatesAndReleasesLock() throws Exception {
            when(lock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);
            RuntimeException businessError = new RuntimeException("业务失败");
            Supplier<String> action = () -> {
                throw businessError;
            };

            RuntimeException ex = assertThrows(RuntimeException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, action));

            assertSame(businessError, ex);
            // 关键不变量：即使业务抛异常，finally 块仍应释放锁
            verify(lock).unlock();
        }

        @Test
        @DisplayName("业务抛异常但锁已不由当前线程持有 - 不调用 unlock 避免 IllegalMonitorStateException")
        void businessThrows_lockNotHeld_doesNotUnlock() throws Exception {
            when(lock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(true);
            // 锁租约过期或被强制释放
            when(lock.isHeldByCurrentThread()).thenReturn(false);
            Supplier<String> action = () -> {
                throw new RuntimeException("fail");
            };

            assertThrows(RuntimeException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, action));

            // isHeldByCurrentThread=false 时不调用 unlock
            verify(lock, never()).unlock();
        }

        @Test
        @DisplayName("unlock 抛异常 - 不向上传播，业务结果仍正常返回")
        void unlockThrows_swallowedAndResultReturned() throws Exception {
            when(lock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);
            doThrow(new IllegalStateException("锁已过期")).when(lock).unlock();

            String result = lockTemplate.executeWithLock(LOCK_KEY, () -> "ok");

            assertEquals("ok", result, "unlock 异常应被吞掉，不影响业务结果");
            verify(lock).unlock();
        }
    }

    // ==================== Runnable 版本 ====================

    @Nested
    @DisplayName("executeWithLock(String, Runnable) 无返回值版本")
    class RunnableVersionTests {

        @Test
        @DisplayName("Runnable 委托 Supplier 版本 - 正常执行并释放锁")
        void runnable_delegatesAndReleasesLock() throws Exception {
            when(lock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);
            Runnable action = mock(Runnable.class);

            lockTemplate.executeWithLock(LOCK_KEY, action);

            verify(action).run();
            verify(lock).unlock();
        }

        @Test
        @DisplayName("Runnable 锁获取失败 - 抛 BusinessException，不执行业务")
        void runnable_acquireFails_throws() throws Exception {
            when(lock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(false);
            Runnable action = mock(Runnable.class);

            assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, action));

            verifyNoInteractions(action);
        }
    }

    // ==================== Callable 版本（自定义超时） ====================

    @Nested
    @DisplayName("executeWithLock(String, int, int, Callable<T>) 自定义超时版本")
    class CallableVersionTests {

        @Test
        @DisplayName("使用自定义 waitTime/leaseTime - 透传给 tryLock")
        void customTimeouts_passedToTryLock() throws Exception {
            when(lock.tryLock(10, 60, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);
            Callable<String> action = () -> "done";

            String result = lockTemplate.executeWithLock(LOCK_KEY, 10, 60, action);

            assertEquals("done", result);
            verify(lock).tryLock(10, 60, TimeUnit.SECONDS);
            verify(lock).unlock();
        }

        @Test
        @DisplayName("Callable 业务抛受检异常 - 包装为 BusinessException(EXECUTION_ERROR)")
        void callableCheckedException_wrappedInBusinessException() throws Exception {
            when(lock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);
            Callable<String> action = () -> {
                throw new Exception("受检异常");
            };

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, 5, 30, action));

            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            assertTrue(ex.getMessage().contains(Constants.LockMessage.EXECUTION_ERROR),
                    "异常消息应包含 EXECUTION_ERROR 前缀");
            assertTrue(ex.getMessage().contains("受检异常"),
                    "异常消息应包含原始异常信息");
            // 即使业务抛异常，锁仍应被释放
            verify(lock).unlock();
        }

        @Test
        @DisplayName("Callable 业务抛 RuntimeException - 仍被包装为 BusinessException")
        void callableRuntimeException_wrappedInBusinessException() throws Exception {
            when(lock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);
            Callable<String> action = () -> {
                throw new RuntimeException("运行时异常");
            };

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, 5, 30, action));

            // Callable 版本的 catch (Exception) 会捕获 RuntimeException
            assertTrue(ex.getMessage().contains("运行时异常"));
            verify(lock).unlock();
        }

        @Test
        @DisplayName("Callable tryLock 抛 InterruptedException - 重新设置中断标志，不包装为 EXECUTION_ERROR")
        void callableInterrupted_takesPrecedenceOverGenericException() throws Exception {
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS)))
                    .thenThrow(new InterruptedException("test"));
            Callable<String> action = mock(Callable.class);

            assertFalse(Thread.currentThread().isInterrupted(),
                    "测试前线程不应处于中断状态");

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, 5, 30, action));

            assertEquals(Constants.LockMessage.OPERATION_INTERRUPTED, ex.getMessage());
            assertTrue(Thread.currentThread().isInterrupted(),
                    "InterruptedException 被捕获后必须重新设置中断标志");
            Thread.interrupted();
            verifyNoInteractions(action);
            verify(lock, never()).unlock();
        }

        @Test
        @DisplayName("Callable 锁获取失败 - 抛 BusinessException(ACQUIRE_FAILED)")
        void callableAcquireFails_throws() throws Exception {
            when(lock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(false);
            Callable<String> action = mock(Callable.class);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, 5, 30, action));

            assertEquals(Constants.LockMessage.ACQUIRE_FAILED, ex.getMessage());
            verifyNoInteractions(action);
            verify(lock, never()).unlock();
        }
    }
}
