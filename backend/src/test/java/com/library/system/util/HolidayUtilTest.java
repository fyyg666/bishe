package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * HolidayUtil 单元测试
 * <p>
 * HolidayUtil 为借阅/逾期计算提供假期天数扣除，被 BorrowService 依赖，
 * 属于业务关键流程的共享工具。其 {@code countHolidayDaysBetween} 包含
 * 空值防护、区间不重叠短路、缓存加载与 sys_config 解析等分支，
 * 既有测试均以 Mock 形式跳过该工具的真实逻辑，存在覆盖缺口。
 */
@DisplayName("HolidayUtil 假期天数计算测试")
class HolidayUtilTest extends BaseTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    private HolidayUtil holidayUtil;

    @BeforeEach
    void setUp() {
        // 每个用例使用全新实例，避免缓存字段在测试间互相污染
        holidayUtil = new HolidayUtil(jdbcTemplate);
    }

    private Map<String, Object> holidayRow(String key, String start, String end) {
        Map<String, Object> row = new HashMap<>();
        row.put("config_key", key);
        row.put("config_value", start + "," + end);
        return row;
    }

    private void stubHolidays(Map<String, Object>... rows) {
        List<Map<String, Object>> list = Arrays.asList(rows);
        when(jdbcTemplate.queryForList(anyString())).thenReturn(list);
    }

    @Nested
    @DisplayName("输入防护分支")
    class InputGuard {

        @Test
        @DisplayName("start 为 null：返回 0")
        void shouldReturnZeroWhenStartNull() {
            assertEquals(0, holidayUtil.countHolidayDaysBetween(null, LocalDate.of(2026, 7, 31)));
        }

        @Test
        @DisplayName("end 为 null：返回 0")
        void shouldReturnZeroWhenEndNull() {
            assertEquals(0, holidayUtil.countHolidayDaysBetween(LocalDate.of(2026, 7, 1), null));
        }

        @Test
        @DisplayName("start 晚于 end：返回 0")
        void shouldReturnZeroWhenStartAfterEnd() {
            assertEquals(0, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 8, 1), LocalDate.of(2026, 7, 1)));
        }
    }

    @Nested
    @DisplayName("无配置/无重叠分支")
    class NoOverlap {

        @Test
        @DisplayName("sys_config 无假期配置：返回 0")
        void shouldReturnZeroWhenNoHolidaysConfigured() {
            when(jdbcTemplate.queryForList(anyString())).thenReturn(List.of());

            assertEquals(0, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31)));
        }

        @Test
        @DisplayName("假期区间在查询范围之前(不重叠)：返回 0")
        void shouldReturnZeroWhenHolidayBeforeRange() {
            stubHolidays(holidayRow("summer_2025", "2025-07-01", "2025-08-31"));

            assertEquals(0, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 10)));
        }

        @Test
        @DisplayName("假期区间在查询范围之后(不重叠)：返回 0")
        void shouldReturnZeroWhenHolidayAfterRange() {
            stubHolidays(holidayRow("winter_2026", "2026-12-01", "2027-02-28"));

            assertEquals(0, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31)));
        }
    }

    @Nested
    @DisplayName("重叠区间天数计算")
    class Overlap {

        @Test
        @DisplayName("查询区间恰好等于假期区间：返回完整假期天数")
        void shouldReturnFullPeriodWhenRangeMatches() {
            // 暑假 7.1 ~ 8.31，共 62 天(31+31)
            stubHolidays(holidayRow("summer_2026", "2026-07-01", "2026-08-31"));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 8, 31));

            assertEquals(62, days);
        }

        @Test
        @DisplayName("多个假期区间：累计各重叠区间天数")
        void shouldSumMultipleHolidays() {
            stubHolidays(
                    holidayRow("summer_2026", "2026-07-01", "2026-07-10"), // 10 天
                    holidayRow("winter_2026", "2026-12-01", "2026-12-05")   // 5 天
            );

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31));

            assertEquals(15, days);
        }
    }

    @Nested
    @DisplayName("sys_config 解析容错")
    class ConfigParsing {

        @Test
        @DisplayName("config_value 不含逗号：该条目被跳过，不影响其它配置")
        void shouldSkipMalformedConfigValue() {
            Map<String, Object> bad = new HashMap<>();
            bad.put("config_key", "holiday_bad");
            bad.put("config_value", "no-comma-here");

            when(jdbcTemplate.queryForList(anyString())).thenReturn(List.of(
                    bad,
                    holidayRow("summer_2026", "2026-07-01", "2026-07-10")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 10));

            assertEquals(10, days);
        }

        @Test
        @DisplayName("DB 加载异常时返回 0 而非抛出")
        void shouldReturnZeroWhenDbFails() {
            when(jdbcTemplate.queryForList(anyString())).thenThrow(new RuntimeException("table missing"));

            assertEquals(0, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31)));
        }
    }

    @Test
    @DisplayName("缓存生效：第二次调用不再访问数据库(缓存 TTL 内)")
    void shouldCacheHolidaysWithinTtl() {
        stubHolidays(holidayRow("summer_2026", "2026-07-01", "2026-07-10"));

        holidayUtil.countHolidayDaysBetween(LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 10));
        long second = holidayUtil.countHolidayDaysBetween(
                LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 10));

        assertEquals(10, second);
        // 仅应加载一次：第二次命中缓存
        org.mockito.Mockito.verify(jdbcTemplate, org.mockito.Mockito.times(1)).queryForList(anyString());
    }
}
