package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * {@link HolidayUtil} 单元测试。
 *
 * <p>该工具从 {@code sys_config} 动态解析寒暑假区间，供借阅/座位等业务计算
 * "落在假期内的天数"。其逻辑涉及日期区间相交判定与配置字符串解析，且带有
 * 本地缓存，是业务关键流程的共享依赖。</p>
 *
 * <p>注意：当前实现使用假期区间的<strong>完整长度</strong>进行计数，而非与查询区间的
 * 真正交集（partial overlap 时返回整个假期天数）。下面的特征化测试显式记录了该行为，
 * 任何对该语义的修改都会被立即捕获。</p>
 */
@DisplayName("HolidayUtil 假期计算测试")
class HolidayUtilTest extends BaseTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    @InjectMocks
    private HolidayUtil holidayUtil;

    /** 构造一行假期配置。 */
    private Map<String, Object> holidayRow(String key, String value) {
        Map<String, Object> row = new HashMap<>();
        row.put("config_key", key);
        row.put("config_value", value);
        return row;
    }

    private void givenHolidayRows(List<Map<String, Object>> rows) {
        when(jdbcTemplate.queryForList(anyString())).thenReturn(rows);
    }

    // ========================================================================
    // 1. 入参校验（不应触发数据库查询）
    // ========================================================================
    @Nested
    @DisplayName("countHolidayDaysBetween: 入参校验")
    class InputValidationTests {

        @Test
        @DisplayName("start 为 null -> 返回 0，不查库")
        void nullStartReturnsZero() {
            assertEquals(0L, holidayUtil.countHolidayDaysBetween(null, LocalDate.of(2026, 7, 15)));
            verifyNoInteractions(jdbcTemplate);
        }

        @Test
        @DisplayName("end 为 null -> 返回 0，不查库")
        void nullEndReturnsZero() {
            assertEquals(0L, holidayUtil.countHolidayDaysBetween(LocalDate.of(2026, 7, 1), null));
            verifyNoInteractions(jdbcTemplate);
        }

        @Test
        @DisplayName("start 晚于 end -> 返回 0，不查库")
        void startAfterEndReturnsZero() {
            assertEquals(0L, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 20), LocalDate.of(2026, 7, 10)));
            verifyNoInteractions(jdbcTemplate);
        }
    }

    // ========================================================================
    // 2. 区间计数语义
    // ========================================================================
    @Nested
    @DisplayName("countHolidayDaysBetween: 区间相交与计数")
    class OverlapCalculationTests {

        @Test
        @DisplayName("假期完全落在查询区间内 -> 计入完整假期天数")
        void holidayFullyContained() {
            givenHolidayRows(List.of(
                    holidayRow("summer", "2026-07-10,2026-07-12")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31));

            assertEquals(3L, days); // 07-10 ~ 07-12 共 3 天
        }

        @Test
        @DisplayName("假期与查询区间无交集 -> 不计入")
        void holidayNoOverlap() {
            givenHolidayRows(List.of(
                    holidayRow("summer", "2026-06-01,2026-06-05")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31));

            assertEquals(0L, days);
        }

        @Test
        @DisplayName("特征化: 假期仅部分相交时计入完整假期长度（非交集天数）")
        void holidayPartialOverlapCountsFullPeriod() {
            // 假期是整个 7 月，查询只覆盖 7/10~7/15（6 天）
            givenHolidayRows(List.of(
                    holidayRow("summer", "2026-07-01,2026-07-31")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 10), LocalDate.of(2026, 7, 15));

            // 当前实现返回完整假期长度 31，而非交集 6；此处锁定现有语义
            assertEquals(31L, days);
        }

        @Test
        @DisplayName("多个相交假期 -> 累加")
        void multipleHolidaysSumUp() {
            givenHolidayRows(List.of(
                    holidayRow("h1", "2026-07-10,2026-07-12"),
                    holidayRow("h2", "2026-07-20,2026-07-22")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31));

            assertEquals(6L, days); // 3 + 3
        }

        @Test
        @DisplayName("无任何假期配置 -> 返回 0")
        void noHolidaysConfigured() {
            givenHolidayRows(List.of());

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31));

            assertEquals(0L, days);
        }
    }

    // ========================================================================
    // 3. 配置解析与容错
    // ========================================================================
    @Nested
    @DisplayName("loadHolidays: 配置解析与异常容错")
    class ConfigParsingTests {

        @Test
        @DisplayName("不含逗号的配置值被跳过，不解析为假期")
        void valueWithoutCommaIsSkipped() {
            givenHolidayRows(List.of(
                    holidayRow("summer", "not-a-range"),
                    holidayRow("winter", "2026-01-10,2026-01-12")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

            assertEquals(3L, days); // 仅 winter 生效
        }

        @Test
        @DisplayName("含空格的日期可被 trim 后解析")
        void valueWithSpacesIsTrimmed() {
            givenHolidayRows(List.of(
                    holidayRow("summer", " 2026-07-10 , 2026-07-12 ")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31));

            assertEquals(3L, days);
        }

        @Test
        @DisplayName("非法日期格式 -> 异被吞并，返回 0，不向调用方抛出")
        void malformedDateIsSwallowed() {
            givenHolidayRows(List.of(
                    holidayRow("bad", "2026-07-01,not-a-date")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31));

            assertEquals(0L, days);
        }

        @Test
        @DisplayName("数据库异常 -> 被吞并，返回 0，不向调用方抛出")
        void dbExceptionIsSwallowed() {
            when(jdbcTemplate.queryForList(anyString()))
                    .thenThrow(new RuntimeException("table missing"));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31));

            assertEquals(0L, days);
        }
    }

    // ========================================================================
    // 4. 本地缓存（TTL 内不重复查库）
    // ========================================================================
    @Nested
    @DisplayName("缓存: TTL 内不重复查询数据库")
    class CacheTests {

        @Test
        @DisplayName("连续两次计算假期天数 -> 仅查询一次数据库")
        void cacheAvoidsRepeatedDbCalls() {
            givenHolidayRows(List.of(
                    holidayRow("summer", "2026-07-10,2026-07-12")));

            LocalDate start = LocalDate.of(2026, 7, 1);
            LocalDate end = LocalDate.of(2026, 7, 31);

            long first = holidayUtil.countHolidayDaysBetween(start, end);
            long second = holidayUtil.countHolidayDaysBetween(start, end);

            assertEquals(3L, first);
            assertEquals(3L, second);
            verify(jdbcTemplate, times(1)).queryForList(anyString());
        }
    }
}
