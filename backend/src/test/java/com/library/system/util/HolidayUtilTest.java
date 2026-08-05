package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * HolidayUtil 单元测试
 *
 * 覆盖风险点：
 * - countHolidayDaysBetween 被 BorrowService/CompensationService 用于计算寒暑假天数
 * - 此前无任何测试覆盖 null/逆序/无假期/部分重叠等边界
 * - 部分重叠场景存在实际缺陷（见 partialOverlap 测试的注释）
 */
@DisplayName("HolidayUtil 寒暑假日期计算测试")
class HolidayUtilTest extends BaseTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    @InjectMocks
    private HolidayUtil holidayUtil;

    private List<Map<String, Object>> mockHolidayRows;

    @BeforeEach
    void setUp() {
        mockHolidayRows = new ArrayList<>();
    }

    /** 构造一行假期配置 */
    private void addHolidayRow(String key, String startDate, String endDate) {
        Map<String, Object> row = new HashMap<>();
        row.put("config_key", key);
        row.put("config_value", startDate + "," + endDate);
        mockHolidayRows.add(row);
    }

    // ========================================================================
    // 边界条件
    // ========================================================================
    @Nested
    @DisplayName("边界条件处理")
    class BoundaryTests {

        @Test
        @DisplayName("start 为 null 应返回 0")
        void nullStart_returns0() {
            assertEquals(0, holidayUtil.countHolidayDaysBetween(null, LocalDate.of(2024, 1, 31)));
        }

        @Test
        @DisplayName("end 为 null 应返回 0")
        void nullEnd_returns0() {
            assertEquals(0, holidayUtil.countHolidayDaysBetween(LocalDate.of(2024, 1, 1), null));
        }

        @Test
        @DisplayName("start 晚于 end 应返回 0")
        void startAfterEnd_returns0() {
            assertEquals(0, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2024, 1, 31), LocalDate.of(2024, 1, 1)));
        }

        @Test
        @DisplayName("start 等于 end（单日区间）应正常执行不报错")
        void startEqualsEnd_executesWithoutError() {
            when(jdbcTemplate.queryForList(anyString())).thenReturn(mockHolidayRows);
            assertDoesNotThrow(() ->
                    holidayUtil.countHolidayDaysBetween(
                            LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 1)));
        }
    }

    // ========================================================================
    // 假期加载与计算
    // ========================================================================
    @Nested
    @DisplayName("假期加载与天数计算")
    class HolidayCalculationTests {

        @Test
        @DisplayName("无假期配置时应返回 0")
        void noHolidays_returns0() {
            when(jdbcTemplate.queryForList(anyString())).thenReturn(Collections.emptyList());
            long result = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 31));
            assertEquals(0, result);
        }

        @Test
        @DisplayName("假期完全落在查询区间内：应返回假期天数")
        void holidayFullyWithin_returnsHolidayDays() {
            // 假期：01-10 ~ 01-15 = 6天
            addHolidayRow("winter", "2024-01-10", "2024-01-15");
            when(jdbcTemplate.queryForList(anyString())).thenReturn(mockHolidayRows);

            // 查询：01-01 ~ 01-31（假期完全在内）
            long result = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 31));
            assertEquals(6, result, "假期完全在查询区间内时应返回6天");
        }

        @Test
        @DisplayName("假期完全在查询区间外：应返回 0")
        void holidayFullyOutside_returns0() {
            // 假期：02-01 ~ 02-28
            addHolidayRow("winter", "2024-02-01", "2024-02-28");
            when(jdbcTemplate.queryForList(anyString())).thenReturn(mockHolidayRows);

            // 查询：01-01 ~ 01-31（假期完全在外）
            long result = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 31));
            assertEquals(0, result, "假期完全在查询区间外应返回0");
        }

        @Test
        @DisplayName("假期结束日等于查询开始日：应有重叠（含等号边界）")
        void holidayEndsOnQueryStart_includedByBoundaryCheck() {
            // 假期：01-01 ~ 01-10
            addHolidayRow("winter", "2024-01-01", "2024-01-10");
            when(jdbcTemplate.queryForList(anyString())).thenReturn(mockHolidayRows);

            // 查询：01-10 ~ 01-20
            // period.end(01-10).isBefore(start(01-10)) → false（equal 不算 before）
            // period.start(01-01).isAfter(end(01-20)) → false
            // → 不跳过，会被计入
            long result = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2024, 1, 10), LocalDate.of(2024, 1, 20));
            assertTrue(result > 0, "假期结束日等于查询开始日时，边界检查应认为有重叠");
        }

        @Test
        @DisplayName("多个假期：应累加所有重叠假期的天数")
        void multipleHolidays_summed() {
            // 假期1：01-10 ~ 01-15 = 6天（完全在查询区间内）
            addHolidayRow("winter", "2024-01-10", "2024-01-15");
            // 假期2：02-01 ~ 02-05 = 5天（完全在查询区间内）
            addHolidayRow("spring", "2024-02-01", "2024-02-05");
            when(jdbcTemplate.queryForList(anyString())).thenReturn(mockHolidayRows);

            // 查询：01-01 ~ 02-28
            long result = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2024, 1, 1), LocalDate.of(2024, 2, 28));
            assertEquals(11, result, "两个假期共 6+5=11 天");
        }
    }

    // ========================================================================
    // 部分重叠 — 缺陷文档（与 DefectExposureTest 风格一致）
    // ========================================================================
    @Nested
    @DisplayName("部分重叠场景 — 缺陷文档")
    class PartialOverlapDefectTests {

        @Test
        @DisplayName("【缺陷确认】假期部分重叠时返回完整假期天数而非重叠天数")
        void partialOverlap_returnsFullHolidayDays_notOverlap() {
            // 假期：01-01 ~ 01-31 = 31天
            addHolidayRow("winter", "2024-01-01", "2024-01-31");
            when(jdbcTemplate.queryForList(anyString())).thenReturn(mockHolidayRows);

            // 查询：01-10 ~ 01-15 = 6天（假期部分重叠）
            // 正确行为：应返回重叠天数 6
            // 实际行为：返回完整假期天数 31
            //
            // 根因：HolidayUtil.countHolidayDaysBetween 第43行
            //   LocalRange overlap = new LocalRange(period.start, period.end);
            // 使用了假期的 start/end，而非与查询区间 [start, end] 的交集
            //   （正确写法应为 max(period.start, start), min(period.end, end)）
            long result = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2024, 1, 10), LocalDate.of(2024, 1, 15));

            log.error("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
            log.error("【缺陷确认】部分重叠时返回 {} 天，预期应为 6 天", result);
            log.error("  源文件: HolidayUtil.java 第43行");
            log.error("  问题: overlap 使用 period.start/period.end 而非与查询区间的交集");
            log.error("  建议: overlap = new LocalRange(" +
                    "period.start.isBefore(start) ? start : period.start, " +
                    "period.end.isAfter(end) ? end : period.end)");
            log.error("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");

            // 当前行为：返回 31（完整假期天数），锁定当前行为以便修复时检测
            assertEquals(31, result,
                    "当前存在缺陷：部分重叠返回完整假期天数。修复后此断言应改为 6");
        }
    }

    // ========================================================================
    // 异常处理
    // ========================================================================
    @Nested
    @DisplayName("数据库异常处理")
    class ExceptionHandlingTests {

        @Test
        @DisplayName("数据库查询异常时应返回 0（不抛异常）")
        void dbQueryException_returns0() {
            when(jdbcTemplate.queryForList(anyString()))
                    .thenThrow(new RuntimeException("DB connection failed"));

            long result = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 31));
            assertEquals(0, result, "数据库异常时应降级返回 0");
        }

        @Test
        @DisplayName("配置值不含逗号时应跳过该行不报错")
        void configValueWithoutComma_skipped() {
            Map<String, Object> badRow = new HashMap<>();
            badRow.put("config_key", "bad_config");
            badRow.put("config_value", "no-comma-here");
            mockHolidayRows.add(badRow);
            when(jdbcTemplate.queryForList(anyString())).thenReturn(mockHolidayRows);

            long result = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 31));
            assertEquals(0, result, "不含逗号的配置值应被跳过");
        }
    }
}
