package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * HolidayUtil 单元测试
 *
 * <p>该工具被 BorrowServiceImpl 用于计算借期/逾期/赔偿/信用扣分时排除寒暑假天数，
 * 是借阅与赔偿业务的关键依赖。其内部依赖 sys_config 表查询 + 1 小时 TTL 缓存，
 * 缓存失效或 DB 异常处理不当会直接影响所有借阅费用计算。</p>
 *
 * <p>注：此处不使用 Mockito mock JdbcTemplate —— 该类继承自 JdbcAccessor，在
 * Java 25 byte-buddy 下无法被 inline mock maker 正确代理。改用真实子类
 * {@link StubJdbcTemplate} 重写 {@code queryForList(String)} 单一方法，零依赖、
 * 确定性、跨 Java 版本可用。</p>
 */
@DisplayName("HolidayUtil 假期天数计算单元测试")
class HolidayUtilTest extends BaseTest {

    private StubJdbcTemplate jdbcTemplate;
    private HolidayUtil holidayUtil;

    @BeforeEach
    void setUp() {
        jdbcTemplate = new StubJdbcTemplate();
        holidayUtil = new HolidayUtil(jdbcTemplate);
    }

    private Map<String, Object> row(String key, String value) {
        return Map.of("config_key", key, "config_value", value);
    }

    @Nested
    @DisplayName("边界条件")
    class BoundaryTests {

        @Test
        @DisplayName("start为null应返回0且不查询数据库")
        void countHolidayDaysBetween_nullStart_shouldReturnZero() {
            assertEquals(0L, holidayUtil.countHolidayDaysBetween(null, LocalDate.of(2026, 1, 1)));
            assertFalse(jdbcTemplate.wasQueryForListCalled(),
                    "start 为 null 时不应触发数据库查询");
        }

        @Test
        @DisplayName("end为null应返回0且不查询数据库")
        void countHolidayDaysBetween_nullEnd_shouldReturnZero() {
            assertEquals(0L, holidayUtil.countHolidayDaysBetween(LocalDate.of(2026, 1, 1), null));
            assertFalse(jdbcTemplate.wasQueryForListCalled(),
                    "end 为 null 时不应触发数据库查询");
        }

        @Test
        @DisplayName("start晚于end应返回0且不查询数据库")
        void countHolidayDaysBetween_startAfterEnd_shouldReturnZero() {
            assertEquals(0L, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 2, 1), LocalDate.of(2026, 1, 1)));
            assertFalse(jdbcTemplate.wasQueryForListCalled(),
                    "start 晚于 end 时不应触发数据库查询");
        }
    }

    @Nested
    @DisplayName("区间计算")
    class RangeCalculationTests {

        @Test
        @DisplayName("查询区间完全包含某假期时，应返回该假期的完整天数")
        void countHolidayDaysBetween_queryContainsHoliday_shouldReturnFullPeriodDays() {
            jdbcTemplate.enqueueReturn(List.of(
                    row("winter_holiday", "2026-01-15,2026-02-15")));

            // 查询区间 2026-01-01 ~ 2026-03-01 完全覆盖假期 2026-01-15 ~ 2026-02-15
            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 1));

            // 假期天数 = 2026-01-15 至 2026-02-15 含首尾 = 32 天
            assertEquals(32L, days);
        }

        @Test
        @DisplayName("查询区间与所有假期均不相交时，应返回0")
        void countHolidayDaysBetween_noOverlap_shouldReturnZero() {
            jdbcTemplate.enqueueReturn(List.of(
                    row("winter_holiday", "2026-01-15,2026-02-15")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 10));

            assertEquals(0L, days);
        }

        @Test
        @DisplayName("多个假期均与查询区间相交时，应累加每个假期的完整天数")
        void countHolidayDaysBetween_multipleHolidays_shouldSumPeriodDays() {
            jdbcTemplate.enqueueReturn(List.of(
                    row("winter_holiday", "2026-01-15,2026-02-15"),
                    row("summer_holiday", "2026-07-01,2026-07-10")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31));

            // 冬假 32 天 + 暑假 10 天 = 42 天
            assertEquals(42L, days);
        }

        @Test
        @DisplayName("config_value不含逗号时应跳过该配置项")
        void countHolidayDaysBetween_invalidConfigValue_shouldSkipEntry() {
            jdbcTemplate.enqueueReturn(List.of(
                    row("holiday_invalid", "not-a-range")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31));

            assertEquals(0L, days);
        }

        @Test
        @DisplayName("假期与查询区间仅在首日相切时，应计入假期天数")
        void countHolidayDaysBetween_holidayEndsOnQueryStart_shouldCount() {
            // 假期 2026-01-01 ~ 2026-01-03，查询从 2026-01-03 开始（端点相切）
            jdbcTemplate.enqueueReturn(List.of(
                    row("new_year", "2026-01-01,2026-01-03")));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 3), LocalDate.of(2026, 1, 5));

            // 按当前实现：相交即返回假期完整天数 3
            assertEquals(3L, days);
        }
    }

    @Nested
    @DisplayName("缓存与异常降级")
    class CacheAndResilienceTests {

        @Test
        @DisplayName("TTL窗口内重复调用应命中缓存，仅查询数据库一次")
        void countHolidayDaysBetween_repeatedCallWithinTtl_shouldHitCache() {
            jdbcTemplate.enqueueReturn(List.of(
                    row("winter_holiday", "2026-01-15,2026-02-15")));

            holidayUtil.countHolidayDaysBetween(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 1));
            holidayUtil.countHolidayDaysBetween(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 1));

            assertEquals(1, jdbcTemplate.queryForListCount(),
                    "TTL 窗口内重复调用应命中缓存，仅查询数据库一次");
        }

        @Test
        @DisplayName("数据库查询抛异常时应吞掉异常并返回0，不向上层传播")
        void countHolidayDaysBetween_dbThrowsException_shouldSwallowAndReturnZero() {
            jdbcTemplate.enqueueThrow(new RuntimeException("DB down"));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 1));

            assertEquals(0L, days);
        }

        @Test
        @DisplayName("数据库异常后再次调用应重试加载（缓存未刷新）")
        void countHolidayDaysBetween_retryAfterDbFailure_shouldReload() {
            jdbcTemplate.enqueueThrow(new RuntimeException("DB down"));
            jdbcTemplate.enqueueReturn(List.of(row("winter_holiday", "2026-01-15,2026-02-15")));

            // 第一次：DB 异常 → 0
            long first = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 1));
            assertEquals(0L, first);

            // 第二次：DB 恢复 → 应重试并加载成功
            long second = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 1));
            assertEquals(32L, second);

            assertEquals(2, jdbcTemplate.queryForListCount(),
                    "异常后缓存未刷新，再次调用应重新查询数据库");
        }
    }

    /**
     * JdbcTemplate 的最小桩实现，仅重写 HolidayUtil 实际依赖的
     * {@code queryForList(String sql)} 方法。
     *
     * <p>采用 FIFO 队列依次返回预置结果或异常，支持 Mockito 的
     * {@code when().thenReturn() / thenThrow()} 链式语义。该实现：</p>
     * <ul>
     *   <li>不依赖 Mockito（避免 Java 25 byte-buddy 限制）</li>
     *   <li>不依赖 DataSource（HolidayUtil 仅调用 queryForList）</li>
     *   <li>记录调用次数，支持 {@code verify(times(N))} 等价断言</li>
     * </ul>
     */
    private static class StubJdbcTemplate extends JdbcTemplate {

        private final Queue<Object> responses = new LinkedList<>();
        private int queryForListCount = 0;

        void enqueueReturn(List<Map<String, Object>> rows) {
            responses.add(rows);
        }

        void enqueueThrow(RuntimeException ex) {
            responses.add(ex);
        }

        int queryForListCount() {
            return queryForListCount;
        }

        boolean wasQueryForListCalled() {
            return queryForListCount > 0;
        }

        @Override
        public List<Map<String, Object>> queryForList(String sql) throws DataAccessException {
            queryForListCount++;
            Object next = responses.poll();
            if (next instanceof RuntimeException) {
                throw (RuntimeException) next;
            }
            if (next == null) {
                return Collections.emptyList();
            }
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> result = (List<Map<String, Object>>) next;
            return result;
        }
    }
}
