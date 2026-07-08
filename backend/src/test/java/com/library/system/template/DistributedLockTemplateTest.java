package com.library.system.template;

import com.library.system.base.BaseTest;
import com.library.system.common.Constants;
import com.library.system.enums.ErrorCode;
import com.library.system.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DistributedLockTemplate 单元测试
 *
 * <p>该模板是系统中唯一的分布式锁封装，被 SeatServiceImpl（座位预约并发控制）
 * 与 CompensationServiceImpl（赔偿单并发控制）共用。锁获取失败、业务异常时
 * 锁未释放、或中断未恢复标志位，都会直接导致座位超卖或死锁。本测试隔离 Redis，
 * 覆盖三个重载的获取/执行/释放/异常路径。</p>
 *
 * <p>注：不使用 Mockito mock {@code RLock} —— 该接口同时扩展 {@code Lock}、
 * {@code RLockAsync} 三个接口，Java 25 byte-buddy 无法对其 inline mock maker
 * 正确代理。改用 {@link StubRLock} 与 {@link StubRedissonClient} 基于
 * {@link Proxy} 的动态代理实现，零 Mockito 依赖、确定性、跨 Java 版本可用。</p>
 */
@DisplayName("DistributedLockTemplate 分布式锁单元测试")
class DistributedLockTemplateTest extends BaseTest {

    private StubRLock lock;
    private StubRedissonClient redissonClient;
    private DistributedLockTemplate lockTemplate;

    @BeforeEach
    void setUp() {
        lock = StubRLock.create();
        redissonClient = StubRedissonClient.create(lock.asLock());
        lockTemplate = new DistributedLockTemplate(redissonClient.asClient());
    }

    @Nested
    @DisplayName("Supplier 重载")
    class SupplierOverloadTests {

        @Test
        @DisplayName("获取锁成功应执行业务逻辑并返回结果，随后释放锁")
        void executeWithLock_supplier_acquireSuccess_shouldExecuteAndRelease() throws Exception {
            lock.tryLockReturns(true);
            lock.isHeldReturns(true);

            Supplier<String> action = () -> "result";

            String result = lockTemplate.executeWithLock("lock:key:1", action);

            assertEquals("result", result);
            assertEquals(1, lock.tryLockCount(), "tryLock 应被调用一次");
            assertEquals(5, lock.lastWaitTime(), "应使用默认等待时间 5 秒");
            assertEquals(30, lock.lastLeaseTime(), "应使用默认持有时间 30 秒");
            assertEquals(TimeUnit.SECONDS, lock.lastUnit());
            assertEquals(1, lock.unlockCount(), "锁应被释放一次");
        }

        @Test
        @DisplayName("获取锁失败应抛出ACQUIRE_FAILED异常且不执行业务逻辑")
        void executeWithLock_supplier_acquireFails_shouldThrowAndNotExecute() throws Exception {
            lock.tryLockReturns(false);

            boolean[] actionExecuted = {false};
            Supplier<String> action = () -> {
                actionExecuted[0] = true;
                return "should-not-reach";
            };

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock("lock:key:2", action));

            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            assertEquals(Constants.LockMessage.ACQUIRE_FAILED, ex.getMessage());
            assertFalse(actionExecuted[0], "获取锁失败时不应执行业务逻辑");
            assertEquals(0, lock.unlockCount(), "获取锁失败时不应调用 unlock");
        }

        @Test
        @DisplayName("业务逻辑抛出RuntimeException应原样向上传播，但仍释放锁")
        void executeWithLock_supplier_actionThrows_shouldPropagateAndRelease() throws Exception {
            lock.tryLockReturns(true);
            lock.isHeldReturns(true);

            IllegalStateException original = new IllegalStateException("boom");
            Supplier<String> action = () -> {
                throw original;
            };

            IllegalStateException thrown = assertThrows(IllegalStateException.class,
                    () -> lockTemplate.executeWithLock("lock:key:3", action));

            assertSame(original, thrown);
            assertEquals(1, lock.unlockCount(), "业务异常后仍应释放锁");
        }

        @Test
        @DisplayName("tryLock被中断应抛出OPERATION_INTERRUPTED并重新设置中断标志")
        void executeWithLock_supplier_interrupted_shouldThrowAndSetInterruptFlag() throws Exception {
            lock.tryLockThrows(new InterruptedException("interrupted"));

            Supplier<String> action = () -> "should-not-reach";

            try {
                BusinessException ex = assertThrows(BusinessException.class,
                        () -> lockTemplate.executeWithLock("lock:key:4", action));
                assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
                assertEquals(Constants.LockMessage.OPERATION_INTERRUPTED, ex.getMessage());
                assertTrue(Thread.currentThread().isInterrupted(),
                        "中断异常应重新设置线程中断标志");
            } finally {
                // 清理中断标志，避免影响后续测试
                Thread.interrupted();
            }
        }
    }

    @Nested
    @DisplayName("Runnable 重载")
    class RunnableOverloadTests {

        @Test
        @DisplayName("Runnable重载应执行动作并释放锁")
        void executeWithLock_runnable_shouldRunAction() throws Exception {
            lock.tryLockReturns(true);
            lock.isHeldReturns(true);

            boolean[] actionExecuted = {false};
            Runnable action = () -> actionExecuted[0] = true;

            lockTemplate.executeWithLock("lock:key:5", action);

            assertTrue(actionExecuted[0], "Runnable应被执行");
            assertEquals(1, lock.unlockCount(), "锁应被释放一次");
        }
    }

    @Nested
    @DisplayName("Callable 重载（自定义超时）")
    class CallableOverloadTests {

        @Test
        @DisplayName("Callable重载应使用自定义等待/持有时间并返回结果")
        void executeWithLock_callable_shouldUseCustomTimeouts() throws Exception {
            lock.tryLockReturns(true);
            lock.isHeldReturns(true);

            Callable<Integer> action = () -> 42;

            Integer result = lockTemplate.executeWithLock("lock:key:6", 10, 60, action);

            assertEquals(42, result);
            assertEquals(10, lock.lastWaitTime(), "应使用自定义等待时间 10 秒");
            assertEquals(60, lock.lastLeaseTime(), "应使用自定义持有时间 60 秒");
            assertEquals(TimeUnit.SECONDS, lock.lastUnit());
            assertEquals(1, lock.unlockCount(), "锁应被释放一次");
        }

        @Test
        @DisplayName("Callable业务逻辑抛出受检异常应被包装为BusinessException并释放锁")
        void executeWithLock_callable_actionThrowsChecked_shouldWrapAndRelease() throws Exception {
            lock.tryLockReturns(true);
            lock.isHeldReturns(true);

            Callable<String> action = () -> {
                throw new Exception("checked boom");
            };

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock("lock:key:7", 5, 30, action));

            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            assertTrue(ex.getMessage().contains(Constants.LockMessage.EXECUTION_ERROR),
                    "异常消息应包含执行异常前缀: " + ex.getMessage());
            assertTrue(ex.getMessage().contains("checked boom"),
                    "异常消息应包含原始异常信息: " + ex.getMessage());
            assertEquals(1, lock.unlockCount(), "异常后仍应释放锁");
        }

        @Test
        @DisplayName("Callable获取锁失败应抛出BusinessException且不执行业务逻辑")
        void executeWithLock_callable_acquireFails_shouldThrowAndNotExecute() throws Exception {
            lock.tryLockReturns(false);

            boolean[] actionExecuted = {false};
            Callable<String> action = () -> {
                actionExecuted[0] = true;
                return "should-not-reach";
            };

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> lockTemplate.executeWithLock("lock:key:8", 2, 10, action));

            // 注意：Callable 重载的 catch(Exception) 会捕获 if(!locked) 抛出的
            // BusinessException(ACQUIRE_FAILED) 并以 EXECUTION_ERROR 前缀再次包装，
            // 故实际消息为 "业务逻辑执行异常：系统繁忙，请稍后重试"。
            // 此处仅断言可观察行为：错误码、原始消息被保留、业务未执行、锁未释放。
            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
            assertTrue(ex.getMessage().contains(Constants.LockMessage.ACQUIRE_FAILED),
                    "异常消息应保留 ACQUIRE_FAILED 原文: " + ex.getMessage());
            assertFalse(actionExecuted[0]);
            assertEquals(0, lock.unlockCount(), "获取锁失败时不应调用 unlock");
        }
    }

    /**
     * RLock 的最小动态代理桩实现。
     *
     * <p>仅支持 DistributedLockTemplate 实际调用的方法：
     * {@code tryLock(long, long, TimeUnit)}、{@code isHeldByCurrentThread()}、
     * {@code unlock()}。其余方法（lockAsync、getName、getHoldCount 等）抛
     * {@link UnsupportedOperationException}，避免误用隐藏行为。</p>
     */
    static class StubRLock implements InvocationHandler {

        private Boolean tryLockResult;
        private Throwable tryLockThrowable;
        private boolean isHeldResult = true;

        private int tryLockCount = 0;
        private long lastWaitTime = -1;
        private long lastLeaseTime = -1;
        private TimeUnit lastUnit = null;
        private int unlockCount = 0;

        private RLock proxyInstance;

        static StubRLock create() {
            StubRLock handler = new StubRLock();
            handler.proxyInstance = (RLock) Proxy.newProxyInstance(
                    RLock.class.getClassLoader(),
                    new Class<?>[]{RLock.class},
                    handler);
            return handler;
        }

        RLock asLock() {
            return proxyInstance;
        }

        StubRLock tryLockReturns(boolean value) {
            this.tryLockResult = value;
            this.tryLockThrowable = null;
            return this;
        }

        StubRLock tryLockThrows(Throwable t) {
            this.tryLockThrowable = t;
            return this;
        }

        StubRLock isHeldReturns(boolean value) {
            this.isHeldResult = value;
            return this;
        }

        int tryLockCount() {
            return tryLockCount;
        }

        int unlockCount() {
            return unlockCount;
        }

        long lastWaitTime() {
            return lastWaitTime;
        }

        long lastLeaseTime() {
            return lastLeaseTime;
        }

        TimeUnit lastUnit() {
            return lastUnit;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            String name = method.getName();
            // tryLock(long waitTime, long leaseTime, TimeUnit unit)
            if ("tryLock".equals(name) && args != null && args.length == 3
                    && args[0] instanceof Long && args[1] instanceof Long
                    && args[2] instanceof TimeUnit) {
                tryLockCount++;
                lastWaitTime = (Long) args[0];
                lastLeaseTime = (Long) args[1];
                lastUnit = (TimeUnit) args[2];
                if (tryLockThrowable != null) {
                    throw tryLockThrowable;
                }
                return tryLockResult;
            }
            if ("isHeldByCurrentThread".equals(name)) {
                return isHeldResult;
            }
            if ("unlock".equals(name)) {
                unlockCount++;
                return null;
            }
            return handleObjectMethods(proxy, name, args);
        }
    }

    /**
     * RedissonClient 的最小动态代理桩实现。
     *
     * <p>仅支持 DistributedLockTemplate 实际调用的方法：{@code getLock(String)}。
     * 其余方法抛 {@link UnsupportedOperationException}。</p>
     */
    static class StubRedissonClient implements InvocationHandler {

        private final RLock lockToReturn;
        private int getLockCount = 0;
        private String lastLockKey = null;
        private RedissonClient proxyInstance;

        static StubRedissonClient create(RLock lockToReturn) {
            StubRedissonClient handler = new StubRedissonClient(lockToReturn);
            handler.proxyInstance = (RedissonClient) Proxy.newProxyInstance(
                    RedissonClient.class.getClassLoader(),
                    new Class<?>[]{RedissonClient.class},
                    handler);
            return handler;
        }

        private StubRedissonClient(RLock lockToReturn) {
            this.lockToReturn = lockToReturn;
        }

        RedissonClient asClient() {
            return proxyInstance;
        }

        int getLockCount() {
            return getLockCount;
        }

        String lastLockKey() {
            return lastLockKey;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            String name = method.getName();
            if ("getLock".equals(name) && args != null && args.length == 1
                    && args[0] instanceof String) {
                getLockCount++;
                lastLockKey = (String) args[0];
                return lockToReturn;
            }
            // RedissonClient extends AutoCloseable
            if ("close".equals(name)) {
                return null;
            }
            return handleObjectMethods(proxy, name, args);
        }
    }

    /**
     * 处理 Object 公共方法（toString/hashCode/equals），避免被代理时抛异常。
     */
    private static Object handleObjectMethods(Object proxy, String name, Object[] args) {
        switch (name) {
            case "toString":
                return "Stub[" + proxy.getClass().getName() + "]";
            case "hashCode":
                return System.identityHashCode(proxy);
            case "equals":
                return args != null && args.length == 1 && args[0] == proxy;
            default:
                throw new UnsupportedOperationException(
                        "Stub does not support method: " + name);
        }
    }
}
