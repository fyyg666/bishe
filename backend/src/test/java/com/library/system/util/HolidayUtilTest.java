package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * HolidayUtil 单元测试
 *
 * <p>该工具从 sys_config 解析寒暑假配置并计算借阅区间落在假期内的天数，
 * 直接影响逾期罚金的计算结果。涉及：(1) 字符串到 LocalDate 的解析、
 * (2) 区间重叠判定、(3) 1小时缓存。任何解析失败或区间判定错误都会导致
 * 罚金误算或缓存污染。</p>
 *
 * <p>测试使用 mock 的 JdbcTemplate，无真实数据库依赖，完全确定性。</p>
 */
@DisplayName("HolidayUtil 假期天数计算单元测试")
class HolidayUtilTest extends BaseTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    private HolidayUtil holidayUtil;

    @BeforeEach
    void setUp() {
        holidayUtil = new HolidayUtil(jdbcTemplate);
    }

    /** 构造一行 sys_config 记录 */
    private Map<String, Object> row(String key, String value) {
        Map<String, Object> r = new HashMap<>();
        r.put("config_key", key);
        r.put("config_value", value);
        return r;
    }

    // ==================== 输入合法性兜底 ====================
    @Nested
    @DisplayName("输入合法性兜底")
    class InputGuardTests {

        @Test
        @DisplayName("start为null应返回0且不触发DB查询")
        void countHolidayDaysBetween_nullStart_shouldReturnZero() {
            assertEquals(0L, holidayUtil.countHolidayDaysBetween(null, LocalDate.of(2024, 1, 31)));
            verifyNoInteractions(jdbcTemplate);
        }

        @Test
        @DisplayName("end为null应返回0且不触发DB查询")
        void countHolidayDaysBetween_nullEnd_shouldReturnZero() {
            assertEquals(0L, holidayUtil.countHolidayDaysBetween(LocalDate.of(2024, 1, 1), null));
            verifyNoInteractions(jdbcTemplate);
        }

        @Test
        @DisplayName("start晚于end应返回0且不触发DB查询")
        void countHolidayDaysBetween_startAfterEnd_shouldReturnZero() {
            assertEquals(0L, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2024, 2, 1), LocalDate.of(2024, 1, 1)));
            verifyNoInteractions(jdbcTemplate);
        }

        @Test
        @DisplayName("start等于end是合法边界应正常查询DB")
        void countHolidayDaysBetween_startEqualsEnd_shouldQueryDb() {
            when(jdbcTemplate.queryForList(anyString())).thenReturn(Collections.emptyList());

            assertEquals(0L, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 1)));

            verify(jdbcTemplate, times(1)).queryForList(anyString());
        }
    }

    // ==================== 解析与加载 ====================
    @Nested
    @DisplayName("sys_config 配置解析")
    class ParsingTests {

        @Test
        @DisplayName("DB返回空列表时应返回0")
        void emptyDb_shouldReturnZero() {
            when(jdbcTemplate.queryForList(anyString())).thenReturn(Collections.emptyList());

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 31));

            assertEquals(0L, days);
        }

        @Test
        @DisplayName("标准yyyy-MM-dd,yyyy-MM-dd格式应被正确解析")
        void standardFormat_shouldBeParsed() {
            // 假期 2024-01-15 ~ 2024-01-20 = 6天，完全落在查询区间内
            when(jdbcTemplate.queryForList(anyString())).thenReturn(List.of(
                    row("winter_holiday", "2024-01-15,2024-01-20")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 31));

            assertEquals(6L, days);
        }

        @Test
        @DisplayName("日期字符串前后含空格应被trim后正确解析")
        void valueWithSpaces_shouldBeTrimmed() {
            when(jdbcTemplate.queryForList(anyString())).thenReturn(List.of(
                    row("winter_holiday", "  2024-01-15 , 2024-01-20  ")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 31));

            assertEquals(6L, days);
        }

        @Test
        @DisplayName("value为null的行应被静默跳过不抛异常")
        void nullValue_shouldBeSkipped() {
            when(jdbcTemplate.queryForList(anyString())).thenReturn(List.of(
                    row("winter_holiday", null),
                    row("summer_holiday", "2024-07-01,2024-07-10")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2024, 7, 1), LocalDate.of(2024, 7, 31));

            assertEquals(10L, days);
        }

        @Test
        @DisplayName("value不含逗号的行应被静默跳过")
        void valueWithoutComma_shouldBeSkipped() {
            when(jdbcTemplate.queryForList(anyString())).thenReturn(List.of(
                    row("winter_holiday", "not-a-range"),
                    row("summer_holiday", "2024-07-01,2024-07-10")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2024, 7, 1), LocalDate.of(2024, 7, 31));

            assertEquals(10L, days);
        }

        @Test
        @DisplayName("无效日期格式应触发解析异常被外层catch吞掉返回0")
        void invalidDate_shouldBeSwallowedReturnZero() {
            // 注意：当前实现的 catch 块会吞掉整个 loadHolidays 异常，
            // 即一行坏数据会让所有好数据都被丢弃。本测试锁定该当前行为，
            // 防止后续重构静默改变该契约。
            when(jdbcTemplate.queryForList(anyString())).thenReturn(List.of(
                    row("good", "2024-07-01,2024-07-10"),
                    row("bad", "not-a-date,2024-07-20")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2024, 7, 1), LocalDate.of(2024, 7, 31));

            assertEquals(0L, days);
        }

        @Test
        @DisplayName("DB抛异常应被catch吞掉返回0不向上传播")
        void dbException_shouldBeSwallowedReturnZero() {
            when(jdbcTemplate.queryForList(anyString()))
                    .thenThrow(new RuntimeException("DB unavailable"));

            // 不应抛异常
            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2024, 7, 1), LocalDate.of(2024, 7, 31));

            assertEquals(0L, days);
        }
    }

    // ==================== 区间重叠判定 ====================
    @Nested
    @DisplayName("区间重叠判定")
    class OverlapTests {

        @Test
        @DisplayName("假期完全在查询区间之前应被跳过返回0")
        void holidayBeforeRange_shouldBeSkipped() {
            when(jdbcTemplate.queryForList(anyString())).thenReturn(List.of(
                    row("winter", "2024-01-01,2024-01-10")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2024, 7, 1), LocalDate.of(2024, 7, 31));

            assertEquals(0L, days);
        }

        @Test
        @DisplayName("假期完全在查询区间之后应被跳过返回0")
        void holidayAfterRange_shouldBeSkipped() {
            when(jdbcTemplate.queryForList(anyString())).thenReturn(List.of(
                    row("winter", "2024-12-01,2024-12-31")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2024, 7, 1), LocalDate.of(2024, 7, 31));

            assertEquals(0L, days);
        }

        @Test
        @DisplayName("假期与查询区间首日相接（period.end == start）不应被跳过应被计入")
        void holidayEndsAtStart_shouldBeCounted() {
            // isBefore/isAfter 是严格比较，所以 period.end == start 不被排除。
            // 当前实现返回完整假期长度（不计算实际重叠），锁定该行为。
            // 使用1天假期避免跨月天数计算误差。
            when(jdbcTemplate.queryForList(anyString())).thenReturn(List.of(
                    row("winter", "2024-06-30,2024-06-30"))); // 1天

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2024, 6, 30), LocalDate.of(2024, 7, 31));

            assertEquals(1L, days);
        }

        @Test
        @DisplayName("假期与查询区间尾日相接（period.start == end）应被计入")
        void holidayStartsAtEnd_shouldBeCounted() {
            // period.start.isAfter(end) 严格大于，所以 start==end 会计入
            // 当前实现返回完整假期长度（不计算实际重叠），锁定该行为
            when(jdbcTemplate.queryForList(anyString())).thenReturn(List.of(
                    row("winter", "2024-07-31,2024-08-05"))); // 6天

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2024, 7, 1), LocalDate.of(2024, 7, 31));

            assertEquals(6L, days);
        }

        @Test
        @DisplayName("假期与查询区间部分重叠时当前实现返回完整假期长度不计算实际重叠天数")
        void partialOverlap_currentBehavior_returnsFullHolidayLength() {
            // 已知行为：实现使用 period.start/period.end 而非与查询区间的实际重叠部分。
            // 假期 2024-01-01 ~ 2024-01-31 = 31天，查询 2024-01-15 ~ 2024-01-16 仅2天重叠，
            // 但当前实现返回31。锁定此行为以在重构时强制讨论是否修正。
            when(jdbcTemplate.queryForList(anyString())).thenReturn(List.of(
                    row("winter", "2024-01-01,2024-01-31")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2024, 1, 15), LocalDate.of(2024, 1, 16));

            assertEquals(31L, days);
        }

        @Test
        @DisplayName("多个假期与查询区间相交时应累加每个匹配假期的长度")
        void multipleHolidays_shouldSumEachMatchingPeriod() {
            when(jdbcTemplate.queryForList(anyString())).thenReturn(List.of(
                    row("winter", "2024-01-01,2024-01-10"),  // 10天
                    row("summer", "2024-07-01,2024-07-10"))); // 10天

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2024, 1, 5), LocalDate.of(2024, 7, 5));

            assertEquals(20L, days);
        }
    }

    // ==================== 缓存行为 ====================
    @Nested
    @DisplayName("缓存行为")
    class CacheTests {

        @Test
        @DisplayName("同一实例多次调用应只查询DB一次（1小时TTL内）")
        void multipleCallsWithinTtl_shouldQueryDbOnlyOnce() {
            when(jdbcTemplate.queryForList(anyString())).thenReturn(List.of(
                    row("winter", "2024-01-01,2024-01-10")));

            holidayUtil.countHolidayDaysBetween(LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 31));
            holidayUtil.countHolidayDaysBetween(LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 31));
            holidayUtil.countHolidayDaysBetween(LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 31));

            verify(jdbcTemplate, times(1)).queryForList(anyString());
        }

        @Test
        @DisplayName("DB异常后lastLoadTime不更新后续调用仍会重试DB")
        void dbException_followingCallsStillRetryDb() {
            // 当前实现：catch 块不更新 lastLoadTime，所以缓存TTL永远不生效，
            // 每次调用都会重新触发 loadHolidays() —— 也就是每次都打DB。
            // 这意味着DB故障时每次借阅计算都会触发一次DB查询，可能放大故障。
            // 本测试锁定该行为，便于后续重构时讨论是否在失败后短暂熔断。
            when(jdbcTemplate.queryForList(anyString())).thenThrow(new RuntimeException("DB down"));

            long first = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 31));
            long second = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 31));

            assertEquals(0L, first);
            assertEquals(0L, second);
            verify(jdbcTemplate, times(2)).queryForList(anyString());
        }
    }
}
