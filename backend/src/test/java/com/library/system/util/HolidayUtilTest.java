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
import static org.mockito.Mockito.*;

/**
 * {@link HolidayUtil} 单元测试。
 * <p>
 * 该工具被 {@link com.library.system.service.impl.BorrowServiceImpl} 用于计算借期内的寒暑假天数，
 * 直接影响借阅到期日与超期罚金，属下游使用广泛的业务关键计算。其内部还包含 1 小时 TTL 缓存
 * 与 sys_config 解析逻辑，涉及日期边界与异常兜底，此前在 BorrowServiceTest 等处仅以 Mock
 * 替身出现，{@link HolidayUtil} 自身行为无任何直接测试覆盖。
 * 本测试以"日期区间 → 假期天数"和"缓存/解析副作用"为不变量，覆盖边界与异常路径。
 * </p>
 */
@DisplayName("HolidayUtil 假期天数计算与缓存测试")
class HolidayUtilTest extends BaseTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    private HolidayUtil holidayUtil;

    @BeforeEach
    void setUp() {
        holidayUtil = new HolidayUtil(jdbcTemplate);
    }

    /** 构造一行 sys_config 记录。 */
    private Map<String, Object> row(String key, String value) {
        Map<String, Object> r = new HashMap<>();
        r.put("config_key", key);
        r.put("config_value", value);
        return r;
    }

    private void stubHolidays(Map<String, Object>... rows) {
        when(jdbcTemplate.queryForList(anyString())).thenReturn(List.of(rows));
    }

    // ==================== 输入校验 ====================

    @Nested
    @DisplayName("输入校验与空结果")
    class InputValidationTests {

        @Test
        @DisplayName("start 为 null - 返回 0，不查库")
        void countHolidayDaysBetween_nullStart_returnsZero() {
            assertEquals(0, holidayUtil.countHolidayDaysBetween(null, LocalDate.of(2026, 1, 31)));
            verifyNoInteractions(jdbcTemplate);
        }

        @Test
        @DisplayName("end 为 null - 返回 0，不查库")
        void countHolidayDaysBetween_nullEnd_returnsZero() {
            assertEquals(0, holidayUtil.countHolidayDaysBetween(LocalDate.of(2026, 1, 1), null));
            verifyNoInteractions(jdbcTemplate);
        }

        @Test
        @DisplayName("start 晚于 end - 返回 0，不查库")
        void countHolidayDaysBetween_startAfterEnd_returnsZero() {
            assertEquals(0, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 2, 1), LocalDate.of(2026, 1, 1)));
            verifyNoInteractions(jdbcTemplate);
        }

        @Test
        @DisplayName("无假期配置 - 返回 0")
        void countHolidayDaysBetween_noHolidays_returnsZero() {
            when(jdbcTemplate.queryForList(anyString())).thenReturn(List.of());

            assertEquals(0, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31)));
        }
    }

    // ==================== 假期天数计算（含边界） ====================

    @Nested
    @DisplayName("假期天数计算与边界")
    class CountingTests {

        @Test
        @DisplayName("假期完全落在区间内 - 计入完整假期天数")
        void holidayFullyInsideRange_counted() {
            // 假期 1/10 ~ 1/20，共 11 天（含两端）
            stubHolidays(row("winter", "2026-01-10,2026-01-20"));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

            assertEquals(11, days);
        }

        @Test
        @DisplayName("假期与区间部分重叠 - 计入完整假期天数而非重叠部分（实现行为锁定）")
        void holidayPartialOverlap_countsFullPeriodNotOverlap() {
            // 假期 1/10 ~ 2/20，共 42 天；查询区间 2/1 ~ 2/28，重叠仅 20 天
            // 当前实现使用 (period.start, period.end) 计算 days，并非与查询区间的交集
            // 此测试锁定现有语义：返回 42 而非 20。若未来修复为计算交集，需同步更新本测试
            stubHolidays(row("winter", "2026-01-10,2026-02-20"));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28));

            assertEquals(42, days);
        }

        @Test
        @DisplayName("假期结束日恰好等于区间起始日 - 边界计入")
        void holidayEndEqualsRangeStart_counted() {
            // period.end.isBefore(start) 在相等时为 false → 不跳过
            stubHolidays(row("h", "2026-01-01,2026-01-01"));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 10));

            assertEquals(1, days);
        }

        @Test
        @DisplayName("假期起始日恰好等于区间结束日 - 边界计入")
        void holidayStartEqualsRangeEnd_counted() {
            // period.start.isAfter(end) 在相等时为 false → 不跳过
            stubHolidays(row("h", "2026-01-10,2026-01-10"));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 10));

            assertEquals(1, days);
        }

        @Test
        @DisplayName("假期完全早于区间 - 不计入")
        void holidayBeforeRange_notCounted() {
            stubHolidays(row("h", "2025-12-20,2025-12-31"));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

            assertEquals(0, days);
        }

        @Test
        @DisplayName("假期完全晚于区间 - 不计入")
        void holidayAfterRange_notCounted() {
            stubHolidays(row("h", "2026-02-01,2026-02-10"));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

            assertEquals(0, days);
        }

        @Test
        @DisplayName("多个假期 - 累加全部命中区间的假期天数")
        void multipleHolidays_summed() {
            stubHolidays(
                    row("winter", "2026-01-10,2026-01-20"),  // 11 天，命中
                    row("summer", "2026-07-01,2026-08-31"),  // 62 天，不命中
                    row("spring", "2026-01-25,2026-01-30")   // 6 天，命中
            );

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

            assertEquals(17, days);
        }
    }

    // ==================== 解析与缓存副作用 ====================

    @Nested
    @DisplayName("sys_config 解析与缓存行为")
    class ParsingAndCachingTests {

        @Test
        @DisplayName("config_value 含前后空白 - split 后 trim 仍可解析")
        void valueWithWhitespace_trimmedAndParsed() {
            stubHolidays(row("h", "  2026-01-10 , 2026-01-20  "));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

            assertEquals(11, days);
        }

        @Test
        @DisplayName("config_value 不含逗号 - 该行被跳过，不影响其他行")
        void valueWithoutComma_skipped() {
            stubHolidays(
                    row("malformed", "no-comma-here"),
                    row("valid", "2026-01-10,2026-01-20")
            );

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

            assertEquals(11, days);
        }

        @Test
        @DisplayName("config_value 为 null - 该行被跳过，不抛异常")
        void nullValue_skipped() {
            Map<String, Object> nullRow = new HashMap<>();
            nullRow.put("config_key", "k");
            nullRow.put("config_value", null);
            stubHolidays(nullRow, row("valid", "2026-01-10,2026-01-20"));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

            assertEquals(11, days);
        }

        @Test
        @DisplayName("config_value 日期格式非法 - 整批加载失败，返回 0，不抛异常")
        void malformedDate_loadAborts_returnsZero() {
            // LocalDate.parse 抛异常被外层 try/catch 捕获，cachedHolidays 保持空
            stubHolidays(
                    row("bad", "not-a-date,2026-01-20"),
                    row("good", "2026-01-10,2026-01-20")
            );

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

            assertEquals(0, days);
        }

        @Test
        @DisplayName("jdbcTemplate 抛异常 - 降级返回 0，不向上传播")
        void jdbcTemplateThrows_returnsZeroWithoutPropagation() {
            when(jdbcTemplate.queryForList(anyString()))
                    .thenThrow(new RuntimeException("table sys_config does not exist"));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

            assertEquals(0, days);
        }

        @Test
        @DisplayName("TTL 内多次调用 - 仅查库一次（缓存命中）")
        void cacheHit_queriesDatabaseOnceWithinTtl() {
            stubHolidays(row("h", "2026-01-10,2026-01-20"));

            LocalDate start = LocalDate.of(2026, 1, 1);
            LocalDate end = LocalDate.of(2026, 1, 31);

            holidayUtil.countHolidayDaysBetween(start, end);
            holidayUtil.countHolidayDaysBetween(start, end);
            holidayUtil.countHolidayDaysBetween(start, end);

            verify(jdbcTemplate, times(1)).queryForList(anyString());
        }
    }
}
