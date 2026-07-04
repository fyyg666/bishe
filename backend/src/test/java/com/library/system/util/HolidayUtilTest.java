package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * 假期天数计算工具单元测试
 * <p>
 * {@link HolidayUtil#countHolidayDaysBetween(LocalDate, LocalDate)} 被 BorrowService 用于
 * 借阅到期日的假期剔除计算，回归会导致所有借阅 dueDate 偏移，属业务关键路径。
 * 该工具还带 1 小时 TTL 缓存与 JDBC 加载，需覆盖空数据、加载失败、无重叠等边界。
 * </p>
 */
@DisplayName("HolidayUtil 假期计算测试")
class HolidayUtilTest extends BaseTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    private HolidayUtil holidayUtil;

    @BeforeEach
    void setUp() {
        // 每个用例新建实例，确保缓存状态隔离、确定性可复现
        holidayUtil = new HolidayUtil(jdbcTemplate);
    }

    private Map<String, Object> row(String key, String value) {
        Map<String, Object> m = new HashMap<>();
        m.put("config_key", key);
        m.put("config_value", value);
        return m;
    }

    @Nested
    @DisplayName("边界与非法输入")
    class BoundaryTests {

        @Test
        void count_nullStart_shouldReturnZero() {
            assertEquals(0L, holidayUtil.countHolidayDaysBetween(null, LocalDate.of(2026, 1, 31)));
        }

        @Test
        void count_nullEnd_shouldReturnZero() {
            assertEquals(0L, holidayUtil.countHolidayDaysBetween(LocalDate.of(2026, 1, 1), null));
        }

        @Test
        void count_startAfterEnd_shouldReturnZero() {
            assertEquals(0L, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 2, 1), LocalDate.of(2026, 1, 1)));
        }
    }

    @Nested
    @DisplayName("加载失败与空数据")
    class LoadingFailureTests {

        @Test
        void count_whenJdbcThrows_shouldReturnZeroAndNotPropagate() {
            // sys_config 表缺失或查询异常时不应炸掉借阅主流程
            when(jdbcTemplate.queryForList(anyString())).thenThrow(new RuntimeException("table not found"));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

            assertEquals(0L, days);
        }

        @Test
        void count_whenNoHolidayRows_shouldReturnZero() {
            when(jdbcTemplate.queryForList(anyString())).thenReturn(List.of());

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

            assertEquals(0L, days);
        }

        @Test
        void count_whenValueMalformed_shouldSkipAndReturnZero() {
            // config_value 不含 "," 的脏数据应被静默跳过，不影响主流程
            when(jdbcTemplate.queryForList(anyString())).thenReturn(List.of(
                    row("holiday.broken", "not-a-range")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

            assertEquals(0L, days);
        }
    }

    @Nested
    @DisplayName("重叠计算")
    class OverlapTests {

        @Test
        void count_holidayFullyBeforeRange_shouldReturnZero() {
            when(jdbcTemplate.queryForList(anyString())).thenReturn(List.of(
                    row("holiday.winter", "2025-12-20,2025-12-31")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 10), LocalDate.of(2026, 1, 20));

            assertEquals(0L, days);
        }

        @Test
        void count_holidayFullyAfterRange_shouldReturnZero() {
            when(jdbcTemplate.queryForList(anyString())).thenReturn(List.of(
                    row("holiday.spring", "2026-02-01,2026-02-14")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 10), LocalDate.of(2026, 1, 20));

            assertEquals(0L, days);
        }

        @Test
        void count_holidayFullyWithinRange_shouldCountFullHolidayDays() {
            // 假期 1/5~1/9（5天）完全落在查询区间 1/1~1/31 内
            when(jdbcTemplate.queryForList(anyString())).thenReturn(List.of(
                    row("holiday.mid", "2026-01-05,2026-01-09")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

            assertEquals(5L, days);
        }

        @Test
        void count_multipleHolidays_shouldSumDays() {
            when(jdbcTemplate.queryForList(anyString())).thenReturn(List.of(
                    row("holiday.a", "2026-01-05,2026-01-07"),   // 3天
                    row("holiday.b", "2026-01-15,2026-01-17"))); // 3天

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

            assertEquals(6L, days);
        }
    }
}
