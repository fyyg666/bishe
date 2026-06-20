package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 假期工具类测试
 * <p>
 * HolidayUtil 从 sys_config 解析假期配置（"startDate,endDate" 格式），用于借阅到期日
 * 计算时扣除寒暑假天数。解析与日期重叠判定回归将导致到期日计算偏差，影响逾期判定与
 * 信用扣分。此前无任何测试覆盖。
 * </p>
 */
@DisplayName("HolidayUtil 假期计算测试")
class HolidayUtilTest extends BaseTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    private HolidayUtil holidayUtil;

    @BeforeEach
    void setUp() {
        holidayUtil = new HolidayUtil(jdbcTemplate);
    }

    @Nested
    @DisplayName("countHolidayDaysBetween 边界与空值")
    class BoundaryTest {
        @Test
        void shouldReturnZeroWhenStartNull() {
            assertEquals(0, holidayUtil.countHolidayDaysBetween(null, LocalDate.of(2026, 7, 15)));
        }

        @Test
        void shouldReturnZeroWhenEndNull() {
            assertEquals(0, holidayUtil.countHolidayDaysBetween(LocalDate.of(2026, 7, 1), null));
        }

        @Test
        void shouldReturnZeroWhenStartAfterEnd() {
            assertEquals(0, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 20), LocalDate.of(2026, 7, 1)));
        }

        @Test
        void shouldReturnZeroWhenNoHolidaysConfigured() {
            when(jdbcTemplate.queryForList(anyString())).thenReturn(new ArrayList<>());
            assertEquals(0, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31)));
        }
    }

    @Nested
    @DisplayName("假期解析与计数")
    class ParsingAndCountingTest {
        @Test
        void shouldParseAndCountSingleHoliday() {
            // 假期 2026-07-01 ~ 2026-07-31（31 天）
            List<Map<String, Object>> rows = new ArrayList<>();
            rows.add(row("summer_holiday", "2026-07-01,2026-07-31"));
            when(jdbcTemplate.queryForList(anyString())).thenReturn(rows);

            // 请求范围完全落在假期内
            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 10), LocalDate.of(2026, 7, 20));
            assertEquals(31, days, "应返回完整假期天数（当前实现按完整假期周期计数）");
        }

        @Test
        void shouldSkipHolidayEntirelyBeforeRange() {
            List<Map<String, Object>> rows = new ArrayList<>();
            rows.add(row("winter_holiday", "2026-01-01,2026-02-28"));
            when(jdbcTemplate.queryForList(anyString())).thenReturn(rows);

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31));
            assertEquals(0, days, "假期完全在请求范围之前应跳过");
        }

        @Test
        void shouldSkipHolidayEntirelyAfterRange() {
            List<Map<String, Object>> rows = new ArrayList<>();
            rows.add(row("winter_holiday", "2026-12-01,2026-12-31"));
            when(jdbcTemplate.queryForList(anyString())).thenReturn(rows);

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31));
            assertEquals(0, days, "假期完全在请求范围之后应跳过");
        }

        @Test
        void shouldSumMultipleHolidays() {
            List<Map<String, Object>> rows = new ArrayList<>();
            rows.add(row("summer", "2026-07-01,2026-07-10"));
            rows.add(row("winter", "2026-08-01,2026-08-05"));
            when(jdbcTemplate.queryForList(anyString())).thenReturn(rows);

            // 范围覆盖两个假期
            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 8, 31));
            assertEquals(10 + 5, days, "两个假期天数应累加");
        }

        @Test
        void shouldIgnoreRowsWithoutComma() {
            // 无逗号的配置行应被忽略，不解析为假期
            List<Map<String, Object>> rows = new ArrayList<>();
            rows.add(row("holiday_enabled", "true"));
            rows.add(row("summer", "2026-07-01,2026-07-10"));
            when(jdbcTemplate.queryForList(anyString())).thenReturn(rows);

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 10));
            assertEquals(10, days);
        }

        @Test
        void shouldHandleWhitespaceAroundDates() {
            List<Map<String, Object>> rows = new ArrayList<>();
            rows.add(row("summer", "  2026-07-01 , 2026-07-05  "));
            when(jdbcTemplate.queryForList(anyString())).thenReturn(rows);

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 5));
            assertEquals(5, days, "日期前后空白应被 trim 处理");
        }
    }

    @Nested
    @DisplayName("缓存与异常降级")
    class CacheAndFallbackTest {
        @Test
        void shouldCacheHolidaysAndAvoidRepeatedDbQueries() {
            List<Map<String, Object>> rows = new ArrayList<>();
            rows.add(row("summer", "2026-07-01,2026-07-10"));
            when(jdbcTemplate.queryForList(anyString())).thenReturn(rows);

            holidayUtil.countHolidayDaysBetween(LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 5));
            holidayUtil.countHolidayDaysBetween(LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 5));

            // 缓存 TTL 内应只查询一次数据库
            verify(jdbcTemplate, times(1)).queryForList(anyString());
        }

        @Test
        void shouldReturnZeroWhenDbQueryFails() {
            // 数据库异常时不应抛出，应降级返回 0（无假期）
            when(jdbcTemplate.queryForList(anyString())).thenThrow(new RuntimeException("DB down"));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31));
            assertEquals(0, days, "数据库异常时应降级为 0 而非抛出");
        }

        @Test
        void shouldHandleNullConfigValue() {
            List<Map<String, Object>> rows = new ArrayList<>();
            rows.add(row("summer", null));
            when(jdbcTemplate.queryForList(anyString())).thenReturn(rows);

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31));
            assertEquals(0, days, "null 配置值应被安全跳过");
        }
    }

    /** 构造 sys_config 行 */
    private Map<String, Object> row(String key, String value) {
        Map<String, Object> m = new HashMap<>();
        m.put("config_key", key);
        m.put("config_value", value);
        return m;
    }
}
