package com.library.system.dto;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * PageResult 单元测试
 * <p>
 * PageResult.of 是所有分页接口的统一返回构造器，其页数计算用了
 * (total + size - 1) / size 的向上取整技巧，hasNext/hasPrevious 的边界
 * 容易出现 off-by-one。此前零覆盖。任何回归会让分页前端显示错误的总页数
 * 与上下页状态。
 */
@DisplayName("PageResult 单元测试")
class PageResultTest extends BaseTest {

    @Nested
    @DisplayName("页数计算 (pages)")
    class PagesCalculationTests {

        @Test
        @DisplayName("total=0 时 pages 应为 1 而非 0（避免除零与空状态）")
        void zeroTotal_shouldHaveOnePage() {
            PageResult<String> r = PageResult.of(1, 10, 0, List.of());
            assertEquals(1L, r.getPages());
        }

        @Test
        @DisplayName("恰好整除时页数应为精确商")
        void exactDivision_shouldReturnExactQuotient() {
            PageResult<String> r = PageResult.of(1, 10, 20, List.of("a", "b"));
            assertEquals(2L, r.getPages());
        }

        @Test
        @DisplayName("不能整除时页数应向上取整")
        void partialDivision_shouldCeil() {
            PageResult<String> r = PageResult.of(1, 10, 11, List.of());
            assertEquals(2L, r.getPages());
        }

        @Test
        @DisplayName("size=30 total=100 应为 4 页（验证非 10 进制取整）")
        void nonDecimalSize_shouldCeilCorrectly() {
            PageResult<String> r = PageResult.of(1, 30, 100, List.of());
            assertEquals(4L, r.getPages());
        }
    }

    @Nested
    @DisplayName("hasNext / hasPrevious 边界")
    class HasNextPreviousTests {

        @Test
        @DisplayName("第一页且唯一页时既无上一页也无下一页")
        void singlePage_shouldHaveNeither() {
            PageResult<String> r = PageResult.of(1, 10, 5, List.of());
            assertFalse(r.getHasNext());
            assertFalse(r.getHasPrevious());
        }

        @Test
        @DisplayName("多页中的第一页应有下一页、无上一页")
        void firstPageOfMany_shouldHaveNextOnly() {
            PageResult<String> r = PageResult.of(1, 10, 20, List.of());
            assertTrue(r.getHasNext());
            assertFalse(r.getHasPrevious());
        }

        @Test
        @DisplayName("多页中的最后一页应有上一页、无下一页")
        void lastPageOfMany_shouldHavePreviousOnly() {
            PageResult<String> r = PageResult.of(2, 10, 20, List.of());
            assertFalse(r.getHasNext());
            assertTrue(r.getHasPrevious());
        }

        @Test
        @DisplayName("中间页应同时有上一页和下一页")
        void middlePage_shouldHaveBoth() {
            PageResult<String> r = PageResult.of(3, 30, 100, List.of());
            assertTrue(r.getHasNext());
            assertTrue(r.getHasPrevious());
        }

        @Test
        @DisplayName("current 超出 pages 时不应有下一页（防御越界）")
        void currentBeyondPages_shouldHaveNoNext() {
            PageResult<String> r = PageResult.of(5, 10, 10, List.of());
            assertFalse(r.getHasNext());
            assertTrue(r.getHasPrevious());
        }
    }

    @Test
    @DisplayName("应原样回填 current/size/total/records")
    void shouldPopulateBasicFields() {
        List<String> records = List.of("x", "y");
        PageResult<String> r = PageResult.of(2, 15, 30, records);
        assertEquals(2L, r.getCurrent());
        assertEquals(15L, r.getSize());
        assertEquals(30L, r.getTotal());
        assertSame(records, r.getRecords());
    }
}
