package com.library.system.template;

import com.library.system.base.BaseTest;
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
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 分布式锁模板测试
 * <p>
 * 该模板是座位预约、借阅等高并发场景的并发控制核心。锁获取失败、中断、
 * 业务异常、释放等任一分支回归都可能引发超卖或锁泄漏。本测试覆盖
 * 成功获取、获取失败、中断恢复、业务异常包装与锁释放等关键路径。
 */
@DisplayName("DistributedLockTemplate 分布式锁测试")
class DistributedLockTemplateTest extends BaseTest {

    @Mock
    private RedissonClient redissonClient;

    @Mock
    private RLock rLock;

    @InjectMocks
    private DistributedLockTemplate lockTemplate;

    private static final String LOCK_KEY = "lock:seat:1";

    @Nested
    @DisplayName("Supplier 重载")
    class SupplierOverloadTests {

        @Test
        @DisplayName("成功获取锁应执行业务并返回结果且释放锁")
        void executeWithLock_success_shouldRunAndRelease() throws Exception {
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(rLock);
            when(rLock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(true);
            when(rLock.isHeldByCurrentThread()).thenReturn(true);

            String result = lockTemplate.executeWithLock(LOCK_KEY, () -> "OK");

            assertEquals("OK", result);
            verify(rLock).unlock();
        }

        @Test
        @DisplayName("获取锁失败应抛BusinessException且不释放锁")
        void executeWithLock_acquireFailed_shouldThrowAndNotRelease() throws Exception {
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(rLock);
            when(rLock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(false);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, () -> "OK"));

            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            verify(rLock, never()).unlock();
        }

        @Test
        @DisplayName("tryLock被中断应抛BusinessException、恢复中断标志且不释放锁")
        void executeWithLock_interrupted_shouldThrowAndRestoreInterruptFlag() throws Exception {
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(rLock);
            when(rLock.tryLock(5, 30, TimeUnit.SECONDS)).thenThrow(new InterruptedException());

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, () -> "OK"));

            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            assertTrue(Thread.interrupted(), "中断标志应被恢复");
            verify(rLock, never()).unlock();
        }

        @Test
        @DisplayName("Runnable重载应在锁内执行且无返回值")
        void executeWithLock_runnable_shouldRunAction() throws Exception {
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(rLock);
            when(rLock.tryLock(5, 30, TimeUnit.SECONDS)).thenReturn(true);
            when(rLock.isHeldByCurrentThread()).thenReturn(true);

            AtomicBoolean ran = new AtomicBoolean(false);
            lockTemplate.executeWithLock(LOCK_KEY, () -> ran.set(true));

            assertTrue(ran.get());
            verify(rLock).unlock();
        }
    }

    @Nested
    @DisplayName("Callable 重载（自定义超时）")
    class CallableOverloadTests {

        @Test
        @DisplayName("应使用自定义等待/持有时间并返回业务结果")
        void executeWithLock_customTimeout_shouldUseGivenTimes() throws Exception {
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(rLock);
            when(rLock.tryLock(10, 60, TimeUnit.SECONDS)).thenReturn(true);
            when(rLock.isHeldByCurrentThread()).thenReturn(true);

            Callable<Integer> action = () -> 42;
            Integer result = lockTemplate.executeWithLock(LOCK_KEY, 10, 60, action);

            assertEquals(42, result);
            verify(rLock).tryLock(10, 60, TimeUnit.SECONDS);
            verify(rLock).unlock();
        }

        @Test
        @DisplayName("业务逻辑抛受检异常应包装为BusinessException且仍释放锁")
        void executeWithLock_actionThrows_shouldWrapAndRelease() throws Exception {
            when(redissonClient.getLock(LOCK_KEY)).thenReturn(rLock);
            when(rLock.tryLock(10, 60, TimeUnit.SECONDS)).thenReturn(true);
            when(rLock.isHeldByCurrentThread()).thenReturn(true);

            Callable<String> action = () -> { throw new Exception("db down"); };

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock(LOCK_KEY, 10, 60, action));

            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            assertTrue(ex.getMessage().contains("db down"));
            verify(rLock).unlock();
        }
    }
}
