package com.library.system.base;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.function.Consumer;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * 测试基类 - 提供通用日志和初始化能力
 * 所有单元测试应继承此类
 */
@ExtendWith(MockitoExtension.class)
public abstract class BaseTest {

    protected final Logger log = LoggerFactory.getLogger(getClass());

    @BeforeAll
    static void globalInit() {
        // 全局测试初始化（如有需要）
    }

    @BeforeEach
    void setUpBase() {
        // 每个测试方法执行前的通用初始化
    }

    /**
     * 生成唯一的测试标识符，避免测试数据冲突
     */
    protected String uniqueId() {
        return "test-" + System.currentTimeMillis() + "-" + (int)(Math.random() * 10000);
    }

    /**
     * 生成唯一的测试用户名
     */
    protected String uniqueUsername() {
        return "user_" + System.nanoTime();
    }

    /**
     * 配置 TransactionTemplate mock：让 execute / executeWithoutResult 真正执行回调，
     * 模拟“事务内执行”以便单测能验证回调中的 mapper 调用与异常传播。
     * <p>
     * 用于服务层“锁内显式提交事务”改造后的单测：被测代码通过 transactionTemplate.execute(...)
     * 包裹写库逻辑，单测需要回调真实执行才能验证行为。
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    protected void mockTransactionTemplate(TransactionTemplate transactionTemplate) {
        lenient().when(transactionTemplate.execute(any())).thenAnswer(invocation -> {
            TransactionCallback<?> callback = invocation.getArgument(0);
            return callback.doInTransaction(null);
        });
        lenient().doAnswer(invocation -> {
            Consumer<TransactionStatus> action = invocation.getArgument(0);
            action.accept(null);
            return null;
        }).when(transactionTemplate).executeWithoutResult(any());
    }
}
