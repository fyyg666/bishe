package com.library.system.service;

import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.EasyExcelFactory;
import com.alibaba.excel.read.builder.ExcelReaderBuilder;
import com.alibaba.excel.read.builder.ExcelReaderSheetBuilder;
import com.library.system.base.BaseTest;
import com.library.system.config.BloomFilterConfig;
import com.library.system.dto.BookImportDTO;
import com.library.system.dto.ImportResultDTO;
import com.library.system.entity.Book;
import com.library.system.entity.BookCategory;
import com.library.system.mapper.BookCategoryMapper;
import com.library.system.mapper.BookMapper;
import com.library.system.service.impl.BookServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.dao.DataAccessException;

import java.io.InputStream;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * BookServiceImpl.importBooks 单元测试
 *
 * 覆盖 2026-06-01 修复的两个 Medium 缺陷：
 * 1. importBooks 使用批量插入（每100条一批）替代逐条插入
 * 2. DataAccessException 异常信息脱敏，不再直接返回 e.getMessage() 给前端
 *
 * 这两个修复涉及数据导入的关键路径，回归会导致性能退化或数据库内部信息泄露。
 */
@DisplayName("BookServiceImpl.importBooks 单元测试")
class BookImportServiceTest extends BaseTest {

    private BookMapper bookMapper;
    private BookCategoryMapper bookCategoryMapper;
    private BloomFilterConfig bloomFilterConfig;
    private BookServiceImpl bookService;
    private BookServiceImpl spyService;
    private InputStream mockInputStream;

    private MockedStatic<EasyExcelFactory> easyExcelMock;

    @BeforeEach
    void setUp() {
        bookMapper = mock(BookMapper.class);
        bookCategoryMapper = mock(BookCategoryMapper.class);
        bloomFilterConfig = mock(BloomFilterConfig.class);
        mockInputStream = mock(InputStream.class);

        bookService = new BookServiceImpl(bookMapper, bookCategoryMapper, bloomFilterConfig);
        // 使用 spy 以便 stub 继承自 ServiceImpl 的 saveBatch 方法
        spyService = spy(bookService);
        // saveBatch 在纯单元测试环境无法执行真实 SQL，stub 为返回 true（saveBatch 返回 boolean）
        doReturn(true).when(spyService).saveBatch(anyList());

        // 默认：ISBN 不存在
        lenient().when(bookMapper.selectByIsbn(anyString())).thenReturn(null);
        // 默认：无分类
        lenient().when(bookCategoryMapper.selectList(any())).thenReturn(Collections.emptyList());
        // 默认：布隆过滤器不拦截
        lenient().when(bloomFilterConfig.mightContainBook(anyString())).thenReturn(true);
    }

    @AfterEach
    void tearDown() {
        if (easyExcelMock != null) {
            easyExcelMock.close();
            easyExcelMock = null;
        }
    }

    /**
     * 设置 EasyExcel.read 静态调用链，返回指定的 DTO 列表
     * 使用共享的 mockInputStream 避免 MockedStatic.when 与 ArgumentMatchers 的兼容性问题
     * 注意：read() 方法定义在 EasyExcelFactory 中（EasyExcel 继承），需 mock EasyExcelFactory
     */
    @SuppressWarnings("unchecked")
    private void mockEasyExcelRead(List<BookImportDTO> data) {
        easyExcelMock = Mockito.mockStatic(EasyExcelFactory.class);
        ExcelReaderBuilder readerBuilder = mock(ExcelReaderBuilder.class);
        ExcelReaderSheetBuilder sheetBuilder = mock(ExcelReaderSheetBuilder.class);

        easyExcelMock.when(() -> EasyExcel.read(mockInputStream)).thenReturn(readerBuilder);
        doReturn(readerBuilder).when(readerBuilder).head(BookImportDTO.class);
        doReturn(sheetBuilder).when(readerBuilder).sheet();
        doReturn(data).when(sheetBuilder).doReadSync();
    }

    private BookImportDTO buildDto(String title, String isbn) {
        return BookImportDTO.builder()
                .title(title)
                .author("作者")
                .isbn(isbn)
                .publisher("出版社")
                .price(new BigDecimal("50.00"))
                .totalCount(5)
                .build();
    }

    @Nested
    @DisplayName("批量插入行为验证")
    class BatchInsertTests {

        @Test
        @DisplayName("少于100条有效记录 - 应在循环结束后一次性批量插入剩余记录")
        void shouldFlushRemainingRecordsAfterLoop() {
            mockEasyExcelRead(Arrays.asList(
                    buildDto("书1", "isbn-1"),
                    buildDto("书2", "isbn-2"),
                    buildDto("书3", "isbn-3")));

            ImportResultDTO result = spyService.importBooks(mockInputStream);

            assertEquals(3, result.getTotalCount());
            assertEquals(3, result.getSuccessCount());
            assertEquals(0, result.getFailCount());
            // 少于100条，循环内不触发 flushBatchInsert，仅在循环后触发一次
            verify(spyService, Mockito.times(1)).saveBatch(anyList());
            // 布隆过滤器应为每本书更新
            verify(bloomFilterConfig, Mockito.times(3)).addBook(anyString());
        }

        @Test
        @DisplayName("有效记录 - 应将所有 Book 对象传入同一次 saveBatch 调用")
        void shouldPassAllBooksToSingleSaveBatchCall() {
            mockEasyExcelRead(Arrays.asList(
                    buildDto("书A", "isbn-a"),
                    buildDto("书B", "isbn-b")));

            spyService.importBooks(mockInputStream);

            // 捕获 saveBatch 参数并验证包含所有书
            org.mockito.ArgumentCaptor<List<Book>> captor =
                    org.mockito.ArgumentCaptor.forClass(List.class);
            verify(spyService).saveBatch(captor.capture());
            List<Book> batch = captor.getValue();
            assertEquals(2, batch.size());
            assertEquals("书A", batch.get(0).getTitle());
            assertEquals("书B", batch.get(1).getTitle());
        }
    }

    @Nested
    @DisplayName("异常脱敏验证")
    class ExceptionDesensitizationTests {

        @Test
        @DisplayName("DataAccessException - 错误信息应为脱敏提示，不应包含原始异常消息")
        void dataAccessException_shouldReturnSanitizedMessage() {
            mockEasyExcelRead(Collections.singletonList(
                    buildDto("有效书名", "isbn-exists")));
            // 模拟 isIsbnExists 内部调用抛出 DataAccessException
            DataAccessException dbError = new DataAccessException(
                    "SQL syntax error near 'DROP TABLE users'; connection refused") {};
            when(bookMapper.selectByIsbn("isbn-exists")).thenThrow(dbError);

            ImportResultDTO result = spyService.importBooks(mockInputStream);

            assertEquals(0, result.getSuccessCount());
            assertEquals(1, result.getFailCount());
            assertEquals(1, result.getErrors().size());
            String errorMsg = result.getErrors().get(0);
            // FIXED: 修复后应返回脱敏提示
            assertTrue(errorMsg.contains("数据格式异常"),
                    "DataAccessException 应返回脱敏提示，实际: " + errorMsg);
            // 关键回归断言：不应包含原始 SQL 错误信息
            assertFalse(errorMsg.contains("DROP TABLE"),
                    "错误信息不应泄露数据库内部 SQL 语句");
            assertFalse(errorMsg.contains("SQL syntax error"),
                    "错误信息不应泄露原始异常消息");
            assertFalse(errorMsg.contains("connection refused"),
                    "错误信息不应泄露数据库连接信息");
        }

        @Test
        @DisplayName("DataAccessException - saveBatch 失败时也应脱敏")
        void saveBatchFailure_shouldReturnSanitizedMessage() {
            mockEasyExcelRead(Collections.singletonList(buildDto("书名", null)));
            // 模拟 saveBatch 抛出 DataAccessException
            DataAccessException dbError = new DataAccessException(
                    "Duplicate entry 'xxx' for key 'uk_isbn'") {};
            doThrow(dbError).when(spyService).saveBatch(anyList());

            ImportResultDTO result = spyService.importBooks(mockInputStream);

            assertEquals(1, result.getFailCount());
            String errorMsg = result.getErrors().get(0);
            assertTrue(errorMsg.contains("数据格式异常"),
                    "saveBatch 的 DataAccessException 也应脱敏");
            assertFalse(errorMsg.contains("Duplicate entry"),
                    "不应泄露数据库约束名/键名信息");
        }
    }

    @Nested
    @DisplayName("数据验证行为")
    class ValidationTests {

        @Test
        @DisplayName("书名为空 - 应跳过该行并记录错误")
        void emptyTitle_shouldSkipAndRecordError() {
            mockEasyExcelRead(Arrays.asList(
                    buildDto("", "isbn-1"),    // 空标题
                    buildDto(null, "isbn-2"),  // null 标题
                    buildDto("  ", "isbn-3"),  // 纯空格标题
                    buildDto("有效书", "isbn-4")));

            ImportResultDTO result = spyService.importBooks(mockInputStream);

            assertEquals(4, result.getTotalCount());
            assertEquals(1, result.getSuccessCount());
            assertEquals(3, result.getFailCount());
            assertEquals(3, result.getErrors().size());
            // 三个无效行都应记录"书名不能为空"
            for (String err : result.getErrors()) {
                assertTrue(err.contains("书名不能为空"),
                        "空书名应记录错误，实际: " + err);
            }
            // 只有1条有效记录被插入
            verify(spyService, Mockito.times(1)).saveBatch(anyList());
        }

        @Test
        @DisplayName("ISBN已存在 - 应跳过该行并记录含ISBN的错误")
        void duplicateIsbn_shouldSkipAndRecordError() {
            mockEasyExcelRead(Collections.singletonList(
                    buildDto("新书", "duplicate-isbn")));
            // 模拟 ISBN 已存在
            when(bookMapper.selectByIsbn("duplicate-isbn"))
                    .thenReturn(new Book());

            ImportResultDTO result = spyService.importBooks(mockInputStream);

            assertEquals(0, result.getSuccessCount());
            assertEquals(1, result.getFailCount());
            assertTrue(result.getErrors().get(0).contains("duplicate-isbn"),
                    "ISBN 重复错误应包含具体 ISBN 值");
            verify(spyService, never()).saveBatch(anyList());
        }
    }
}
