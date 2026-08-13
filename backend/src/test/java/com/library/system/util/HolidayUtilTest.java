package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * {@link HolidayUtil} 单元测试。
 * <p>
 * 该工具从 {@code sys_config} 动态加载寒暑假区间，计算查询区间落在假期内的天数，
 * 其结果被 {@code BorrowServiceImpl#calculateOverdueDays} 直接用于逾期天数与罚款计算
 * （见 BorrowServiceImpl）。此前所有涉及 HolidayUtil 的测试均将其作为 {@code @Mock} 协作方，
 * 其自身的「配置解析 + 区间判定 + 缓存」逻辑无任何直接覆盖，属下游使用广泛且涉及金额计算的核心工具。
 * </p>
 * <p>
 * <b>已知缺陷（未在此处断言，见文末说明）</b>：{@code countHolidayDaysBetween} 在查询区间与假期区间
 * 「部分重叠」时，计入的是整个假期的天数而非重叠天数，会导致逾期天数被低估、罚款少收。
 * 本测试仅覆盖行为正确的路径（空值守卫、区间倒置、完全不相交跳过、查询区间完全包含假期、
 * 配置解析与 trim、缓存复用、非法配置跳过），部分重叠场景作为缺陷在总结中单独标记。
 * </p>
 */
@DisplayName("HolidayUtil 假期天数计算测试")
class HolidayUtilTest extends BaseTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    @InjectMocks
    private HolidayUtil holidayUtil;

    /** 构造一行 sys_config 记录。 */
    private static Map<String, Object> row(String key, String value) {
        return Map.of("config_key", key, "config_value", value);
    }

    private void stubHolidays(List<Map<String, Object>> rows) {
        when(jdbcTemplate.queryForList(anyString())).thenReturn(rows);
    }

    // ==================== 空值与区间校验守卫 ====================

    @Nested
    @DisplayName("空值与区间校验守卫")
    class GuardTests {

        @Test
        @DisplayName("start 为 null - 直接返回 0，不查询数据库")
        void nullStart_returnsZeroWithoutDb() {
            assertEquals(0L, holidayUtil.countHolidayDaysBetween(null, LocalDate.of(2026, 1, 31)));
            verifyNoInteractions(jdbcTemplate);
        }

        @Test
        @DisplayName("end 为 null - 直接返回 0，不查询数据库")
        void nullEnd_returnsZeroWithoutDb() {
            assertEquals(0L, holidayUtil.countHolidayDaysBetween(LocalDate.of(2026, 1, 1), null));
            verifyNoInteractions(jdbcTemplate);
        }

        @Test
        @DisplayName("start 晚于 end - 直接返回 0，不查询数据库")
        void invertedRange_returnsZeroWithoutDb() {
            assertEquals(0L, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 2, 1), LocalDate.of(2026, 1, 1)));
            verifyNoInteractions(jdbcTemplate);
        }
    }

    // ==================== 区间判定（完全不相交跳过） ====================

    @Nested
    @DisplayName("区间判定：完全不相交的假期不计入")
    class DisjointPeriodTests {

        @Test
        @DisplayName("假期完全在查询区间之前 - 不计入")
        void periodBeforeRange_notCounted() {
            stubHolidays(List.of(row("winter", "2025-12-20,2025-12-31")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

            assertEquals(0L, days);
        }

        @Test
        @DisplayName("假期完全在查询区间之后 - 不计入")
        void periodAfterRange_notCounted() {
            stubHolidays(List.of(row("summer", "2026-07-01,2026-08-31")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 6, 30));

            assertEquals(0L, days);
        }
    }

    // ==================== 正确路径：查询区间完全包含假期 ====================

    @Nested
    @DisplayName("查询区间完全包含假期时正确计入假期天数")
    class FullyContainedTests {

        @Test
        @DisplayName("单个假期被完全包含 - 计入完整假期天数")
        void singleHolidayFullyContained_countedFully() {
            // 假期 2026-01-01 ~ 2026-01-31，查询 2026-01-01 ~ 2026-01-31（完全包含）
            stubHolidays(List.of(row("winter", "2026-01-01,2026-01-31")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

            assertEquals(31L, days);
        }

        @Test
        @DisplayName("查询区间宽于假期 - 仍只计入假期天数")
        void rangeWiderThanHoliday_countedFully() {
            // 假期 2026-01-10 ~ 2026-01-20（11 天），查询 2026-01-01 ~ 2026-02-28
            stubHolidays(List.of(row("winter", "2026-01-10,2026-01-20")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 2, 28));

            assertEquals(11L, days);
        }

        @Test
        @DisplayName("多个不相交假期均被包含 - 分别计入并求和")
        void multipleHolidays_summed() {
            // 两个假期：1月 10 天 + 2月 10 天 = 20 天
            stubHolidays(List.of(
                    row("winter", "2026-01-01,2026-01-10"),
                    row("spring", "2026-02-01,2026-02-10")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 2, 28));

            assertEquals(20L, days);
        }
    }

    // ==================== 配置解析 ====================

    @Nested
    @DisplayName("sys_config 假期配置解析")
    class ConfigParsingTests {

        @Test
        @DisplayName("配置值含前后空白 - 经 trim 后正确解析日期")
        void configValueWithWhitespace_trimmedAndParsed() {
            stubHolidays(List.of(row("winter", "  2026-01-01 , 2026-01-10  ")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 10));

            assertEquals(10L, days);
        }

        @Test
        @DisplayName("配置值不含逗号 - 视为非法配置跳过，不影响结果")
        void malformedConfigWithoutComma_skipped() {
            stubHolidays(List.of(row("winter", "not-a-range")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

            assertEquals(0L, days);
        }

        @Test
        @DisplayName("无任何假期配置 - 返回 0")
        void emptyConfig_returnsZero() {
            stubHolidays(List.of());

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

            assertEquals(0L, days);
        }
    }

    // ==================== 缓存复用 ====================

    @Nested
    @DisplayName("假期配置缓存复用")
    class CacheTests {

        @Test
        @DisplayName("TTL 内连续两次调用 - 仅查询数据库一次")
        void withinTtl_queriesDbOnceAcrossCalls() {
            stubHolidays(List.of(row("winter", "2026-01-01,2026-01-31")));

            LocalDate start = LocalDate.of(2026, 1, 1);
            LocalDate end = LocalDate.of(2026, 1, 31);

            long first = holidayUtil.countHolidayDaysBetween(start, end);
            long second = holidayUtil.countHolidayDaysBetween(start, end);

            assertEquals(31L, first);
            assertEquals(31L, second);
            verify(jdbcTemplate, times(1)).queryForList(anyString());
        }
    }
}
