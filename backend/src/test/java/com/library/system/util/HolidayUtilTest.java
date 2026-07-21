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
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * HolidayUtil 单元测试
 *
 * <p>HolidayUtil 被 BorrowServiceImpl.calculateOverdueDays 调用，
 * 直接影响读者逾期罚金计算。在添加本测试之前，HolidayUtil 仅在
 * BorrowServiceTest 中以 mock 形式被引用，真实日期算术从未被覆盖。</p>
 *
 * <p>本测试通过 mock JdbcTemplate 隔离数据库，验证：
 * <ul>
 *   <li>空假期列表 / 无重叠 / 完全包含 / 部分重叠等场景</li>
 *   <li>TTL 缓存：1 小时内重复调用不会重复查询数据库</li>
 *   <li>已知缺陷：overlap 计算使用 period 边界而非真正的交集（characterization test）</li>
 * </ul>
 * </p>
 */
@DisplayName("HolidayUtil 单元测试")
class HolidayUtilTest extends BaseTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    @InjectMocks
    private HolidayUtil holidayUtil;

    private List<Map<String, Object>> sampleHolidayRows;

    @BeforeEach
    void setUp() {
        // 一组覆盖典型场景的假期数据：暑假 + 寒假
        sampleHolidayRows = List.of(
                row("summer_holiday", "2026-07-01,2026-08-31"),
                row("winter_holiday", "2026-01-15,2026-02-28")
        );
    }

    private Map<String, Object> row(String key, String value) {
        return Map.of("config_key", key, "config_value", value);
    }

    @Nested
    @DisplayName("countHolidayDaysBetween - 边界与异常输入")
    class BoundaryTests {

        @Test
        @DisplayName("start 为 null - 返回 0 且不查库")
        void countHolidayDaysBetween_nullStart_shouldReturn0WithoutDbHit() {
            assertEquals(0L, holidayUtil.countHolidayDaysBetween(null, LocalDate.of(2026, 7, 10)));
            verifyNoInteractions(jdbcTemplate);
        }

        @Test
        @DisplayName("end 为 null - 返回 0 且不查库")
        void countHolidayDaysBetween_nullEnd_shouldReturn0WithoutDbHit() {
            assertEquals(0L, holidayUtil.countHolidayDaysBetween(LocalDate.of(2026, 7, 10), null));
            verifyNoInteractions(jdbcTemplate);
        }

        @Test
        @DisplayName("start 在 end 之后 - 返回 0 且不查库")
        void countHolidayDaysBetween_startAfterEnd_shouldReturn0WithoutDbHit() {
            assertEquals(0L, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 8, 10), LocalDate.of(2026, 7, 10)));
            verifyNoInteractions(jdbcTemplate);
        }
    }

    @Nested
    @DisplayName("countHolidayDaysBetween - 重叠计算")
    class OverlapTests {

        /**
         * 这是一个 characterization test，记录了一个已知缺陷：
         * countHolidayDaysBetween 在第 43 行使用 `new LocalRange(period.start, period.end)`
         * 而非真正的交集 (max(period.start, start), min(period.end, end))，
         * 导致窗口完全位于假期内时返回整个假期的天数，而非窗口天数。
         *
         * <p>该测试用于防止无意中修复该 bug 而不更新测试。修复后请改为断言正确的窗口天数。</p>
         */
        @Test
        @DisplayName("【已知缺陷】窗口完全位于假期内 - 当前返回整个假期天数，而非窗口天数")
        void countHolidayDaysBetween_windowInsideHoliday_currentlyReturnsFullHolidayLength() {
            when(jdbcTemplate.queryForList(anyString())).thenReturn(sampleHolidayRows);

            // 窗口 7/15 -> 7/21（共 7 天），完全在暑假 7/1 -> 8/31（共 62 天）内
            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 15), LocalDate.of(2026, 7, 21));

            // 当前实现：overlap = (period.start, period.end) = (7/1, 8/31)
            // days = ChronoUnit.DAYS.between(7/1, 8/31) + 1 = 62
            // 期望的正确行为应为 7（窗口长度）
            assertEquals(62L, days,
                    "当前实现存在缺陷：窗口完全位于假期内时返回整个假期长度（62天）而非窗口长度（7天）。" +
                    "修复后请将本断言改为 assertEquals(7L, days, ...)。");
        }

        /**
         * 同上缺陷的另一场景：窗口部分重叠假期时，当前实现返回整个假期的天数，
         * 而非实际重叠部分的天数。这会直接影响 BorrowServiceImpl.calculateOverdueDays
         * 计算的逾期罚金——窗口 12 天，重叠 7 天，期望扣减 7 天，但当前扣减 62 天。
         *
         * <p>该测试用于防止无意中修复该 bug 而不更新测试。修复后请改为断言正确的重叠天数。</p>
         */
        @Test
        @DisplayName("【已知缺陷】窗口部分重叠假期 - 当前返回整个假期天数，而非重叠部分天数")
        void countHolidayDaysBetween_partialOverlap_currentlyReturnsFullHolidayLength() {
            when(jdbcTemplate.queryForList(anyString())).thenReturn(sampleHolidayRows);

            // 窗口 8/25 -> 9/5（共 12 天），暑假 7/1 -> 8/31（共 62 天）
            // 实际重叠部分为 8/25 -> 8/31（共 7 天）
            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 8, 25), LocalDate.of(2026, 9, 5));

            // 当前实现返回整个暑假长度（62 天），而非重叠部分（7 天）
            assertEquals(62L, days,
                    "当前实现存在缺陷：部分重叠时返回整个假期长度（62天）而非重叠部分（7天）。" +
                    "修复后请将本断言改为 assertEquals(7L, days, ...)。");
        }

        @Test
        @DisplayName("假期完全位于窗口之前 - 不贡献天数")
        void countHolidayDaysBetween_holidayBeforeWindow_shouldReturn0() {
            when(jdbcTemplate.queryForList(anyString())).thenReturn(sampleHolidayRows);

            // 窗口 9/10 -> 9/20，暑假 7/1 -> 8/31 已结束
            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 9, 10), LocalDate.of(2026, 9, 20));

            assertEquals(0L, days);
        }

        @Test
        @DisplayName("假期完全位于窗口之后 - 不贡献天数")
        void countHolidayDaysBetween_holidayAfterWindow_shouldReturn0() {
            when(jdbcTemplate.queryForList(anyString())).thenReturn(sampleHolidayRows);

            // 窗口 10/10 -> 10/20，所有假期都在窗口之后或之前
            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 10, 10), LocalDate.of(2026, 10, 20));

            assertEquals(0L, days);
        }

        @Test
        @DisplayName("空假期列表 - 返回 0")
        void countHolidayDaysBetween_emptyHolidays_shouldReturn0() {
            when(jdbcTemplate.queryForList(anyString())).thenReturn(List.of());

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 15), LocalDate.of(2026, 7, 21));

            assertEquals(0L, days);
        }

        @Test
        @DisplayName("多假期均不重叠 - 返回 0")
        void countHolidayDaysBetween_multipleNonOverlappingHolidays_shouldReturn0() {
            when(jdbcTemplate.queryForList(anyString())).thenReturn(sampleHolidayRows);

            // 窗口 5/1 -> 5/10，与暑假/寒假都不重叠
            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 5, 1), LocalDate.of(2026, 5, 10));

            assertEquals(0L, days);
        }
    }

    @Nested
    @DisplayName("TTL 缓存行为")
    class CacheTests {

        @Test
        @DisplayName("1 小时内多次调用 - 仅查询数据库一次")
        void cache_withinTtl_shouldQueryDbOnlyOnce() {
            when(jdbcTemplate.queryForList(anyString())).thenReturn(sampleHolidayRows);

            holidayUtil.countHolidayDaysBetween(LocalDate.of(2026, 7, 15), LocalDate.of(2026, 7, 21));
            holidayUtil.countHolidayDaysBetween(LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 10));
            holidayUtil.countHolidayDaysBetween(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 10));

            verify(jdbcTemplate, times(1)).queryForList(anyString());
        }

        @Test
        @DisplayName("数据库异常 - 不抛出，返回 0 并缓存空列表")
        void loadHolidays_dbError_shouldNotThrowAndReturn0() {
            when(jdbcTemplate.queryForList(anyString()))
                    .thenThrow(new RuntimeException("simulated DB error"));

            // 不应抛出异常
            long days = assertDoesNotThrow(() ->
                    holidayUtil.countHolidayDaysBetween(
                            LocalDate.of(2026, 7, 15), LocalDate.of(2026, 7, 21)));

            assertEquals(0L, days);
        }
    }

    @Nested
    @DisplayName("假期配置解析")
    class ConfigParsingTests {

        /**
         * 该测试同时验证两个行为：
         * 1. config_value 不含逗号的条目会被跳过（不抛异常、不影响其他条目）
         * 2. 暴露已知缺陷：窗口完全位于假期内时返回整个假期天数（参见 OverlapTests）
         */
        @Test
        @DisplayName("【已知缺陷】config_value 不含逗号 - 该条目被跳过；有效条目仍按缺陷行为返回整个假期天数")
        void loadHolidays_valueWithoutComma_shouldSkipEntry() {
            // 一条带逗号 + 一条不带逗号
            List<Map<String, Object>> rows = List.of(
                    row("summer_holiday", "2026-07-01,2026-08-31"),
                    row("malformed_holiday", "not-a-date-range")
            );
            when(jdbcTemplate.queryForList(anyString())).thenReturn(rows);

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 15), LocalDate.of(2026, 7, 21));

            // 畸形条目被跳过，仅暑假生效；
            // 由于已知缺陷，返回整个暑假长度（62 天）而非窗口长度（7 天）
            assertEquals(62L, days,
                    "畸形条目应被跳过。由于 overlap 缺陷，有效条目返回整个假期长度（62天）。" +
                    "修复 overlap 缺陷后请将本断言改为 assertEquals(7L, days, ...)。");
        }

        /**
         * 验证 config_value 中的前后空格会被 trim 后正确解析。
         * 由于 overlap 缺陷，最终返回值仍为整个假期长度（参见 OverlapTests）。
         */
        @Test
        @DisplayName("【已知缺陷】config_value 含前后空格 - 应能 trim 后解析；返回值仍受 overlap 缺陷影响")
        void loadHolidays_valueWithWhitespace_shouldTrimAndParse() {
            List<Map<String, Object>> rows = List.of(
                    row("summer_holiday", "  2026-07-01 , 2026-08-31  ")
            );
            when(jdbcTemplate.queryForList(anyString())).thenReturn(rows);

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 15), LocalDate.of(2026, 7, 21));

            // 若 trim 失败，LocalDate.parse 会抛异常被 catch，返回 0
            // 返回 62（而非 0）说明 trim 成功且假期被加载；由于 overlap 缺陷，返回整个假期长度
            assertEquals(62L, days,
                    "config_value 中的前后空格应被 trim 后正确解析。" +
                    "若返回 0，说明 trim 失败导致解析异常。修复 overlap 缺陷后请改为 assertEquals(7L, days, ...)。");
        }
    }
}
