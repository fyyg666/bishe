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
 * BorrowEventListener 为 15b761a 新增的事件驱动逻辑：根据事件类型路由到借阅/归还/续借处理，
 * 涉及积分变动与通知内容拼接（含逾期分支）。此前无任何测试覆盖，本类固化其关键行为。
 */
@DisplayName("BorrowEventListener 单元测试")
class BorrowEventListenerTest extends BaseTest {

    @Mock
    private NotificationService notificationService;

    @Mock
    private CreditService creditService;

    @InjectMocks
    private BorrowEventListener listener;

    private BorrowEvent borrowEvent(String bookTitle, LocalDateTime dueDate) {
        return BorrowEvent.builder()
                .type("BORROW")
                .userId(1L)
                .borrowId(100L)
                .bookTitle(bookTitle)
                .dueDate(dueDate)
                .build();
    }

    @Nested
    @DisplayName("事件路由与副作用")
    class RoutingTests {

        @Test
        @DisplayName("BORROW 事件：触发借阅积分奖励并下发借阅成功通知")
        void handleBorrowEvent_borrow_triggersCreditAndNotification() {
            LocalDateTime due = LocalDateTime.of(2026, 7, 10, 23, 59);
            BorrowEvent event = borrowEvent("Java入门", due);

            listener.handleBorrowEvent(event);

            verify(creditService).processBorrowCredit(1L, 100L);
            ArgumentCaptor<String> content = ArgumentCaptor.forClass(String.class);
            verify(notificationService).createNotification(eq(1L), eq("借阅成功"),
                    content.capture(), eq("BORROW"), eq(100L));
            assertTrue(content.getValue().contains("Java入门"), "通知应包含书名");
            assertTrue(content.getValue().contains("2026-07-10"), "通知应包含到期日");
        }

        @Test
        @DisplayName("RETURN 逾期：通知内容包含逾期天数与罚款金额")
        void handleBorrowEvent_returnOverdue_notifiesOverdueAndFine() {
            LocalDateTime due = LocalDateTime.of(2026, 7, 1, 23, 59);
            LocalDateTime returned = LocalDateTime.of(2026, 7, 4, 10, 0);
            BorrowEvent event = BorrowEvent.builder()
                    .type("RETURN").userId(1L).borrowId(100L).bookTitle("算法导论")
                    .dueDate(due).returnDate(returned).overdueDays(3)
                    .fineAmount(new BigDecimal("9.50"))
                    .build();

            listener.handleBorrowEvent(event);

            verify(creditService).processReturnCredit(1L, 100L, 3, due, returned);
            ArgumentCaptor<String> content = ArgumentCaptor.forClass(String.class);
            verify(notificationService).createNotification(eq(1L), eq("归还成功"),
                    content.capture(), eq("RETURN"), eq(100L));
            String msg = content.getValue();
            assertTrue(msg.contains("逾期3天"), "逾期通知应包含逾期天数");
            assertTrue(msg.contains("9.50"), "逾期通知应包含罚款金额");
            assertFalse(msg.contains("感谢按时归还"), "逾期不应出现按时归还文案");
        }

        @Test
        @DisplayName("RETURN 按时：通知内容为感谢按时归还")
        void handleBorrowEvent_returnOnTime_notifiesThanks() {
            LocalDateTime due = LocalDateTime.of(2026, 7, 10, 23, 59);
            BorrowEvent event = BorrowEvent.builder()
                    .type("RETURN").userId(1L).borrowId(100L).bookTitle("重构")
                    .dueDate(due).returnDate(due).overdueDays(0)
                    .fineAmount(BigDecimal.ZERO)
                    .build();

            listener.handleBorrowEvent(event);

            verify(creditService).processReturnCredit(1L, 100L, 0, due, due);
            ArgumentCaptor<String> content = ArgumentCaptor.forClass(String.class);
            verify(notificationService).createNotification(eq(1L), eq("归还成功"),
                    content.capture(), eq("RETURN"), eq(100L));
            assertTrue(content.getValue().contains("感谢按时归还"), "按时归还应出现感谢文案");
            assertFalse(content.getValue().contains("逾期"), "按时归还不应出现逾期文案");
        }

        @Test
        @DisplayName("RENEW 事件：仅下发续借通知，不触发积分变动")
        void handleBorrowEvent_renew_onlyNotifies() {
            LocalDateTime due = LocalDateTime.of(2026, 8, 10, 23, 59);
            BorrowEvent event = BorrowEvent.builder()
                    .type("RENEW").userId(1L).borrowId(100L).bookTitle("Clean Code")
                    .dueDate(due)
                    .build();

            listener.handleBorrowEvent(event);

            verify(creditService, never()).processBorrowCredit(anyLong(), anyLong());
            verify(creditService, never()).processReturnCredit(anyLong(), anyLong(),
                    anyInt(), any(), any());
            ArgumentCaptor<String> content = ArgumentCaptor.forClass(String.class);
            verify(notificationService).createNotification(eq(1L), eq("续借成功"),
                    content.capture(), eq("RENEW"), eq(100L));
            assertTrue(content.getValue().contains("2026-08-10"), "续借通知应包含新到期日");
        }

        @Test
        @DisplayName("未知事件类型：不产生任何副作用")
        void handleBorrowEvent_unknownType_doesNothing() {
            BorrowEvent event = BorrowEvent.builder()
                    .type("DELETE").userId(1L).borrowId(100L).build();

            assertDoesNotThrow(() -> listener.handleBorrowEvent(event));

            verifyNoInteractions(notificationService);
            verifyNoInteractions(creditService);
        }
    }

    @Nested
    @DisplayName("异常容错")
    class RobustnessTests {

        @Test
        @DisplayName("处理过程中抛出的异常被吞没，不向外传播（避免影响事务提交后的其他监听器）")
        void handleBorrowEvent_handlerThrows_isSwallowed() {
            BorrowEvent event = borrowEvent("Java入门", LocalDateTime.of(2026, 7, 10, 23, 59));
            doThrow(new RuntimeException("积分服务不可用"))
                    .when(creditService).processBorrowCredit(1L, 100L);

            assertDoesNotThrow(() -> listener.handleBorrowEvent(event));

            // 积分服务抛异常后，通知不应继续下发
            verify(notificationService, never()).createNotification(anyLong(), anyString(),
                    anyString(), anyString(), anyLong());
        }
    }
}
