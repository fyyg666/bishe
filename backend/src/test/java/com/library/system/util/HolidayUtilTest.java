package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * 寒暑假日期计算工具测试
 * <p>
 * 该工具由借阅逾期计算逻辑调用，用于排除假期天数。null/反序/无配置等边界
 * 直接影响逾期罚款的准确性，需锁定为确定行为。
 */
@DisplayName("HolidayUtil 假期计算边界测试")
class HolidayUtilTest extends BaseTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    private HolidayUtil holidayUtil;

    @BeforeEach
    void setUp() {
        holidayUtil = new HolidayUtil(jdbcTemplate);
    }

    @Test
    @DisplayName("start为null应直接返回0且不访问数据库")
    void countHolidayDaysBetween_nullStart_shouldReturnZeroWithoutDb() {
        assertEquals(0, holidayUtil.countHolidayDaysBetween(null, LocalDate.of(2026, 1, 15)));

        verifyNoInteractions(jdbcTemplate);
    }

    @Test
    @DisplayName("end为null应直接返回0且不访问数据库")
    void countHolidayDaysBetween_nullEnd_shouldReturnZeroWithoutDb() {
        assertEquals(0, holidayUtil.countHolidayDaysBetween(LocalDate.of(2026, 1, 1), null));

        verifyNoInteractions(jdbcTemplate);
    }

    @Test
    @DisplayName("start晚于end应直接返回0且不访问数据库")
    void countHolidayDaysBetween_startAfterEnd_shouldReturnZeroWithoutDb() {
        assertEquals(0, holidayUtil.countHolidayDaysBetween(
                LocalDate.of(2026, 2, 1), LocalDate.of(2026, 1, 1)));

        verifyNoInteractions(jdbcTemplate);
    }

    @Test
    @DisplayName("无假期配置时区间内假期天数应为0")
    void countHolidayDaysBetween_emptyHolidays_shouldReturnZero() {
        when(jdbcTemplate.queryForList(anyString())).thenReturn(List.of());

        long days = holidayUtil.countHolidayDaysBetween(
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

        assertEquals(0, days);
        verify(jdbcTemplate, times(1)).queryForList(anyString());
    }
}
