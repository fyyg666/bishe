package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link HolidayUtil} 单元测试。
 *
 * <p>覆盖理由：HolidayUtil 从 sys_config 解析寒暑假配置并参与逾期罚款计算
 * （见 BorrowServiceImpl#calculateOverdueDays）。解析容错、缓存 TTL 与重叠天数计算
 * 任何一处回归都会直接影响罚款金额或导致缓存击穿 DB。当前代码仅以 {@code @Mock}
 * 形式作为 BorrowService 的协作者出现，HolidayUtil 自身零直接覆盖。</p>
 *
 * <p>实现说明：{@link JdbcTemplate} 是具体类，在沙箱 Java 25 + Mockito-inline 环境下
 * Byte Buddy 无法 instrument（"Java 25 (69) is not supported by Byte Buddy which
 * officially supports Java 22 (66)"），故 {@code @Mock JdbcTemplate} 全部 ERROR。
 * HolidayUtil 仅依赖 {@code queryForList(String)}，故用 JdbcTemplate 子类 stub
 * 重写该方法并捕获调用次数，效果等价于 Mockito mock，但避开 Byte Buddy 兼容性问题。</p>
 */
@DisplayName("HolidayUtil 单元测试 — 解析、缓存与重叠计算")
class HolidayUtilTest extends BaseTest {

    /**
     * JdbcTemplate stub：捕获 queryForList 调用次数与 SQL。
     * 支持入队多个 Result（按调用顺序消费），用于「首次失败/二次成功」等场景。
     */
    static class StubJdbcTemplate extends JdbcTemplate {
        final List<String> queriedSqls = new ArrayList<>();
        private final Deque<Result> queue = new ArrayDeque<>();

        void enqueueRows(List<Map<String, Object>> rows) {
            queue.add(Result.of(rows));
        }

        void enqueueThrow(RuntimeException ex) {
            queue.add(Result.throwing(ex));
        }

        @Override
        public List<Map<String, Object>> queryForList(String sql) throws DataAccessException {
            queriedSqls.add(sql);
            if (queue.isEmpty()) {
                throw new IllegalStateException("Stub queue exhausted: no more results configured");
            }
            return queue.poll().resolve();
        }

        int callCount() {
            return queriedSqls.size();
        }
    }

    /** 一次 queryForList 的预期结果：返回行，或抛异常。 */
    static class Result {
        private final List<Map<String, Object>> rows;
        private final RuntimeException ex;

        private Result(List<Map<String, Object>> rows, RuntimeException ex) {
            this.rows = rows;
            this.ex = ex;
        }

        static Result of(List<Map<String, Object>> rows) {
            return new Result(rows, null);
        }

        static Result throwing(RuntimeException ex) {
            return new Result(null, ex);
        }

        List<Map<String, Object>> resolve() {
            if (ex != null) {
                throw ex;
            }
            return rows;
        }
    }

    private StubJdbcTemplate jdbcTemplate;
    private HolidayUtil holidayUtil;

    @BeforeEach
    void setUp() {
        jdbcTemplate = new StubJdbcTemplate();
        holidayUtil = new HolidayUtil(jdbcTemplate);
    }

    /** 构造一行 sys_config 记录（key + value）。 */
    private static Map<String, Object> row(String key, String value) {
        Map<String, Object> m = new HashMap<>();
        m.put("config_key", key);
        m.put("config_value", value);
        return m;
    }

    // =====================================================================
    // 入口防御：null / 倒序输入
    // =====================================================================
    @Nested
    @DisplayName("countHolidayDaysBetween — 入口防御")
    class InputGuardTests {

        @Test
        @DisplayName("start 为 null 应直接返回 0，不查询 DB")
        void startNull_shouldReturnZeroWithoutDb() {
            long result = holidayUtil.countHolidayDaysBetween(null, LocalDate.of(2026, 8, 31));
            assertEquals(0L, result);
            assertEquals(0, jdbcTemplate.callCount());
        }

        @Test
        @DisplayName("end 为 null 应直接返回 0，不查询 DB")
        void endNull_shouldReturnZeroWithoutDb() {
            long result = holidayUtil.countHolidayDaysBetween(LocalDate.of(2026, 8, 1), null);
            assertEquals(0L, result);
            assertEquals(0, jdbcTemplate.callCount());
        }

        @Test
        @DisplayName("start 在 end 之后应直接返回 0，不查询 DB")
        void startAfterEnd_shouldReturnZeroWithoutDb() {
            long result = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 8, 31), LocalDate.of(2026, 8, 1));
            assertEquals(0L, result);
            assertEquals(0, jdbcTemplate.callCount());
        }
    }

    // =====================================================================
    // 加载与缓存
    // =====================================================================
    @Nested
    @DisplayName("加载与缓存 — 解析 sys_config 行与 TTL 行为")
    class LoadingAndCacheTests {

        @Test
        @DisplayName("空 sys_config 结果应导致 countHolidayDaysBetween 返回 0")
        void emptyConfig_shouldReturnZero() {
            jdbcTemplate.enqueueRows(List.of());

            long result = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31));

            assertEquals(0L, result);
            assertEquals(1, jdbcTemplate.callCount());
        }

        @Test
        @DisplayName("合法的 \"start,end\" 配置应被解析为单条假期")
        void validConfig_shouldBeParsedAsSinglePeriod() {
            jdbcTemplate.enqueueRows(List.of(
                    row("summer_holiday", "2026-07-01,2026-08-31")
            ));

            // 查询区间与假期完全重合 → 应返回 62 天（7/1 ~ 8/31 含两端）
            long result = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 8, 31));

            assertEquals(62L, result);
        }

        @Test
        @DisplayName("多条假期配置应被解析为多条独立记录")
        void multipleConfigs_shouldBeParsedAsMultiplePeriods() {
            jdbcTemplate.enqueueRows(List.of(
                    row("winter_holiday", "2026-01-10,2026-02-20"),
                    row("summer_holiday", "2026-07-01,2026-08-31")
            ));

            // 查询跨两段假期 → winter 42 天 + summer 62 天 = 104
            long result = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31));

            assertEquals(104L, result);
        }

        @Test
        @DisplayName("格式异常的行（无逗号）应被跳过，不影响其他合法行")
        void malformedConfig_shouldBeSkipped() {
            jdbcTemplate.enqueueRows(List.of(
                    row("malformed_holiday", "2026-07-01"),     // 无逗号 → 跳过
                    row("valid_holiday", "2026-07-01,2026-07-31")
            ));

            long result = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31));

            // 仅合法行生效 → 31 天
            assertEquals(31L, result);
        }

        @Test
        @DisplayName("jdbcTemplate 抛异常应被吞掉并返回 0，不让上层调用者崩溃")
        void dbException_shouldBeSwallowedAndReturnZero() {
            jdbcTemplate.enqueueThrow(new RuntimeException("连接失败"));

            long result = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31));

            assertEquals(0L, result);
            assertEquals(1, jdbcTemplate.callCount());
        }

        @Test
        @DisplayName("缓存 TTL：连续两次调用在 1 小时内只查 DB 一次")
        void cacheTtl_subsequentCallShouldUseCache() {
            jdbcTemplate.enqueueRows(List.of(
                    row("summer_holiday", "2026-07-01,2026-08-31")
            ));

            holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31));
            holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31));

            assertEquals(1, jdbcTemplate.callCount(),
                    "缓存 TTL 内应只查 DB 一次");
        }

        @Test
        @DisplayName("加载失败时不更新 lastLoadTime：下次调用会重新尝试 DB")
        void failedLoad_doesNotUpdateCacheTime_nextCallRetries() {
            jdbcTemplate.enqueueThrow(new RuntimeException("首次失败"));
            jdbcTemplate.enqueueRows(List.of(row("summer_holiday", "2026-07-01,2026-07-31")));

            // 第一次：DB 抛异常 → 返回 0
            long first = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31));
            assertEquals(0L, first);

            // 第二次：未命中缓存 → 重新查询并成功 → 返回 31
            long second = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31));
            assertEquals(31L, second);

            assertEquals(2, jdbcTemplate.callCount(),
                    "首次失败后下次应重试 DB");
        }
    }

    // =====================================================================
    // 区间过滤：不重叠假期应被排除
    // =====================================================================
    @Nested
    @DisplayName("区间过滤 — 与查询区间不重叠的假期应被跳过")
    class NonOverlapExclusionTests {

        @Test
        @DisplayName("假期完全早于查询区间应被排除")
        void holidayBeforeQuery_shouldBeExcluded() {
            jdbcTemplate.enqueueRows(List.of(
                    row("past_holiday", "2025-12-01,2025-12-31")
            ));

            long result = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31));

            assertEquals(0L, result);
        }

        @Test
        @DisplayName("假期完全晚于查询区间应被排除")
        void holidayAfterQuery_shouldBeExcluded() {
            jdbcTemplate.enqueueRows(List.of(
                    row("future_holiday", "2026-12-01,2026-12-31")
            ));

            long result = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31));

            assertEquals(0L, result);
        }

        @Test
        @DisplayName("假期完全包含于查询区间内应返回完整假期天数")
        void holidayFullyInsideQuery_shouldReturnFullHolidayDays() {
            jdbcTemplate.enqueueRows(List.of(
                    row("summer_holiday", "2026-07-10,2026-07-20")
            ));

            // 查询区间 [7/1, 7/31] 完全包含假期 [7/10, 7/20]
            long result = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31));

            // 7/10 ~ 7/20 含两端 = 11 天
            assertEquals(11L, result);
        }
    }

    // =====================================================================
    // 缺陷暴露：部分重叠时返回完整假期天数而非重叠天数（影响罚款计算）
    // =====================================================================
    @Nested
    @DisplayName("BUG — 部分重叠返回完整假期天数（应为重叠天数）")
    class Defect_PartialOverlapReturnsFullHolidayDuration {

        /**
         * BUG: {@code countHolidayDaysBetween} 中
         * {@code LocalRange overlap = new LocalRange(period.start, period.end);}
         * 直接使用假期区间作为 overlap，未与查询区间取交集。
         * 后果：当读者逾期仅落在假期某几天内时，整个假期长度被错误地从逾期天数中扣除，
         * 导致 {@code BorrowServiceImpl#calculateOverdueDays} 返回过小甚至 0 的逾期天数，
         * 直接少收或免收罚款。
         *
         * 此测试沿用 {@link com.library.system.service.DefectExposureTest} 的设计：
         * 当缺陷存在时测试通过（锁定缺陷行为），缺陷被修复后测试失败提醒更新。
         */
        @Test
        @DisplayName("【缺陷验证】部分重叠查询应返回完整假期长度（实际应为重叠长度）")
        void partialOverlap_currentlyReturnsFullHolidayDuration() {
            jdbcTemplate.enqueueRows(List.of(
                    row("summer_holiday", "2026-08-01,2026-08-31")
            ));

            // 查询区间 [8/15, 8/20] 与假期 [8/1, 8/31] 仅重叠 6 天
            // 正确行为：返回 6
            // 当前实现：返回 31（整个假期长度），导致 calculateOverdueDays 计算为负值后 max(0,...)
            long result = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 8, 15), LocalDate.of(2026, 8, 20));

            // 锁定当前缺陷行为：返回 31 而非 6
            assertEquals(31L, result,
                    "BUG-HOLIDAY-001: 部分重叠查询返回完整假期长度而非重叠长度。"
                            + "源文件: HolidayUtil.java countHolidayDaysBetween 中 LocalRange overlap = new LocalRange(period.start, period.end)"
                            + "应改为 LocalRange overlap = new LocalRange(max(period.start, start), min(period.end, end))。"
                            + "影响: BorrowServiceImpl#calculateOverdueDays 中 totalDays - holidayDays 可能下溢为负被 max(0,...) 吞掉，少收罚款。");

            // 至少应调用过一次 DB 以确保 cachedHolidays 已加载
            assertTrue(jdbcTemplate.callCount() >= 1, "应至少查询一次 DB");
            assertTrue(jdbcTemplate.callCount() <= 1, "缓存 TTL 内应只查 DB 一次");
        }
    }
}
