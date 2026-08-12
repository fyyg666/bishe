package com.library.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.library.system.base.BaseTest;
import com.library.system.common.Constants;
import com.library.system.entity.BorrowRecord;
import com.library.system.entity.SeatReservation;
import com.library.system.entity.StatisticsDaily;
import com.library.system.entity.User;
import com.library.system.mapper.BorrowRecordMapper;
import com.library.system.mapper.SeatReservationMapper;
import com.library.system.mapper.StatisticsDailyMapper;
import com.library.system.mapper.UserMapper;
import com.library.system.service.NotificationService;
import com.library.system.service.impl.ScheduledTaskServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("ScheduledTaskService 单元测试")
class ScheduledTaskServiceTest extends BaseTest {

    @Mock
    private BorrowRecordMapper borrowRecordMapper;

    @Mock
    private SeatReservationMapper seatReservationMapper;

    @Mock
    private UserMapper userMapper;

    @Mock
    private StatisticsDailyMapper statisticsDailyMapper;

    @Mock
    private CreditService creditService;

    @Mock
    private RedissonClient redissonClient;

    @Mock
    private RLock rLock;

    @Mock
    private NotificationService notificationService;

    @Mock
    private TransactionTemplate transactionTemplate;

    @InjectMocks
    private ScheduledTaskServiceImpl scheduledTaskService;

    @BeforeEach
    void setUp() throws Exception {
        lenient().when(redissonClient.getLock(anyString())).thenReturn(rLock);
        lenient().when(rLock.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(true);
        lenient().when(rLock.isHeldByCurrentThread()).thenReturn(true);
        lenient().doNothing().when(rLock).unlock();
        // 通用 mock：让 transactionTemplate 真正执行回调（定时任务逐条独立事务改造）
        mockTransactionTemplate(transactionTemplate);
    }

    @Nested
    @DisplayName("逾期检查定时任务")
    class CheckOverdueBooksTests {

        @Test
        @DisplayName("checkOverdueBooks - 有逾期记录应标记为OVERDUE")
        void checkOverdueBooks_withOverdueRecords_shouldMarkAsOverdue() {
            BorrowRecord overdue1 = BorrowRecord.builder()
                    .id(1L).userId(1L).bookId(1L)
                    .status(Constants.BorrowStatus.BORROWING)
                    .dueDate(LocalDateTime.now().minusDays(3))
                    .deleted(0).build();
            BorrowRecord overdue2 = BorrowRecord.builder()
                    .id(2L).userId(2L).bookId(2L)
                    .status(Constants.BorrowStatus.BORROWING)
                    .dueDate(LocalDateTime.now().minusDays(1))
                    .deleted(0).build();
            when(borrowRecordMapper.selectList(any(LambdaQueryWrapper.class)))
                    .thenReturn(List.of(overdue1, overdue2));

            scheduledTaskService.checkOverdueBooks();

            assertEquals(Constants.BorrowStatus.OVERDUE, overdue1.getStatus());
            assertEquals(Constants.BorrowStatus.OVERDUE, overdue2.getStatus());
            verify(borrowRecordMapper, times(2)).updateById(any(BorrowRecord.class));
        }

        @Test
        @DisplayName("checkOverdueBooks - 无逾期记录不执行更新")
        void checkOverdueBooks_noOverdueRecords_shouldNotUpdate() {
            when(borrowRecordMapper.selectList(any(LambdaQueryWrapper.class)))
                    .thenReturn(Collections.emptyList());

            scheduledTaskService.checkOverdueBooks();

            verify(borrowRecordMapper, never()).updateById(any());
        }

        @Test
        @DisplayName("checkOverdueBooks - 未获取到锁时不应执行")
        void checkOverdueBooks_lockNotAcquired_shouldSkip() throws Exception {
            when(rLock.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(false);

            scheduledTaskService.checkOverdueBooks();

            verify(borrowRecordMapper, never()).selectList(any());
        }

        @Test
        @DisplayName("checkOverdueBooks - 异常应被捕获不抛出")
        void checkOverdueBooks_exception_shouldBeCaught() {
            when(borrowRecordMapper.selectList(any(LambdaQueryWrapper.class)))
                    .thenThrow(new RuntimeException("DB error"));

            // 不应抛出异常
            assertDoesNotThrow(() -> scheduledTaskService.checkOverdueBooks());
        }
    }

    @Nested
    @DisplayName("预约过期检查定时任务")
    class CheckExpiredReservationsTests {

        @Test
        @DisplayName("checkExpiredReservations - 有过期预约应标记VIOLATED并扣分递增违约")
        void checkExpiredReservations_withExpired_shouldMarkViolatedAndDeductCredit() {
            SeatReservation expired = SeatReservation.builder()
                    .id(100L).userId(1L).seatId(101L)
                    .status(Constants.ReservationStatus.PENDING)
                    .deleted(0).build();

            when(seatReservationMapper.selectList(any(LambdaQueryWrapper.class)))
                    .thenReturn(List.of(expired));
            doNothing().when(creditService).deductCredit(any(), anyInt(), anyString(), anyString(), any(), anyString());
            when(userMapper.incrementViolationCount(anyLong(), anyInt(), any(LocalDateTime.class))).thenReturn(1);

            scheduledTaskService.checkExpiredReservations();

            assertEquals(Constants.ReservationStatus.VIOLATED, expired.getStatus());
            verify(creditService).deductCredit(eq(1L), eq(2), eq("NO_SHOW"), anyString(), eq(100L), eq("SEAT_RESERVATION"));
            verify(userMapper).incrementViolationCount(eq(1L), eq(Constants.SeatLimit.VIOLATION_THRESHOLD), any(LocalDateTime.class));
            verify(seatReservationMapper).updateById(any(SeatReservation.class));
        }

        @Test
        @DisplayName("checkExpiredReservations - 递增违约时传入72小时后的封禁截止时间")
        void checkExpiredReservations_violationThreshold_shouldBanUser() {
            // 阈值判定与封禁由 incrementViolationCount 的 SQL 完成，服务层负责传入 72h 后的 banUntil。
            SeatReservation expired = SeatReservation.builder()
                    .id(100L).userId(1L).seatId(101L)
                    .status(Constants.ReservationStatus.PENDING)
                    .deleted(0).build();

            when(seatReservationMapper.selectList(any(LambdaQueryWrapper.class)))
                    .thenReturn(List.of(expired));
            doNothing().when(creditService).deductCredit(any(), anyInt(), anyString(), anyString(), any(), anyString());
            when(userMapper.incrementViolationCount(anyLong(), anyInt(), any(LocalDateTime.class))).thenReturn(1);

            LocalDateTime before = LocalDateTime.now().plusHours(71);
            scheduledTaskService.checkExpiredReservations();
            LocalDateTime after = LocalDateTime.now().plusHours(73);

            verify(userMapper).incrementViolationCount(
                    eq(1L),
                    eq(Constants.SeatLimit.VIOLATION_THRESHOLD),
                    argThat(ban -> ban != null && ban.isAfter(before) && ban.isBefore(after)));
        }

        @Test
        @DisplayName("checkExpiredReservations - 扣分失败时该条回滚不标记VIOLATED，主流程不崩溃")
        void checkExpiredReservations_creditDeductionFails_shouldNotAffectMainFlow() {
            // FIXED 行为校验：扣分与状态更新在同一独立事务中，扣分失败整条回滚，
            // 预约保持 PENDING（下次定时任务重试），不写 updateById；方法不抛异常。
            SeatReservation expired = SeatReservation.builder()
                    .id(100L).userId(1L).seatId(101L)
                    .status(Constants.ReservationStatus.PENDING)
                    .deleted(0).build();

            when(seatReservationMapper.selectList(any(LambdaQueryWrapper.class)))
                    .thenReturn(List.of(expired));
            doThrow(new RuntimeException("Credit service down"))
                    .when(creditService).deductCredit(any(), anyInt(), anyString(), anyString(), any(), anyString());

            assertDoesNotThrow(() -> scheduledTaskService.checkExpiredReservations());
            // 该条事务回滚：状态保持 PENDING，未写库
            assertEquals(Constants.ReservationStatus.PENDING, expired.getStatus());
            verify(seatReservationMapper, never()).updateById(any());
        }

        @Test
        @DisplayName("checkExpiredReservations - 单条失败不影响其他预约处理（逐条独立事务）")
        void checkExpiredReservations_oneFails_shouldProcessOthers() {
            // FIXED 行为校验：原实现整批同一事务，某条扣分失败会标记整批 rollback-only 导致全部回滚。
            // 改造后逐条独立事务：第一条失败仅跳过该条，第二条仍正常处理。
            SeatReservation expired1 = SeatReservation.builder()
                    .id(100L).userId(1L).seatId(101L)
                    .status(Constants.ReservationStatus.PENDING)
                    .deleted(0).build();
            SeatReservation expired2 = SeatReservation.builder()
                    .id(200L).userId(2L).seatId(201L)
                    .status(Constants.ReservationStatus.PENDING)
                    .deleted(0).build();

            when(seatReservationMapper.selectList(any(LambdaQueryWrapper.class)))
                    .thenReturn(List.of(expired1, expired2));
            // 第一次扣分抛异常（expired1），第二次正常（expired2）
            doThrow(new RuntimeException("Credit service down"))
                    .doNothing()
                    .when(creditService).deductCredit(any(), anyInt(), anyString(), anyString(), any(), anyString());

            assertDoesNotThrow(() -> scheduledTaskService.checkExpiredReservations());

            // 第一条回滚保持 PENDING，第二条正常标记 VIOLATED
            assertEquals(Constants.ReservationStatus.PENDING, expired1.getStatus());
            assertEquals(Constants.ReservationStatus.VIOLATED, expired2.getStatus());
            verify(seatReservationMapper, times(1)).updateById(any(SeatReservation.class));
        }
    }

    @Nested
    @DisplayName("Token黑名单清理定时任务")
    class CleanTokenBlacklistTests {

        @Test
        @DisplayName("cleanTokenBlacklist - 获取锁后应正常执行")
        void cleanTokenBlacklist_lockAcquired_shouldExecute() {
            assertDoesNotThrow(() -> scheduledTaskService.cleanTokenBlacklist());
            verify(rLock).unlock();
        }

        @Test
        @DisplayName("cleanTokenBlacklist - 未获取锁则跳过")
        void cleanTokenBlacklist_lockNotAcquired_shouldSkip() throws Exception {
            when(rLock.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(false);
            when(rLock.isHeldByCurrentThread()).thenReturn(false);

            scheduledTaskService.cleanTokenBlacklist();

            verify(rLock, never()).unlock();
        }
    }

    @Nested
    @DisplayName("日统计汇总定时任务")
    class AggregateDailyStatsTests {

        @Test
        @DisplayName("aggregateDailyStats - 应正确汇总昨日数据并写入")
        void aggregateDailyStats_shouldAggregateAndInsert() {
            when(borrowRecordMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(10L, 8L, 2L);
            when(seatReservationMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(5L, 3L);
            when(userMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(4L);
            when(statisticsDailyMapper.insert(any(StatisticsDaily.class))).thenReturn(1);

            assertDoesNotThrow(() -> scheduledTaskService.aggregateDailyStats());

            verify(statisticsDailyMapper).insert(any(StatisticsDaily.class));
            verify(statisticsDailyMapper, never()).selectOne(any());
            verify(statisticsDailyMapper, never()).updateById(any());
        }

        @Test
        @DisplayName("aggregateDailyStats - 插入冲突时应更新已有记录")
        void aggregateDailyStats_whenInsertConflict_shouldUpdateExisting() {
            when(borrowRecordMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(10L, 8L, 2L);
            when(seatReservationMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(5L, 3L);
            when(userMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(4L);
            when(statisticsDailyMapper.insert(any(StatisticsDaily.class)))
                    .thenThrow(new RuntimeException("Duplicate key"));
            StatisticsDaily existing = new StatisticsDaily();
            existing.setId(1L);
            when(statisticsDailyMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(existing);

            assertDoesNotThrow(() -> scheduledTaskService.aggregateDailyStats());

            verify(statisticsDailyMapper).updateById(any(StatisticsDaily.class));
        }

        @Test
        @DisplayName("aggregateDailyStats - 插入冲突但查不到旧记录时应跳过更新")
        void aggregateDailyStats_whenInsertConflict_noExisting_shouldSkipUpdate() {
            when(borrowRecordMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(10L, 8L, 2L);
            when(seatReservationMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(5L, 3L);
            when(userMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(4L);
            when(statisticsDailyMapper.insert(any(StatisticsDaily.class)))
                    .thenThrow(new RuntimeException("Duplicate key"));
            when(statisticsDailyMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(null);

            assertDoesNotThrow(() -> scheduledTaskService.aggregateDailyStats());

            verify(statisticsDailyMapper, never()).updateById(any());
        }
    }
}
