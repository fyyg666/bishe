package com.library.system.service;

import com.alibaba.excel.EasyExcel;
import com.library.system.base.BaseTest;
import com.library.system.config.BloomFilterConfig;
import com.library.system.dto.BookImportDTO;
import com.library.system.dto.ImportResultDTO;
import com.library.system.entity.Book;
import com.library.system.mapper.BookCategoryMapper;
import com.library.system.mapper.BookMapper;
import com.library.system.service.impl.BookServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.springframework.dao.DataAccessException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * BookServiceImpl.importBooks 单元测试
 *
 * 覆盖近期两项修复：
 *   1. PERF-MEDIUM: 批量插入优化（每 100 条一批，替代逐条 INSERT）
 *   2. SEC-MEDIUM:  DataAccessException 异常脱敏（不得将 e.getMessage() 暴露给前端）
 *
 * importBooks 解析 Excel 输入并执行批量入库，下游使用广泛（图书采编流程），
 * 涉及数据验证与异常处理，是回归测试安全网的重点区域。
 */
@DisplayName("BookService.importBooks 单元测试 — PERF/SEC 修复覆盖")
class BookImportServiceTest extends BaseTest {

    @Mock private BookMapper bookMapper;
    @Mock private BookCategoryMapper bookCategoryMapper;
    @Mock private BloomFilterConfig bloomFilterConfig;

    private BookServiceImpl bookService;

    @BeforeEach
    void setUp() {
        // 使用 spy 以便 stub 继承自 ServiceImpl 的 saveBatch，避免触碰真实 SqlSession
        bookService = spy(new BookServiceImpl(bookMapper, bookCategoryMapper, bloomFilterConfig));

        // 分类查询返回空列表（不影响导入主流程）
        when(bookCategoryMapper.selectList(any())).thenReturn(Collections.emptyList());
        // ISBN 不重复的默认桩（lenient，因为部分用例不会触发）
        lenient().when(bookMapper.selectByIsbn(any())).thenReturn(null);
        // saveBatch 默认成功（lenient，空输入用例不会触发）
        lenient().doReturn(true).when(bookService).saveBatch(anyList());
    }

    /** 生成包含给定 DTO 的 Excel 字节流 */
    private InputStream buildExcel(List<BookImportDTO> rows) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        EasyExcel.write(out).sheet().doWrite(rows);
        return new ByteArrayInputStream(out.toByteArray());
    }

    private BookImportDTO dto(String title, String isbn) {
        return BookImportDTO.builder().title(title).isbn(isbn).author("作者").build();
    }

    @Nested
    @DisplayName("导入基础用例")
    class BasicTests {

        @Test
        @DisplayName("空输入 - 计数为 0 且不触发批量插入")
        void importBooks_emptyInput_shouldReturnZeroCounts() {
            ImportResultDTO result = bookService.importBooks(buildExcel(Collections.emptyList()));

            assertEquals(0, result.getTotalCount());
            assertEquals(0, result.getSuccessCount());
            assertEquals(0, result.getFailCount());
            assertTrue(result.getErrors().isEmpty());
            verify(bookService, never()).saveBatch(anyList());
        }

        @Test
        @DisplayName("单条有效记录 - 成功计数为 1，触发一次批量插入")
        void importBooks_singleValidRow_shouldSucceed() {
            ImportResultDTO result = bookService.importBooks(buildExcel(List.of(
                    dto("测试书", "978-1")
            )));

            assertEquals(1, result.getTotalCount());
            assertEquals(1, result.getSuccessCount());
            assertEquals(0, result.getFailCount());
            verify(bookService).saveBatch(argThat(list -> list.size() == 1));
            // FIXED: P2-009 新增图书应同步加入布隆过滤器
            verify(bloomFilterConfig).addBook(anyString());
        }
    }

    @Nested
    @DisplayName("批量插入边界 — PERF-MEDIUM 修复覆盖")
    class BatchBoundaryTests {

        @Test
        @DisplayName("100 条记录 - 应触发一次批量插入（正好满一批）")
        void importBooks_exactly100Rows_shouldBatchOnce() {
            List<BookImportDTO> rows = new ArrayList<>();
            for (int i = 0; i < 100; i++) {
                rows.add(dto("书" + i, "isbn-" + i));
            }

            ImportResultDTO result = bookService.importBooks(buildExcel(rows));

            assertEquals(100, result.getTotalCount());
            assertEquals(100, result.getSuccessCount());
            assertEquals(0, result.getFailCount());
            // 100 条正好在循环内触发一次 flushBatchInsert，循环结束后 batchBooks 已清空
            verify(bookService, times(1)).saveBatch(anyList());
            verify(bloomFilterConfig, times(100)).addBook(anyString());
        }

        @Test
        @DisplayName("101 条记录 - 应触发两次批量插入（100 + 1）")
        void importBooks_101Rows_shouldBatchTwice() {
            List<BookImportDTO> rows = new ArrayList<>();
            for (int i = 0; i < 101; i++) {
                rows.add(dto("书" + i, "isbn-" + i));
            }

            ImportResultDTO result = bookService.importBooks(buildExcel(rows));

            assertEquals(101, result.getSuccessCount());
            // 第一次 100 条（循环内），第二次 1 条（循环后剩余）
            verify(bookService, times(2)).saveBatch(anyList());
        }

        @Test
        @DisplayName("50 条记录 - 应在循环后触发一次批量插入（不足一批）")
        void importBooks_50Rows_shouldBatchOnceAtEnd() {
            List<BookImportDTO> rows = new ArrayList<>();
            for (int i = 0; i < 50; i++) {
                rows.add(dto("书" + i, "isbn-" + i));
            }

            ImportResultDTO result = bookService.importBooks(buildExcel(rows));

            assertEquals(50, result.getSuccessCount());
            verify(bookService, times(1)).saveBatch(argThat(list -> list.size() == 50));
        }
    }

    @Nested
    @DisplayName("行级校验 — 反向路径")
    class RowValidationTests {

        @Test
        @DisplayName("书名为空 - 失败计数+1，错误消息包含行号")
        void importBooks_emptyTitle_shouldFailWithRowNumber() {
            ImportResultDTO result = bookService.importBooks(buildExcel(List.of(
                    dto("", "978-1")
            )));

            assertEquals(0, result.getSuccessCount());
            assertEquals(1, result.getFailCount());
            // 行号从 2 开始（Excel 第 1 行是表头）
            assertTrue(result.getErrors().stream().anyMatch(e -> e.contains("第2行") && e.contains("书名不能为空")));
            verify(bookService, never()).saveBatch(anyList());
        }

        @Test
        @DisplayName("ISBN 重复 - 失败计数+1，错误消息包含 ISBN")
        void importBooks_duplicateIsbn_shouldFailWithIsbn() {
            when(bookMapper.selectByIsbn("978-dup")).thenReturn(new Book());

            ImportResultDTO result = bookService.importBooks(buildExcel(List.of(
                    dto("好书", "978-dup")
            )));

            assertEquals(1, result.getFailCount());
            assertTrue(result.getErrors().stream().anyMatch(e -> e.contains("978-dup") && e.contains("已存在")));
            verify(bookService, never()).saveBatch(anyList());
        }

        @Test
        @DisplayName("混合输入 - 有效行入库，无效行计入失败，互不干扰")
        void importBooks_mixedRows_shouldProcessIndependently() {
            when(bookMapper.selectByIsbn("978-dup")).thenReturn(new Book());

            ImportResultDTO result = bookService.importBooks(buildExcel(List.of(
                    dto("有效书1", "978-ok1"),
                    dto("", "978-empty"),       // 空书名
                    dto("有效书2", "978-ok2"),
                    dto("重复书", "978-dup")    // ISBN 重复
            )));

            assertEquals(4, result.getTotalCount());
            assertEquals(2, result.getSuccessCount());
            assertEquals(2, result.getFailCount());
            verify(bookService).saveBatch(argThat(list -> list.size() == 2));
        }
    }

    @Nested
    @DisplayName("异常脱敏 — SEC-MEDIUM 修复覆盖")
    class ExceptionSanitizationTests {

        @Test
        @DisplayName("DB 异常 - 错误消息不得包含原始 DB 内部信息")
        void importBooks_dataAccessException_shouldSanitizeMessage() {
            // 模拟底层抛出包含敏感信息的 DataAccessException
            when(bookMapper.selectByIsbn("978-boom"))
                    .thenThrow(new DataAccessException("SELECT * FROM books WHERE internal_col=secret; CONNECTION LOST") {});

            ImportResultDTO result = bookService.importBooks(buildExcel(List.of(
                    dto("书", "978-boom")
            )));

            assertEquals(1, result.getFailCount());
            assertEquals(0, result.getSuccessCount());
            String errorMsg = result.getErrors().get(0);
            // 关键脱敏断言：面向用户的错误消息应使用友好提示
            assertTrue(errorMsg.contains("数据格式异常"),
                    "错误消息应使用脱敏提示，实际: " + errorMsg);
            // 不得泄露原始 DB 异常信息
            assertFalse(errorMsg.contains("SELECT"), "错误消息不得包含 SQL 语句");
            assertFalse(errorMsg.contains("internal_col"), "错误消息不得包含内部列名");
            assertFalse(errorMsg.contains("CONNECTION LOST"), "错误消息不得包含连接信息");
            // 行号仍应保留以便定位
            assertTrue(errorMsg.contains("第2行"));
        }
    }
}
