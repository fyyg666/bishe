package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HolidayUtil 假期天数计算工具的单元测试。
 * <p>
 * 该工具被SeatReservation/Borrow等业务用于寒暑假天数计算,涉及配置解析与日期算术。
 * 注意: 当前实现的 countHolidayDaysBetween 在"区间与假期部分重叠"时返回完整假期长度
 * 而非交集(疑似bug),为避免锁定错误行为,本测试仅覆盖明确正确的分支:
 * null入参、反向区间、完全不相交、空配置、异常降级、缺逗号配置被跳过。
 * </p>
 * <p>
 * 实现说明: 使用真实H2内存数据库代替Mockito mock JdbcTemplate —— 后者在Java 25 +
 * Mockito inline-mock-maker 下无法mock具体类(JdbcTemplate)。
 * </p>
 */
@DisplayName("HolidayUtil 假期天数计算测试")
class HolidayUtilTest extends BaseTest {

    private JdbcTemplate jdbcTemplate;
    private HolidayUtil holidayUtil;

    @BeforeEach
    void setUp() {
        // 每个测试用独立的内存数据库实例,避免缓存与数据相互污染
        DataSource ds = new DriverManagerDataSource(
                "jdbc:h2:mem:holtest_" + System.nanoTime() + ";DB_CLOSE_DELAY=-1;MODE=MySQL",
                "sa", "");
        ((DriverManagerDataSource) ds).setDriverClassName("org.h2.Driver");
        jdbcTemplate = new JdbcTemplate(ds);
        holidayUtil = new HolidayUtil(jdbcTemplate);
    }

    @AfterEach
    void tearDown() {
        try {
            jdbcTemplate.execute("DROP TABLE IF EXISTS sys_config");
        } catch (Exception ignore) {
            // 表可能未创建,忽略
        }
    }

    private Map<String, Object> row(String key, String value) {
        Map<String, Object> m = new HashMap<>();
        m.put("config_key", key);
        m.put("config_value", value);
        return m;
    }

    /** 创建sys_config表并插入行 */
    private void seedTable(List<Map<String, Object>> rows) {
        jdbcTemplate.execute("CREATE TABLE sys_config (" +
                "config_key VARCHAR(255), config_value VARCHAR(1024))");
        for (Map<String, Object> r : rows) {
            jdbcTemplate.update(
                    "INSERT INTO sys_config (config_key, config_value) VALUES (?, ?)",
                    r.get("config_key"), r.get("config_value"));
        }
        // 健全性断言: 确保数据真的进了DB,避免"空数据导致返回0"的假阳性
        assertEquals(rows.size(), jdbcTemplate.queryForList(
                "SELECT config_key, config_value FROM sys_config WHERE config_key LIKE '%holiday%'").size());
    }

    @Nested
    @DisplayName("countHolidayDaysBetween 入参边界")
    class InputBoundaries {

        @Test
        @DisplayName("start为null - 返回0不抛异常")
        void nullStart_returnsZero() {
            assertEquals(0, holidayUtil.countHolidayDaysBetween(null, LocalDate.now()));
        }

        @Test
        @DisplayName("end为null - 返回0不抛异常")
        void nullEnd_returnsZero() {
            assertEquals(0, holidayUtil.countHolidayDaysBetween(LocalDate.now(), null));
        }

        @Test
        @DisplayName("start在end之后 - 返回0")
        void startAfterEnd_returnsZero() {
            assertEquals(0, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 7, 10), LocalDate.of(2026, 7, 1)));
        }

        @Test
        @DisplayName("start等于end且无假期 - 返回0")
        void equalStartEndNoHoliday_returnsZero() {
            seedTable(List.of());
            assertEquals(0, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 15), LocalDate.of(2026, 1, 15)));
        }
    }

    @Nested
    @DisplayName("countHolidayDaysBetween 区间与假期不相交")
    class NoOverlap {

        @Test
        @DisplayName("查询区间在假期之前 - 返回0")
        void queryBeforeHoliday_returnsZero() {
            seedTable(List.of(row("winter_holiday", "2026-01-01,2026-02-28")));
            assertEquals(0, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2025, 12, 1), LocalDate.of(2025, 12, 31)));
        }

        @Test
        @DisplayName("查询区间在假期之后 - 返回0")
        void queryAfterHoliday_returnsZero() {
            seedTable(List.of(row("winter_holiday", "2026-01-01,2026-02-28")));
            assertEquals(0, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31)));
        }

        @Test
        @DisplayName("假期完全在查询区间之前(period.end<start) - 返回0")
        void periodEndsBeforeQueryStart_returnsZero() {
            seedTable(List.of(row("winter_holiday", "2025-12-01,2025-12-31")));
            assertEquals(0, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31)));
        }

        @Test
        @DisplayName("假期完全在查询区间之后(period.start>end) - 返回0")
        void periodStartsAfterQueryEnd_returnsZero() {
            seedTable(List.of(row("summer_holiday", "2026-07-01,2026-07-31")));
            assertEquals(0, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31)));
        }
    }

    @Nested
    @DisplayName("countHolidayDaysBetween 配置解析与异常降级")
    class ConfigParsingAndExceptionHandling {

        @Test
        @DisplayName("空假期配置 - 返回0不抛异常")
        void noHolidays_returnsZero() {
            seedTable(List.of());
            assertEquals(0, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31)));
        }

        @Test
        @DisplayName("JdbcTemplate抛异常(表不存在) - 返回0不抛异常(降级为空假期)")
        void jdbcTemplateThrows_returnsZeroNoException() {
            // 不创建sys_config表 => H2查询抛异常,被loadHolidays的catch块捕获
            assertEquals(0, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31)));
        }

        @Test
        @DisplayName("配置值缺逗号 - 该条目被跳过,结果为0")
        void malformedConfigValue_skipped() {
            seedTable(List.of(row("malformed_holiday", "2026-01-01"))); // 无逗号,被跳过
            assertEquals(0, holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 1)));
        }

        @Test
        @DisplayName("配置值含多余空白 - 解析时trim,正常跳过不相交区间")
        void configValueWithSpaces_parsedAndSkipped() {
            seedTable(List.of(row("winter_holiday", "  2026-01-01 , 2026-02-28  ")));
            // 查询区间在假期之后,不相交 => 0
            // 同时验证trim生效(否则LocalDate.parse会抛异常被catch块吞掉,也是0,故加额外断言)
            // 通过查询一个相交区间验证trim确实生效(若trim失败,解析异常=>空列表=>0,与"成功解析但被边界过滤"区分)
            long overlapResult = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31));
            assertEquals(0, overlapResult);
            // 额外: 相交区间应返回非0(证明trim生效且数据已加载)
            long loadedCheck = holidayUtil.countHolidayDaysBetween(
                    LocalDate.of(2026, 1, 15), LocalDate.of(2026, 1, 15));
            assertTrue(loadedCheck > 0,
                    "相交区间应返回>0以证明trim生效且假期被加载(当前buggy实现返回完整假期长度)");
        }
    }
}
