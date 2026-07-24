package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * HolidayUtil 单元测试。
 *
 * <p>覆盖动机：HolidayUtil 被借阅逾期计算逻辑（BorrowService）依赖，用于剔除寒暑假天数。
 * 该类原本仅在 BorrowServiceTest 等测试中以 Mock 形式存在，其自身的『配置加载』『缓存 TTL』『日期重叠计算』
 * 三段逻辑从未被直接测试。一旦 loadHolidays 解析退化或缓存失效，将直接影响所有借阅逾期的判定结果。</p>
 *
 * <p>实现说明：JdbcTemplate 是具体类，在 JDK 25 + Mockito inline mockmaker 环境下无法 mock，
 * 故使用可记录调用次数与可控返回值的子类桩件替代，避免环境依赖且更具可读性。</p>
 */
@DisplayName("HolidayUtil 单元测试")
class HolidayUtilTest extends BaseTest {

    /**
     * JdbcTemplate 桩件：仅重写 HolidayUtil 实际调用的 queryForList(String) 方法。
     * 可注入返回结果或异常，并记录调用次数用于缓存验证。
     */
    static class StubJdbcTemplate extends JdbcTemplate {
        private List<Map<String, Object>> rows = List.of();
        private RuntimeException exception;
        int queryCount = 0;

        void setRows(List<Map<String, Object>> rows) {
            this.rows = rows;
            this.exception = null;
        }

        void setException(RuntimeException exception) {
            this.exception = exception;
        }

        @Override
        public List<Map<String, Object>> queryForList(String sql) {
            queryCount++;
            if (exception != null) {
                throw exception;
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

    private Map<String, Object> row(String key, String value) {
        Map<String, Object> map = new HashMap<>();
        map.put("config_key", key);
        map.put("config_value", value);
        return map;
    }

    @Nested
    @DisplayName("countHolidayDaysBetween 输入校验")
    class InputValidationTests {

        @Test
        @DisplayName("start 为 null 应返回 0，不触发数据库查询")
        void countHolidayDaysBetween_nullStart_shouldReturnZero() {
            assertEquals(0L, holidayUtil.countHolidayDaysBetween(null, LocalDate.of(2026, 1, 31)));
            assertEquals(0, jdbcTemplate.queryCount);
        }

        @Test
        @DisplayName("end 为 null 应返回 0，不触发数据库查询")
        void countHolidayDaysBetween_nullEnd_shouldReturnZero() {
            assertEquals(0L, holidayUtil.countHolidayDaysBetween(LocalDate.of(2026, 1, 1), null));
            assertEquals(0, jdbcTemplate.queryCount);
        }

        @Test
        @DisplayName("start 晚于 end 应返回 0，不触发数据库查询")
        void countHolidayDaysBetween_startAfterEnd_shouldReturnZero() {
            assertEquals(0L, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 2, 10), LocalDate.of(2026, 1, 1)));
            assertEquals(0, jdbcTemplate.queryCount);
        }
    }

    @Nested
    @DisplayName("countHolidayDaysBetween 假期天数计算")
    class CalculationTests {

        @Test
        @DisplayName("查询区间完全包含单个假期时应返回该假期完整天数")
        void countHolidayDaysBetween_fullyContained_shouldReturnFullHolidayDays() {
            // 寒假 2026-01-15 ~ 2026-02-15，共 32 天 (15日-15日 + 1)
            jdbcTemplate.setRows(List.of(
                    row("winter_holiday", "2026-01-15,2026-02-15")
            ));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 31));

            assertEquals(32L, days);
        }

        @Test
        @DisplayName("查询区间与假期无重叠时应返回 0")
        void countHolidayDaysBetween_noOverlap_shouldReturnZero() {
            jdbcTemplate.setRows(List.of(
                    row("winter_holiday", "2026-01-15,2026-02-15")
            ));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31));

            assertEquals(0L, days);
        }

        @Test
        @DisplayName("假期 end 等于查询 start（边界）应触发命中分支并返回假期完整天数")
        void countHolidayDaysBetween_boundaryEndEqualsStart_shouldCount() {
            // 当前实现：period.end.isBefore(start) 为 false 时进入计算分支，
            // 但实际计算使用 period 全长，而非交集。
            jdbcTemplate.setRows(List.of(
                    row("winter_holiday", "2026-01-15,2026-01-20")
            ));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 20), LocalDate.of(2026, 1, 31));

            // 边界：end=01-20 不 before start=01-20，进入计算分支，返回 6 天（01-15~01-20 全长）
            assertEquals(6L, days);
        }

        @Test
        @DisplayName("多个不重叠假期应累加各自天数")
        void countHolidayDaysBetween_multipleHolidays_shouldSum() {
            jdbcTemplate.setRows(List.of(
                    row("winter_holiday", "2026-01-15,2026-01-20"),   // 6 天
                    row("summer_holiday", "2026-07-01,2026-07-10")    // 10 天
            ));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31));

            assertEquals(16L, days);
        }

        @Test
        @DisplayName("配置缺失（DB 返回空列表）应返回 0")
        void countHolidayDaysBetween_noConfig_shouldReturnZero() {
            jdbcTemplate.setRows(List.of());

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

            assertEquals(0L, days);
        }

        @Test
        @DisplayName("配置值不含逗号（格式异常）应跳过该条目并继续解析其余配置")
        void countHolidayDaysBetween_malformedConfig_shouldSkipEntry() {
            jdbcTemplate.setRows(List.of(
                    row("winter_holiday", "invalid-value"),             // 格式异常，跳过
                    row("summer_holiday", "2026-07-01,2026-07-10")     // 10 天
            ));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31));

            assertEquals(10L, days);
        }
    }

    @Nested
    @DisplayName("数据库异常容错")
    class DbFailureTests {

        @Test
        @DisplayName("数据库查询抛异常时应返回 0，不向上传播")
        void countHolidayDaysBetween_dbThrows_shouldReturnZero() {
            jdbcTemplate.setException(new RuntimeException("DB unavailable"));

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

            assertEquals(0L, days);
        }

        @Test
        @DisplayName("数据库异常后再次调用应重试查询（缓存未成功建立）")
        void countHolidayDaysBetween_dbFailureThenRecover_shouldRetryAndReturnData() {
            // 第一次抛异常
            jdbcTemplate.setException(new RuntimeException("first fail"));
            long first = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 31));
            assertEquals(0L, first);
            assertEquals(1, jdbcTemplate.queryCount);

            // 第二次恢复数据
            jdbcTemplate.setRows(List.of(row("winter_holiday", "2026-01-15,2026-02-15")));
            long second = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 31));
            assertEquals(32L, second);
            assertEquals(2, jdbcTemplate.queryCount);
        }
    }

    @Nested
    @DisplayName("缓存 TTL 行为")
    class CachingTests {

        @Test
        @DisplayName("TTL 内多次调用应只查询数据库一次")
        void caching_withinTtl_shouldQueryOnce() {
            jdbcTemplate.setRows(List.of(
                    row("winter_holiday", "2026-01-15,2026-02-15")
            ));

            holidayUtil.countHolidayDaysBetween(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 31));
            holidayUtil.countHolidayDaysBetween(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 31));
            holidayUtil.countHolidayDaysBetween(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 31));

            assertEquals(1, jdbcTemplate.queryCount);
        }

        @Test
        @DisplayName("首次查询即使无配置也应建立缓存，避免重复查询")
        void caching_emptyResult_shouldStillCache() {
            jdbcTemplate.setRows(List.of());

            holidayUtil.countHolidayDaysBetween(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));
            holidayUtil.countHolidayDaysBetween(LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28));

            assertEquals(1, jdbcTemplate.queryCount);
        }

        @Test
        @DisplayName("缓存建立后，即使数据源后续变更也不会立刻刷新（TTL 未过期）")
        void caching_afterLoad_doesNotRefreshUntilTtlExpiry() {
            // 第一次加载
            jdbcTemplate.setRows(List.of(row("winter_holiday", "2026-01-15,2026-02-15")));
            long first = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 31));
            assertEquals(32L, first);

            // 数据源变更（新增暑假），但 TTL 内不应刷新
            jdbcTemplate.setRows(List.of(
                    row("winter_holiday", "2026-01-15,2026-02-15"),
                    row("summer_holiday", "2026-07-01,2026-07-10")
            ));
            long second = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31));

            // 仍然只看到寒假 32 天，未刷新看到暑假
            assertEquals(32L, second);
            assertEquals(1, jdbcTemplate.queryCount);
        }
    }
}
