package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * {@link HolidayUtil} 单元测试。
 * <p>
 * 该工具从 {@code sys_config} 动态加载寒暑假区间并计算日期区间内的假期天数，
 * 被借阅/逾期相关流程用于剔除假期。属下游使用广泛的共享工具，且包含 TTL 缓存、
 * 日期重叠判断、DB 异常吞咽与 null 防御等逻辑，回归会影响逾期罚金等业务计算，风险较高。
 * </p>
 * <p>
 * 本测试锁定：null/非法输入防御、非重叠区间的跳过逻辑、DB 异常时的优雅降级、
 * TTL 缓存命中（重复调用不重复查库）以及区间重叠时的天数计算行为。
 * </p>
 */
@DisplayName("HolidayUtil 假期天数计算测试")
class HolidayUtilTest extends BaseTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    @InjectMocks
    private HolidayUtil holidayUtil;

    private List<Map<String, Object>> row(String key, String value) {
        Map<String, Object> r = new HashMap<>();
        r.put("config_key", key);
        r.put("config_value", value);
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(r);
        return rows;
    }

    // ==================== 输入防御 ====================

    @Nested
    @DisplayName("countHolidayDaysBetween 输入防御")
    class InputGuardTests {

        @Test
        @DisplayName("start 为 null - 返回 0 且不查库")
        void nullStart_returnsZeroWithoutDb() {
            assertEquals(0, holidayUtil.countHolidayDaysBetween(null, LocalDate.of(2026, 1, 15)));
            verifyNoInteractions(jdbcTemplate);
        }

        @Test
        @DisplayName("end 为 null - 返回 0 且不查库")
        void nullEnd_returnsZeroWithoutDb() {
            assertEquals(0, holidayUtil.countHolidayDaysBetween(LocalDate.of(2026, 1, 10), null));
            verifyNoInteractions(jdbcTemplate);
        }

        @Test
        @DisplayName("start 晚于 end - 返回 0 且不查库")
        void startAfterEnd_returnsZeroWithoutDb() {
            assertEquals(0, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 15), LocalDate.of(2026, 1, 10)));
            verifyNoInteractions(jdbcTemplate);
        }
    }

    // ==================== 重叠与跳过逻辑 ====================

    @Nested
    @DisplayName("区间重叠与跳过逻辑")
    class OverlapTests {

        @Test
        @DisplayName("查询区间完全在假期之后 - 跳过，返回 0")
        void queryAfterHoliday_shouldSkip() {
            when(jdbcTemplate.queryForList(anyString()))
                    .thenReturn(row("winter", "2026-01-01,2026-01-31"));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 10));

            assertEquals(0, days);
        }

        @Test
        @DisplayName("查询区间完全在假期之前 - 跳过，返回 0")
        void queryBeforeHoliday_shouldSkip() {
            when(jdbcTemplate.queryForList(anyString()))
                    .thenReturn(row("winter", "2026-01-01,2026-01-31"));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2025, 6, 1), LocalDate.of(2025, 6, 10));

            assertEquals(0, days);
        }

        @Test
        @DisplayName("查询区间与假期重叠 - 返回假期天数（锁定当前计算行为）")
        void queryOverlappingHoliday_returnsHolidayDays() {
            // 注意：当前实现对重叠区间返回的是整个假期区间的天数（period.start..period.end + 1），
            // 而非与查询区间的交集天数。此处锁定现有行为以捕获回归；若后续修正为交集计算，需同步更新本断言。
            when(jdbcTemplate.queryForList(anyString()))
                    .thenReturn(row("winter", "2026-01-01,2026-01-31"));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 10), LocalDate.of(2026, 1, 15));

            assertEquals(31, days);
        }
    }

    // ==================== 配置解析与降级 ====================

    @Nested
    @DisplayName("配置解析与降级")
    class ConfigParsingTests {

        @Test
        @DisplayName("无任何假期配置 - 返回 0")
        void noHolidays_returnsZero() {
            when(jdbcTemplate.queryForList(anyString())).thenReturn(List.of());

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 10), LocalDate.of(2026, 1, 15));

            assertEquals(0, days);
        }

        @Test
        @DisplayName("非法配置值（不含逗号）- 跳过该条，不抛异常，返回 0")
        void malformedConfigValue_skippedGracefully() {
            when(jdbcTemplate.queryForList(anyString()))
                    .thenReturn(row("winter", "not-a-range"));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 10), LocalDate.of(2026, 1, 15));

            assertEquals(0, days);
        }

        @Test
        @DisplayName("DB 查询抛异常 - 优雅降级返回 0，不向上传播")
        void dbFailure_degradesGracefully() {
            when(jdbcTemplate.queryForList(anyString()))
                    .thenThrow(new RuntimeException("table sys_config not exists"));

            long days = assertDoesNotThrow(() -> holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 10), LocalDate.of(2026, 1, 15)));

            assertEquals(0, days);
        }
    }

    // ==================== TTL 缓存 ====================

    @Nested
    @DisplayName("TTL 缓存命中")
    class CacheTests {

        @Test
        @DisplayName("TTL 内重复调用 - 仅查库一次，使用缓存结果")
        void repeatedCallsWithinTtl_queryDbOnce() {
            when(jdbcTemplate.queryForList(anyString()))
                    .thenReturn(row("winter", "2026-01-01,2026-01-31"));

            LocalDate start = LocalDate.of(2026, 1, 10);
            LocalDate end = LocalDate.of(2026, 1, 15);

            holidayUtil.countHolidayDaysBetween(start, end);
            holidayUtil.countHolidayDaysBetween(start, end);
            holidayUtil.countHolidayDaysBetween(start, end);

            verify(jdbcTemplate, times(1)).queryForList(anyString());
        }
    }
}
