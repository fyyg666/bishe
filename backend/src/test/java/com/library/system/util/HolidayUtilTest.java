package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * HolidayUtil 单元测试
 * <p>
 * 该工具从 sys_config 动态读取寒暑假配置，并计算借阅区间内落在假期内的天数，
 * 用于借阅到期日的假期剔除。错误的假期计算会导致读者被多算逾期天数（损害读者权益）
 * 或漏算逾期（损害馆藏管理），属于借阅业务关键路径。该类还包含 1 小时 TTL 缓存，
 * 缓存失效/加载异常路径同样需要覆盖。
 * </p>
 * <p>
 * 注：JdbcTemplate 为 Spring 具体类，在 JDK25 上无法被 Mockito inline mock 代理，
 * 故此处使用真实 H2 内存数据库驱动 JdbcTemplate，覆盖 SQL 查询 + 配置解析 + 天数计算
 * 的完整链路，测试更贴近真实行为。
 * </p>
 */
@DisplayName("HolidayUtil 假期计算工具测试")
class HolidayUtilTest extends BaseTest {

    private JdbcTemplate jdbcTemplate;
    private SingleConnectionDataSource dataSource;
    private HolidayUtil holidayUtil;

    @BeforeEach
    void setUp() {
        dataSource = new SingleConnectionDataSource("jdbc:h2:mem:holiday-test;MODE=MYSQL;DB_CLOSE_DELAY=-1", "sa", "", true);
        jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS sys_config (config_key VARCHAR(255), config_value VARCHAR(1000))");
        // 清空表，确保每个测试数据隔离（H2 内存库跨测试共享）
        jdbcTemplate.execute("DELETE FROM sys_config");
        holidayUtil = new HolidayUtil(jdbcTemplate);
    }

    private void insertHoliday(String key, String start, String end) {
        jdbcTemplate.update("INSERT INTO sys_config (config_key, config_value) VALUES (?, ?)",
                key, start + "," + end);
    }

    @Nested
    @DisplayName("边界条件与空输入")
    class EdgeCaseTests {

        @Test
        @DisplayName("start为null - 返回0，避免NPE")
        void countHolidayDaysBetween_nullStart_shouldReturnZero() {
            assertEquals(0, holidayUtil.countHolidayDaysBetween(null, LocalDate.of(2026, 1, 31)));
        }

        @Test
        @DisplayName("end为null - 返回0，避免NPE")
        void countHolidayDaysBetween_nullEnd_shouldReturnZero() {
            assertEquals(0, holidayUtil.countHolidayDaysBetween(LocalDate.of(2026, 1, 1), null));
        }

        @Test
        @DisplayName("start晚于end - 返回0，避免负数天数")
        void countHolidayDaysBetween_invertedRange_shouldReturnZero() {
            assertEquals(0, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 2, 1), LocalDate.of(2026, 1, 1)));
        }

        @Test
        @DisplayName("无假期配置 - 返回0")
        void countHolidayDaysBetween_noHolidays_shouldReturnZero() {
            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

            assertEquals(0, days);
        }

        @Test
        @DisplayName("DB查询抛异常 - 容错返回0，不向上抛出（保证借阅主流程不被假期加载阻断）")
        void countHolidayDaysBetween_dbError_shouldReturnZero() {
            // 删除表使查询抛异常，验证 loadHolidays 的 try-catch 容错
            jdbcTemplate.execute("DROP TABLE sys_config");

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

            assertEquals(0, days);
        }
    }

    @Nested
    @DisplayName("假期天数计算")
    class CalculationTests {

        @Test
        @DisplayName("查询区间完全包含假期 - 应计入完整假期天数")
        void countHolidayDaysBetween_rangeContainsHoliday_shouldCountFullPeriod() {
            // 寒假 2026-01-10 ~ 2026-02-20，共 42 天
            insertHoliday("winter_holiday", "2026-01-10", "2026-02-20");

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 31));

            assertEquals(42, days);
        }

        @Test
        @DisplayName("假期完全在查询区间之外 - 返回0")
        void countHolidayDaysBetween_holidayOutsideRange_shouldReturnZero() {
            insertHoliday("winter_holiday", "2026-01-10", "2026-02-20");

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31));

            assertEquals(0, days);
        }

        @Test
        @DisplayName("多个假期配置 - 应累加所有落在区间内的假期天数")
        void countHolidayDaysBetween_multipleHolidays_shouldSumAll() {
            // 寒假 2026-01-10 ~ 2026-02-20 (42天) + 暑假 2026-07-01 ~ 2026-08-31 (62天)
            insertHoliday("winter_holiday", "2026-01-10", "2026-02-20");
            insertHoliday("summer_holiday", "2026-07-01", "2026-08-31");

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31));

            assertEquals(42 + 62, days);
        }

        @Test
        @DisplayName("配置值不含逗号(格式非法) - 跳过该条目，不影响其他合法配置")
        void countHolidayDaysBetween_malformedConfig_shouldSkipEntry() {
            jdbcTemplate.update("INSERT INTO sys_config (config_key, config_value) VALUES (?, ?)",
                    "broken_holiday", "not-a-date-range"); // 无逗号，无法解析
            insertHoliday("winter_holiday", "2026-01-10", "2026-02-20");

            long days = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 31));

            // 仅合法的寒假被计入
            assertEquals(42, days);
        }
    }
}
