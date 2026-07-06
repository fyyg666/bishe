package com.library.system.template;

import com.library.system.base.BaseTest;
import com.library.system.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * DistributedLockTemplate 单元测试
 * <p>
 * 该模板被座位预约、借阅等核心业务用于并发互斥。锁的获取失败、释放、中断、异常包装
 * 任何一个回归都会导致超卖或死锁。覆盖以下风险行为：
 * <ul>
 *   <li>Supplier 重载：成功路径执行业务并释放锁</li>
 *   <li>锁获取失败：抛 BusinessException 且不执行业务</li>
 *   <li>业务异常：原样传播且仍释放锁（防死锁）</li>
 *   <li>InterruptedException：恢复中断标志并抛业务异常</li>
 *   <li>Callable 重载：受检异常被包装为 BusinessException</li>
 *   <li>未持锁 / 非当前线程持锁时不调用 unlock（防 IllegalMonitorStateException）</li>
 * </ul>
 */
@DisplayName("DistributedLockTemplate 分布式锁模板测试")
class DistributedLockTemplateTest extends BaseTest {

    @Mock
    private RedissonClient redissonClient;

    @Mock
    private RLock lock;

    private DistributedLockTemplate lockTemplate;

    // 由于不同测试对 lock 行为有差异，在每个用例内显式绑定 mock 后构造被测对象
    private void bindLock() {
        when(redissonClient.getLock(anyString())).thenReturn(lock);
        lockTemplate = new DistributedLockTemplate(redissonClient);
    }

    @Nested
    @DisplayName("executeWithLock(key, Supplier) 有返回值重载")
    class SupplierOverloadTests {

        @Test
        @DisplayName("成功获取锁：执行业务并返回结果，最终释放锁")
        void happyPath_returnsResultAndReleasesLock() throws Exception {
            bindLock();
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            String result = lockTemplate.executeWithLock("lock:1",
                    () -> "computed-value");

            assertEquals("computed-value", result);
            verify(redissonClient).getLock("lock:1");
            verify(lock).tryLock(eq(5L), eq(30L), eq(TimeUnit.SECONDS));
            verify(lock).unlock();
        }

        @Test
        @DisplayName("锁获取失败：抛 ACQUIRE_FAILED 业务异常且不执行业务")
        void acquireFails_throwsAndSkipsAction() throws Exception {
            bindLock();
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(false);

            AtomicInteger callCount = new AtomicInteger();
            BusinessException ex = assertThrows(BusinessException.class, () ->
                    lockTemplate.executeWithLock("lock:2",
                            (Supplier<String>) () -> {
                                callCount.incrementAndGet();
                                return "should-not-run";
                            }));

            assertEquals(0, callCount.get(), "锁未获取时业务不应执行");
            verify(lock, never()).unlock();
            assertNotNull(ex);
        }

        @Test
        @DisplayName("业务抛 RuntimeException：异常原样传播，锁仍被释放")
        void actionThrows_lockStillReleased() throws Exception {
            bindLock();
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            assertThrows(IllegalStateException.class, () ->
                    lockTemplate.executeWithLock("lock:3",
                            (Supplier<String>) () -> {
                                throw new IllegalStateException("boom");
                            }));

            verify(lock).unlock();
        }

        @Test
        @DisplayName("线程被中断：恢复中断标志并抛 OPERATION_INTERRUPTED")
        void interrupted_restoresInterruptAndThrows() throws Exception {
            bindLock();
            // 模拟 tryLock 抛 InterruptedException
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS)))
                    .thenThrow(new InterruptedException("interrupted"));

            BusinessException ex = assertThrows(BusinessException.class, () ->
                    lockTemplate.executeWithLock("lock:4", (Supplier<String>) () -> "x"));

            assertTrue(Thread.currentThread().isInterrupted(),
                    "InterruptedException 必须重新设置中断标志");
            // 清理中断标志，避免污染后续用例
            Thread.interrupted();
            assertNotNull(ex);
            verify(lock, never()).unlock();
        }
    }

    @Nested
    @DisplayName("executeWithLock(key, Runnable) 无返回值重载")
    class RunnableOverloadTests {

        @Test
        @DisplayName("成功路径：执行 Runnable，行为委托到 Supplier 变体")
        void runnableOverload_delegatesToSupplier() throws Exception {
            bindLock();
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            AtomicBoolean ran = new AtomicBoolean(false);
            lockTemplate.executeWithLock("lock:r", () -> ran.set(true));

            assertTrue(ran.get());
            verify(lock).unlock();
        }
    }

    @Nested
    @DisplayName("executeWithLock(key, waitTime, leaseTime, Callable) 自定义超时重载")
    class CallableOverloadTests {

        @Test
        @DisplayName("成功路径：使用自定义 waitTime/leaseTime 调用 tryLock")
        void happyPath_usesCustomTimeouts() throws Exception {
            bindLock();
            when(lock.tryLock(eq(10L), eq(60L), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            Integer result = lockTemplate.executeWithLock("lock:c", 10, 60,
                    () -> 42);

            assertEquals(42, result);
            verify(lock).tryLock(eq(10L), eq(60L), eq(TimeUnit.SECONDS));
            verify(lock).unlock();
        }

        @Test
        @DisplayName("Callable 抛受检异常：被包装为 BusinessException")
        void callableThrowsCheckedException_wrappedAsBusinessException() throws Exception {
            bindLock();
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            BusinessException ex = assertThrows(BusinessException.class, () ->
                    lockTemplate.executeWithLock("lock:e", 5, 30,
                            (Callable<Integer>) () -> {
                                throw new Exception("checked-failure");
                            }));

            assertNotNull(ex);
            // 受检异常被包装后，锁仍应释放（防死锁）
            verify(lock).unlock();
        }

        @Test
        @DisplayName("Callable 抛 RuntimeException：被包装为 BusinessException")
        void callableThrowsRuntime_wrappedAsBusinessException() throws Exception {
            bindLock();
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            assertThrows(BusinessException.class, () ->
                    lockTemplate.executeWithLock("lock:r2", 5, 30,
                            (Callable<Integer>) () -> {
                                throw new IllegalStateException("runtime");
                            }));
            verify(lock).unlock();
        }

        @Test
        @DisplayName("锁获取失败：抛 BusinessException 且不调用 Callable")
        void callableAcquireFails_skipsCall() throws Exception {
            bindLock();
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(false);

            AtomicBoolean called = new AtomicBoolean();
            assertThrows(BusinessException.class, () ->
                    lockTemplate.executeWithLock("lock:f", 5, 30,
                            (Callable<Integer>) () -> {
                                called.set(true);
                                return 1;
                            }));
            assertFalse(called.get());
            verify(lock, never()).unlock();
        }
    }

    @Nested
    @DisplayName("releaseLock 释放语义")
    class ReleaseLockSemanticsTests {

        @Test
        @DisplayName("当前线程未持锁时不调用 unlock（防 IllegalMonitorStateException）")
        void lockNotHeldByCurrentThread_doesNotUnlock() throws Exception {
            bindLock();
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(false);

            lockTemplate.executeWithLock("lock:nh", () -> "ok");

            // 锁虽获取但非当前线程持有时不应 unlock
            verify(lock, never()).unlock();
        }

        @Test
        @DisplayName("unlock 抛异常被吞掉，不影响业务结果传播")
        void unlockThrowsException_swallowed() throws Exception {
            bindLock();
            when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);
            doThrow(new IllegalStateException("already released"))
                    .when(lock).unlock();

            // 业务正常返回，unlock 异常仅记录日志
            String result = lockTemplate.executeWithLock("lock:ue", () -> "ok");
            assertEquals("ok", result);
        }
    }
}
