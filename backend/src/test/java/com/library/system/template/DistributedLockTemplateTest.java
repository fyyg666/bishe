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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * {@link DistributedLockTemplate} 单元测试。
 * <p>
 * 该模板封装分布式锁的获取/执行/释放，被座位预约、借阅并发控制等业务关键流程依赖，
 * 属并发核心基础设施。其锁释放安全性、中断处理、异常包装与获取失败语义一旦回归，
 * 将导致锁泄漏（死锁）或误放行并发，风险极高，此前零覆盖。
 * </p>
 * <p>
 * 本测试锁定：获取成功时执行业务并释放锁、获取失败时抛业务异常且不执行/不释放、
 * 中断时恢复中断标志并抛业务异常、业务异常被包装为 BusinessException、以及
 * "未持有锁时不调用 unlock" 的安全性分支。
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

    private static final String LOCK_KEY = "lock:seat:1";

    // ==================== Supplier 重载 ====================

    @Nested
    @DisplayName("executeWithLock(key, Supplier) 有返回值重载")
    class SupplierOverloadTests {

        @Test
        @DisplayName("获取锁成功 - 执行业务、返回结果、释放锁")
        void acquireSuccess_runsActionAndReleasesLock() throws Exception {
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            when(lock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            String result = lockTemplate.executeWithLock(LOCK_KEY, () -> "done");

            assertEquals("done", result);
            verify(lock).unlock();
        }

        @Test
        @DisplayName("获取锁失败 - 抛业务异常、不执行业务、不释放锁")
        void acquireFails_throwsAndDoesNotRunOrRelease() throws Exception {
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            when(lock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(false);

            AtomicBoolean ran = new AtomicBoolean(false);
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, () -> {
                        ran.set(true);
                        return "should-not-run";
                    }));

            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            assertEquals(Constants.LockMessage.ACQUIRE_FAILED, ex.getMessage());
            assertFalse(ran.get(), "获取锁失败时不应执行业务逻辑");
            verify(lock, never()).unlock();
        }

        @Test
        @DisplayName("获取锁被中断 - 恢复中断标志、抛业务异常、不释放锁")
        void interrupted_restoresFlagAndThrows() throws Exception {
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            when(lock.tryLock(5, 30, TimeUnit.SECONDS))
                    .thenThrow(new InterruptedException());

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, () -> "should-not-run"));

            assertEquals(Constants.LockMessage.OPERATION_INTERRUPTED, ex.getMessage());
            // 中断标志应被恢复（Thread.interrupted() 同时校验并清除，避免污染后续测试）
            assertTrue(Thread.interrupted(), "中断标志应被恢复");
            verify(lock, never()).unlock();
        }
    }

    // ==================== Runnable 重载 ====================

    @Nested
    @DisplayName("executeWithLock(key, Runnable) 无返回值重载")
    class RunnableOverloadTests {

        @Test
        @DisplayName("委托 Supplier 重载 - 执行 Runnable 并释放锁")
        void runnableOverload_delegatesAndReleases() throws Exception {
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            when(lock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            AtomicBoolean ran = new AtomicBoolean(false);
            lockTemplate.executeWithLock(LOCK_KEY, () -> ran.set(true));

            assertTrue(ran.get());
            verify(lock).unlock();
        }
    }

    // ==================== Callable 自定义超时重载 ====================

    @Nested
    @DisplayName("executeWithLock(key, wait, lease, Callable) 自定义超时重载")
    class CallableOverloadTests {

        @Test
        @DisplayName("获取锁成功 - 使用自定义超时执行业务并释放锁")
        void acquireSuccessWithCustomTimeout() throws Exception {
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            when(lock.tryLock(10, 60, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            Callable<String> action = () -> "custom";
            String result = lockTemplate.executeWithLock(LOCK_KEY, 10, 60, action);

            assertEquals("custom", result);
            verify(lock).tryLock(10, 60, TimeUnit.SECONDS);
            verify(lock).unlock();
        }

        @Test
        @DisplayName("业务抛受检异常 - 包装为 BusinessException 且仍释放锁")
        void actionThrowsChecked_wrappedAndLockReleased() throws Exception {
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            when(lock.tryLock(10, 60, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, 10, 60, () -> {
                        throw new Exception("boom");
                    }));

            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            assertTrue(ex.getMessage().startsWith(Constants.LockMessage.EXECUTION_ERROR));
            assertTrue(ex.getMessage().contains("boom"));
            // 关键：业务异常时锁仍被释放，避免锁泄漏
            verify(lock).unlock();
        }

        @Test
        @DisplayName("业务抛运行时异常 - 同样包装为 BusinessException 且释放锁")
        void actionThrowsRuntime_wrappedAndLockReleased() throws Exception {
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            when(lock.tryLock(10, 60, TimeUnit.SECONDS)).thenReturn(true);
            when(lock.isHeldByCurrentThread()).thenReturn(true);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, 10, 60, () -> {
                        throw new IllegalStateException("runtime-boom");
                    }));

            assertTrue(ex.getMessage().contains("runtime-boom"));
            verify(lock).unlock();
        }

        @Test
        @DisplayName("获取锁失败 - 抛业务异常且不释放锁（Callable 重载因 catch(Exception) 过宽会重新包装）")
        void acquireFails_throwsWithoutRelease() throws Exception {
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            when(lock.tryLock(10, 60, TimeUnit.SECONDS)).thenReturn(false);

            AtomicReference<String> ran = new AtomicReference<>("no");
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, 10, 60, () -> {
                        ran.set("yes");
                        return "should-not-run";
                    }));

            // 注意：Callable 重载的 catch(Exception e) 范围过宽，会捕获上方抛出的 ACQUIRE_FAILED
            // 并重新包装为 EXECUTION_ERROR + 原消息，与 Supplier 重载抛出的干净 ACQUIRE_FAILED 不同。
            // 此处锁定该现有行为以捕获错误处理逻辑的回归；若修正该不一致，需同步更新断言。
            assertTrue(ex.getMessage().startsWith(Constants.LockMessage.EXECUTION_ERROR),
                    "Callable 重载应将获取失败重新包装为 EXECUTION_ERROR");
            assertTrue(ex.getMessage().contains(Constants.LockMessage.ACQUIRE_FAILED),
                    "包装后仍应包含原始 ACQUIRE_FAILED 消息");
            assertEquals("no", ran.get());
            verify(lock, never()).unlock();
        }
    }

    // ==================== 释放安全性 ====================

    @Nested
    @DisplayName("锁释放安全性")
    class ReleaseSafetyTests {

        @Test
        @DisplayName("获取成功但锁已不再由当前线程持有（租约过期）- 不调用 unlock，避免 IllegalMonitorStateException")
        void lockNotHeldByCurrentThread_doesNotUnlock() throws Exception {
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(lock);
            when(lock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(true);
            // 租约过期/重入场景：isHeldByCurrentThread 返回 false
            when(lock.isHeldByCurrentThread()).thenReturn(false);

            String result = lockTemplate.executeWithLock(LOCK_KEY, () -> "ok");

            assertEquals("ok", result);
            verify(lock, never()).unlock();
        }
    }
}
