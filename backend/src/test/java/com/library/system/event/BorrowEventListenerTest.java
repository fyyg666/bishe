package com.library.system.event;

import com.library.system.base.BaseTest;
import com.library.system.service.CreditService;
import com.library.system.service.NotificationService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 借阅事件监听器测试
 * <p>
 * 该监听器在事务提交后异步处理借/还/续借事件，触发积分变更与用户通知。
 * 分支判定（逾期 vs 按时）与异常吞咽行为直接影响信用积分准确性与用户体验。
 * 本测试覆盖三类事件分发、逾期/按时通知文案与异常隔离。
 */
@DisplayName("BorrowEventListener 借阅事件处理测试")
class BorrowEventListenerTest extends BaseTest {

    @Mock
    private NotificationService notificationService;

    @Mock
    private CreditService creditService;

    @InjectMocks
    private BorrowEventListener listener;

    private BorrowEvent.BorrowEventBuilder baseEvent() {
        return BorrowEvent.builder()
                .userId(10L)
                .borrowId(100L)
                .bookTitle("Java并发实战");
    }

    @Nested
    @DisplayName("BORROW 事件")
    class BorrowEventTests {

        @Test
        @DisplayName("应触发借阅积分并下发借阅成功通知(含书名与到期日)")
        void handleBorrow_shouldProcessCreditAndNotify() {
            LocalDateTime due = LocalDateTime.of(2026, 2, 1, 12, 0);
            BorrowEvent event = baseEvent().type("BORROW").dueDate(due).build();

            listener.handleBorrowEvent(event);

            verify(creditService).processBorrowCredit(10L, 100L);
            ArgumentCaptor<String> content = ArgumentCaptor.forClass(String.class);
            verify(notificationService).createNotification(eq(10L), eq("借阅成功"), content.capture(), eq("BORROW"), eq(100L));
            assertTrue(content.getValue().contains("Java并发实战"));
            assertTrue(content.getValue().contains("2026-02-01"));
        }
    }

    @Nested
    @DisplayName("RETURN 事件")
    class ReturnEventTests {

        @Test
        @DisplayName("按时归还应下发感谢按时归还通知")
        void handleReturn_onTime_shouldNotifyThanks() {
            LocalDateTime due = LocalDateTime.of(2026, 2, 1, 12, 0);
            BorrowEvent event = baseEvent().type("RETURN")
                    .dueDate(due)
                    .returnDate(due)
                    .overdueDays(0)
                    .fineAmount(BigDecimal.ZERO)
                    .build();

            listener.handleBorrowEvent(event);

            verify(creditService).processReturnCredit(eq(10L), eq(100L), eq(0), eq(due), eq(due));
            ArgumentCaptor<String> content = ArgumentCaptor.forClass(String.class);
            verify(notificationService).createNotification(eq(10L), eq("归还成功"), content.capture(), eq("RETURN"), eq(100L));
            assertTrue(content.getValue().contains("感谢按时归还"));
            assertFalse(content.getValue().contains("逾期"));
        }

        @Test
        @DisplayName("逾期归还应下发含逾期天数与罚款金额的通知")
        void handleReturn_overdue_shouldNotifyWithFine() {
            LocalDateTime due = LocalDateTime.of(2026, 2, 1, 12, 0);
            LocalDateTime ret = LocalDateTime.of(2026, 2, 4, 12, 0);
            BorrowEvent event = baseEvent().type("RETURN")
                    .dueDate(due)
                    .returnDate(ret)
                    .overdueDays(3)
                    .fineAmount(new BigDecimal("5"))
                    .build();

            listener.handleBorrowEvent(event);

            ArgumentCaptor<String> content = ArgumentCaptor.forClass(String.class);
            verify(notificationService).createNotification(eq(10L), eq("归还成功"), content.capture(), eq("RETURN"), eq(100L));
            assertTrue(content.getValue().contains("逾期3天"));
            assertTrue(content.getValue().contains("5"));
        }
    }

    @Nested
    @DisplayName("RENEW 事件与异常隔离")
    class RenewAndErrorTests {

        @Test
        @DisplayName("续借应下发续借成功通知(含新到期日)且不变更积分")
        void handleRenew_shouldNotifyWithoutCredit() {
            LocalDateTime due = LocalDateTime.of(2026, 2, 16, 12, 0);
            BorrowEvent event = baseEvent().type("RENEW").dueDate(due).build();

            listener.handleBorrowEvent(event);

            verifyNoInteractions(creditService);
            ArgumentCaptor<String> content = ArgumentCaptor.forClass(String.class);
            verify(notificationService).createNotification(eq(10L), eq("续借成功"), content.capture(), eq("RENEW"), eq(100L));
            assertTrue(content.getValue().contains("2026-02-16"));
        }

        @Test
        @DisplayName("下游服务抛异常时不应向外传播(避免事务后事件处理中断)")
        void handleBorrowEvent_downstreamThrows_shouldNotPropagate() {
            LocalDateTime due = LocalDateTime.of(2026, 2, 1, 12, 0);
            BorrowEvent event = baseEvent().type("BORROW").dueDate(due).build();
            doThrow(new RuntimeException("积分服务不可用"))
                    .when(creditService).processBorrowCredit(anyLong(), anyLong());

            assertDoesNotThrow(() -> listener.handleBorrowEvent(event));
        }

        @Test
        @DisplayName("未知事件类型应被忽略，不触发任何下游调用")
        void handleBorrowEvent_unknownType_shouldBeNoop() {
            BorrowEvent event = baseEvent().type("UNKNOWN").build();

            listener.handleBorrowEvent(event);

            verifyNoInteractions(creditService, notificationService);
        }
    }
}
