package com.library.system.template;

import com.library.system.base.BaseTest;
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
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 分布式锁模板单元测试
 * <p>
 * {@link DistributedLockTemplate} 被座位预约、借阅等关键业务用作并发原语，
 * 锁释放正确性（isHeldByCurrentThread 守卫）与异常包装直接影响系统一致性。
 * 重点覆盖：获取成功/失败、InterruptedException 重中断、Callable 异常包装、
 * 非 Redisson 持有时的释放跳过。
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

    @Nested
    @DisplayName("executeWithLock(Supplier) - 有返回值")
    class SupplierOverloadTests {

        @Test
        void executeWithLock_lockAcquired_shouldRunActionAndReturnAndRelease() throws Exception {
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            when(lock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            Supplier<String> action = () -> "result";

            String result = lockTemplate.executeWithLock(LOCK_KEY, action);

            assertEquals("result", result);
            verify(lock).tryLock(5, 30, TimeUnit.SECONDS);
            verify(lock).unlock();
        }

        @Test
        void executeWithLock_lockNotAcquired_shouldThrowBusinessExceptionAndNotRelease() throws Exception {
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            when(lock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(false);

            Supplier<String> action = spy(new Supplier<>() {
                @Override public String get() { return "should-not-run"; }
            });

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, action));

            assertTrue(ex.getMessage().contains("系统繁忙"));
            verify(action, never()).get();
            verify(lock, never()).unlock();
        }

        @Test
        void executeWithLock_actionThrowsRuntime_shouldPropagateAndStillRelease() throws Exception {
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            when(lock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            Supplier<String> action = () -> {
                throw new IllegalStateException("boom");
            };

            IllegalStateException ex = assertThrows(IllegalStateException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, action));
            assertEquals("boom", ex.getMessage());
            // 业务异常后仍应释放锁，避免锁泄漏
            verify(lock).unlock();
        }

        @Test
        void executeWithLock_lockNotHeldByCurrentThread_shouldSkipUnlock() throws Exception {
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            when(lock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(true);
            // 锁已被其他线程持有时 isHeldByCurrentThread 返回 false
            when(lock.isHeldByCurrentThread()).thenReturn(false);

            String result = lockTemplate.executeWithLock(LOCK_KEY, () -> "ok");

            assertEquals("ok", result);
            verify(lock, never()).unlock();
        }

        @Test
        void executeWithLock_tryLockInterrupted_shouldThrowBusinessAndReInterrupt() throws Exception {
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            // RLock.tryLock 签名为 (long, long, TimeUnit)，int 入参会被拓宽为 long，
            // 因此必须用 anyLong() 匹配，否则 Mockito 严格模式会抛 PotentialStubbingProblem。
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS)))
                    .thenThrow(new InterruptedException("interrupted"));

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, () -> "ok"));
            assertTrue(ex.getMessage().contains("操作被中断"));
            // 应重新设置中断标志
            assertTrue(Thread.interrupted(), "应重新设置线程中断标志");
            verify(lock, never()).unlock();
        }
    }

    @Nested
    @DisplayName("executeWithLock(Runnable) - 无返回值")
    class RunnableOverloadTests {

        @Test
        void executeWithLock_runnable_shouldDelegateAndRelease() throws Exception {
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            when(lock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            boolean[] ran = {false};
            Runnable action = () -> ran[0] = true;

            lockTemplate.executeWithLock(LOCK_KEY, action);

            assertTrue(ran[0]);
            verify(lock).unlock();
        }

        @Test
        void executeWithLock_runnableLockNotAcquired_shouldThrowAndNotRun() throws Exception {
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            when(lock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(false);

            Runnable action = mock(Runnable.class);

            assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, action));
            verify(action, never()).run();
        }
    }

    @Nested
    @DisplayName("executeWithLock(Callable) - 自定义超时")
    class CallableOverloadTests {

        @Test
        void executeWithLock_customTimes_shouldUseCustomWaitAndLease() throws Exception {
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            when(lock.tryLock(10, 60, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            Callable<String> action = () -> "callable-result";

            String result = lockTemplate.executeWithLock(LOCK_KEY, 10, 60, action);

            assertEquals("callable-result", result);
            verify(lock).tryLock(10, 60, TimeUnit.SECONDS);
            verify(lock).unlock();
        }

        @Test
        void executeWithLock_callableThrowsCheckedException_shouldWrapInBusinessException() throws Exception {
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            // RLock.tryLock 签名为 (long, long, TimeUnit)，须用 anyLong() 匹配。
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            Callable<String> action = () -> {
                throw new Exception("checked failure");
            };

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, 10, 60, action));
            assertTrue(ex.getMessage().contains("业务逻辑执行异常"));
            assertTrue(ex.getMessage().contains("checked failure"));
            verify(lock).unlock();
        }

        @Test
        void executeWithLock_callableLockNotAcquired_shouldThrowBusinessAndNotCallAction() throws Exception {
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            when(lock.tryLock(10, 60, TimeUnit.SECONDS)).thenReturn(false);

            Callable<String> action = mock(Callable.class);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, 10, 60, action));
            assertTrue(ex.getMessage().contains("系统繁忙"));
            verify(action, never()).call();
            verify(lock, never()).unlock();
        }
    }
}
