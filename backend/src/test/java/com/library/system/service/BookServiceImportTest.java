package com.library.system.service;

import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.read.builder.ExcelReaderBuilder;
import com.alibaba.excel.read.builder.ReadSheetBuilder;
import com.library.system.base.BaseTest;
import com.library.system.config.BloomFilterConfig;
import com.library.system.dto.BookImportDTO;
import com.library.system.dto.ImportResultDTO;
import com.library.system.entity.Book;
import com.library.system.entity.BookCategory;
import com.library.system.mapper.BookCategoryMapper;
import com.library.system.mapper.BookMapper;
import com.library.system.service.impl.BookServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * BookServiceImpl.importBooks 单元测试
 *
 * <p>覆盖重点（来源于 2026-06-01 全面缺陷修复批次3 Medium 修复）：</p>
 * <ul>
 *   <li>FIXED: PERF-MEDIUM 批量插入优化 — 每 100 条一批调用 saveBatch，
 *       原代码逐条 insert 性能差。</li>
 *   <li>FIXED: SEC-MEDIUM 异常脱敏 — DataAccessException 不再透传 e.getMessage()
 *       给前端，改为友好提示 "数据格式异常，请检查"，避免暴露数据库内部信息。</li>
 *   <li>数据校验：空书名、ISBN 重复等边界条件。</li>
 * </ul>
 *
 * <p>测试策略：</p>
 * <ul>
 *   <li>使用 {@link MockedStatic} 桩定 EasyExcel.read 静态调用链，避免依赖真实 Excel 文件。</li>
 *   <li>使用 spy(bookService) 桩定继承自 ServiceImpl 的 saveBatch 方法，避免依赖 SqlSession。</li>
 * </ul>
 */
@DisplayName("BookServiceImpl.importBooks 单元测试")
class BookServiceImportTest extends BaseTest {

    private BookMapper bookMapper;
    private BookCategoryMapper bookCategoryMapper;
    private BloomFilterConfig bloomFilterConfig;
    private BookServiceImpl bookService;

    @BeforeEach
    void setUp() {
        bookMapper = mock(BookMapper.class);
        bookCategoryMapper = mock(BookCategoryMapper.class);
        bloomFilterConfig = mock(BloomFilterConfig.class);
        // 使用 spy 以便桩定继承自 ServiceImpl 的 saveBatch 方法
        bookService = spy(new BookServiceImpl(bookMapper, bookCategoryMapper, bloomFilterConfig));
        doNothing().when(bookService).saveBatch(anyList());
        // 默认分类列表为空
        lenient().when(bookCategoryMapper.selectList(any())).thenReturn(Collections.emptyList());
        // 默认 ISBN 不重复
        lenient().when(bookMapper.selectByIsbn(anyString())).thenReturn(null);
    }

    private InputStream emptyInputStream() {
        return new ByteArrayInputStream(new byte[0]);
    }

    private BookImportDTO buildDto(String title, String isbn) {
        BookImportDTO dto = new BookImportDTO();
        dto.setTitle(title);
        dto.setIsbn(isbn);
        dto.setAuthor("作者");
        dto.setPublisher("出版社");
        dto.setPrice(new BigDecimal("59.00"));
        dto.setTotalCount(5);
        return dto;
    }

    @Nested
    @DisplayName("批量插入用例 (PERF-MEDIUM: 每 100 条一批)")
    class BatchInsertTests {

        @Test
        @DisplayName("导入 150 条有效数据应分两批调用 saveBatch (100+50)")
        void importBooks_150Records_shouldBatchInTwoCalls() {
            List<BookImportDTO> dataList = new ArrayList<>();
            for (int i = 0; i < 150; i++) {
                dataList.add(buildDto("图书" + i, "978-7-111-" + String.format("%05d", i)));
            }

            try (MockedStatic<EasyExcel> mocked = mockStatic(EasyExcel.class)) {
                ExcelReaderBuilder readerBuilder = mock(ExcelReaderBuilder.class);
                ReadSheetBuilder sheetBuilder = mock(ReadSheetBuilder.class);
                mocked.when(() -> EasyExcel.read(any(InputStream.class))).thenReturn(readerBuilder);
                when(readerBuilder.head(BookImportDTO.class)).thenReturn(readerBuilder);
                when(readerBuilder.sheet()).thenReturn(sheetBuilder);
                when(sheetBuilder.doReadSync()).thenReturn(dataList);

                ImportResultDTO result = bookService.importBooks(emptyInputStream());

                assertEquals(150, result.getTotalCount());
                assertEquals(150, result.getSuccessCount());
                assertEquals(0, result.getFailCount());
                // 关键断言：150 条数据应分两批 (100+50) 调用 saveBatch
                verify(bookService, times(2)).saveBatch(anyList());
                // 每条记录都应加入布隆过滤器
                verify(bloomFilterConfig, times(150)).addBook(anyString());
            }
        }

        @Test
        @DisplayName("导入 100 条有效数据应只调用一次 saveBatch（边界）")
        void importBooks_exactly100Records_shouldCallSaveBatchOnce() {
            List<BookImportDTO> dataList = new ArrayList<>();
            for (int i = 0; i < 100; i++) {
                dataList.add(buildDto("图书" + i, "978-7-111-" + String.format("%05d", i)));
            }

            try (MockedStatic<EasyExcel> mocked = mockStatic(EasyExcel.class)) {
                ExcelReaderBuilder readerBuilder = mock(ExcelReaderBuilder.class);
                ReadSheetBuilder sheetBuilder = mock(ReadSheetBuilder.class);
                mocked.when(() -> EasyExcel.read(any(InputStream.class))).thenReturn(readerBuilder);
                when(readerBuilder.head(BookImportDTO.class)).thenReturn(readerBuilder);
                when(readerBuilder.sheet()).thenReturn(sheetBuilder);
                when(sheetBuilder.doReadSync()).thenReturn(dataList);

                ImportResultDTO result = bookService.importBooks(emptyInputStream());

                assertEquals(100, result.getSuccessCount());
                // 100 条正好一批
                verify(bookService, times(1)).saveBatch(anyList());
            }
        }

        @Test
        @DisplayName("导入少于 100 条有效数据应在循环结束后调用一次 saveBatch")
        void importBooks_lessThan100Records_shouldCallSaveBatchOnceAtEnd() {
            List<BookImportDTO> dataList = new ArrayList<>();
            for (int i = 0; i < 30; i++) {
                dataList.add(buildDto("图书" + i, "978-7-111-" + String.format("%05d", i)));
            }

            try (MockedStatic<EasyExcel> mocked = mockStatic(EasyExcel.class)) {
                ExcelReaderBuilder readerBuilder = mock(ExcelReaderBuilder.class);
                ReadSheetBuilder sheetBuilder = mock(ReadSheetBuilder.class);
                mocked.when(() -> EasyExcel.read(any(InputStream.class))).thenReturn(readerBuilder);
                when(readerBuilder.head(BookImportDTO.class)).thenReturn(readerBuilder);
                when(readerBuilder.sheet()).thenReturn(sheetBuilder);
                when(sheetBuilder.doReadSync()).thenReturn(dataList);

                ImportResultDTO result = bookService.importBooks(emptyInputStream());

                assertEquals(30, result.getSuccessCount());
                verify(bookService, times(1)).saveBatch(anyList());
            }
        }
    }

    @Nested
    @DisplayName("异常脱敏用例 (SEC-MEDIUM: 不暴露 e.getMessage())")
    class ExceptionDesensitizationTests {

        /**
         * 关键回归用例 — 验证 SEC-MEDIUM 修复：DataAccessException 不应将 e.getMessage()
         * 透传给前端。原代码 `result.getErrors().add("第X行: " + e.getMessage())` 会暴露
         * 数据库表名、字段名等内部信息，攻击者可借此推断数据库结构。
         */
        @Test
        @DisplayName("DataAccessException 应脱敏为 '数据格式异常，请检查'，不暴露内部信息")
        void importBooks_whenDataAccessException_shouldDesensitizeMessage() {
            List<BookImportDTO> dataList = new ArrayList<>();
            dataList.add(buildDto("图书1", "978-7-111-00001"));

            // 模拟 selectByIsbn 抛出 DataAccessException，message 含敏感内部信息
            DataAccessException sensitiveException = new DataAccessResourceFailureException(
                    "ERROR: duplicate key value violates unique constraint 'book_isbn_idx' "
                            + "Detail: Key (isbn)=(978-7-111-00001) already exists in table 'book'.");

            try (MockedStatic<EasyExcel> mocked = mockStatic(EasyExcel.class)) {
                ExcelReaderBuilder readerBuilder = mock(ExcelReaderBuilder.class);
                ReadSheetBuilder sheetBuilder = mock(ReadSheetBuilder.class);
                mocked.when(() -> EasyExcel.read(any(InputStream.class))).thenReturn(readerBuilder);
                when(readerBuilder.head(BookImportDTO.class)).thenReturn(readerBuilder);
                when(readerBuilder.sheet()).thenReturn(sheetBuilder);
                when(sheetBuilder.doReadSync()).thenReturn(dataList);
                when(bookMapper.selectByIsbn("978-7-111-00001")).thenThrow(sensitiveException);

                ImportResultDTO result = bookService.importBooks(emptyInputStream());

                assertEquals(0, result.getSuccessCount());
                assertEquals(1, result.getFailCount());
                assertEquals(1, result.getErrors().size());

                String errorMsg = result.getErrors().get(0);
                // 关键断言1：错误消息必须是脱敏后的友好提示
                assertTrue(errorMsg.contains("数据格式异常"),
                        "DataAccessException 必须脱敏为 '数据格式异常'，实际: " + errorMsg);
                // 关键断言2：错误消息绝不能包含原始异常的内部信息
                assertFalse(errorMsg.contains("duplicate key"),
                        "错误消息不应暴露数据库约束名，实际: " + errorMsg);
                assertFalse(errorMsg.contains("book_isbn_idx"),
                        "错误消息不应暴露索引名，实际: " + errorMsg);
                assertFalse(errorMsg.contains("already exists in table"),
                        "错误消息不应暴露表名，实际: " + errorMsg);
            }
        }

        @Test
        @DisplayName("DataAccessException 错误消息应包含行号便于定位")
        void importBooks_whenDataAccessException_shouldIncludeRowNumber() {
            List<BookImportDTO> dataList = new ArrayList<>();
            // 第一行数据正常
            dataList.add(buildDto("图书1", "978-7-111-00001"));
            // 第二行数据触发异常
            dataList.add(buildDto("图书2", "978-7-111-00002"));

            when(bookMapper.selectByIsbn("978-7-111-00002"))
                    .thenThrow(new DataAccessResourceFailureException("connection refused"));

            try (MockedStatic<EasyExcel> mocked = mockStatic(EasyExcel.class)) {
                ExcelReaderBuilder readerBuilder = mock(ExcelReaderBuilder.class);
                ReadSheetBuilder sheetBuilder = mock(ReadSheetBuilder.class);
                mocked.when(() -> EasyExcel.read(any(InputStream.class))).thenReturn(readerBuilder);
                when(readerBuilder.head(BookImportDTO.class)).thenReturn(readerBuilder);
                when(readerBuilder.sheet()).thenReturn(sheetBuilder);
                when(sheetBuilder.doReadSync()).thenReturn(dataList);

                ImportResultDTO result = bookService.importBooks(emptyInputStream());

                assertEquals(1, result.getSuccessCount());
                assertEquals(1, result.getFailCount());
                // 行号从 2 开始（第 1 行是表头）— 第二条数据是第 3 行
                String errorMsg = result.getErrors().get(0);
                assertTrue(errorMsg.contains("第3行"),
                        "错误消息应包含行号便于定位，实际: " + errorMsg);
            }
        }
    }

    @Nested
    @DisplayName("数据校验用例")
    class DataValidationTests {

        @Test
        @DisplayName("书名为空应记录错误并跳过，不影响其他行")
        void importBooks_withEmptyTitle_shouldRecordError() {
            List<BookImportDTO> dataList = new ArrayList<>();
            dataList.add(buildDto("", "978-7-111-00001")); // 空书名
            dataList.add(buildDto("有效图书", "978-7-111-00002")); // 有效

            try (MockedStatic<EasyExcel> mocked = mockStatic(EasyExcel.class)) {
                ExcelReaderBuilder readerBuilder = mock(ExcelReaderBuilder.class);
                ReadSheetBuilder sheetBuilder = mock(ReadSheetBuilder.class);
                mocked.when(() -> EasyExcel.read(any(InputStream.class))).thenReturn(readerBuilder);
                when(readerBuilder.head(BookImportDTO.class)).thenReturn(readerBuilder);
                when(readerBuilder.sheet()).thenReturn(sheetBuilder);
                when(sheetBuilder.doReadSync()).thenReturn(dataList);

                ImportResultDTO result = bookService.importBooks(emptyInputStream());

                assertEquals(2, result.getTotalCount());
                assertEquals(1, result.getSuccessCount());
                assertEquals(1, result.getFailCount());
                assertTrue(result.getErrors().get(0).contains("书名不能为空"));
                // 空书名行不应触达数据库查询
                verify(bookMapper, never()).selectByIsbn("978-7-111-00001");
            }
        }

        @Test
        @DisplayName("书名仅含空格也应被识别为空")
        void importBooks_withWhitespaceTitle_shouldRecordError() {
            List<BookImportDTO> dataList = new ArrayList<>();
            dataList.add(buildDto("   ", "978-7-111-00001"));

            try (MockedStatic<EasyExcel> mocked = mockStatic(EasyExcel.class)) {
                ExcelReaderBuilder readerBuilder = mock(ExcelReaderBuilder.class);
                ReadSheetBuilder sheetBuilder = mock(ReadSheetBuilder.class);
                mocked.when(() -> EasyExcel.read(any(InputStream.class))).thenReturn(readerBuilder);
                when(readerBuilder.head(BookImportDTO.class)).thenReturn(readerBuilder);
                when(readerBuilder.sheet()).thenReturn(sheetBuilder);
                when(sheetBuilder.doReadSync()).thenReturn(dataList);

                ImportResultDTO result = bookService.importBooks(emptyInputStream());

                assertEquals(1, result.getFailCount());
                assertTrue(result.getErrors().get(0).contains("书名不能为空"));
            }
        }

        @Test
        @DisplayName("ISBN 已存在应记录错误并跳过")
        void importBooks_withDuplicateIsbn_shouldRecordError() {
            List<BookImportDTO> dataList = new ArrayList<>();
            dataList.add(buildDto("图书1", "978-7-111-00001"));

            Book existingBook = new Book();
            existingBook.setId(99L);
            existingBook.setIsbn("978-7-111-00001");
            when(bookMapper.selectByIsbn("978-7-111-00001")).thenReturn(existingBook);

            try (MockedStatic<EasyExcel> mocked = mockStatic(EasyExcel.class)) {
                ExcelReaderBuilder readerBuilder = mock(ExcelReaderBuilder.class);
                ReadSheetBuilder sheetBuilder = mock(ReadSheetBuilder.class);
                mocked.when(() -> EasyExcel.read(any(InputStream.class))).thenReturn(readerBuilder);
                when(readerBuilder.head(BookImportDTO.class)).thenReturn(readerBuilder);
                when(readerBuilder.sheet()).thenReturn(sheetBuilder);
                when(sheetBuilder.doReadSync()).thenReturn(dataList);

                ImportResultDTO result = bookService.importBooks(emptyInputStream());

                assertEquals(0, result.getSuccessCount());
                assertEquals(1, result.getFailCount());
                assertTrue(result.getErrors().get(0).contains("已存在"));
                // ISBN 重复时不应调用 saveBatch
                verify(bookService, never()).saveBatch(anyList());
            }
        }

        @Test
        @DisplayName("空 ISBN 应被允许（不查重），正常导入")
        void importBooks_withNullIsbn_shouldImportSuccessfully() {
            List<BookImportDTO> dataList = new ArrayList<>();
            dataList.add(buildDto("无ISBN图书", null));

            try (MockedStatic<EasyExcel> mocked = mockStatic(EasyExcel.class)) {
                ExcelReaderBuilder readerBuilder = mock(ExcelReaderBuilder.class);
                ReadSheetBuilder sheetBuilder = mock(ReadSheetBuilder.class);
                mocked.when(() -> EasyExcel.read(any(InputStream.class))).thenReturn(readerBuilder);
                when(readerBuilder.head(BookImportDTO.class)).thenReturn(readerBuilder);
                when(readerBuilder.sheet()).thenReturn(sheetBuilder);
                when(sheetBuilder.doReadSync()).thenReturn(dataList);

                ImportResultDTO result = bookService.importBooks(emptyInputStream());

                assertEquals(1, result.getSuccessCount());
                assertEquals(0, result.getFailCount());
                // 空 ISBN 不应触发查重查询
                verify(bookMapper, never()).selectByIsbn(any());
            }
        }

        @Test
        @DisplayName("分类名匹配时应正确设置 categoryId 和 categoryName")
        void importBooks_withValidCategoryName_shouldSetCategoryId() {
            List<BookImportDTO> dataList = new ArrayList<>();
            BookImportDTO dto = buildDto("图书1", "978-7-111-00001");
            dto.setCategoryName("文学");
            dataList.add(dto);

            BookCategory category = new BookCategory();
            category.setId(5L);
            category.setName("文学");
            when(bookCategoryMapper.selectList(any())).thenReturn(List.of(category));

            try (MockedStatic<EasyExcel> mocked = mockStatic(EasyExcel.class)) {
                ExcelReaderBuilder readerBuilder = mock(ExcelReaderBuilder.class);
                ReadSheetBuilder sheetBuilder = mock(ReadSheetBuilder.class);
                mocked.when(() -> EasyExcel.read(any(InputStream.class))).thenReturn(readerBuilder);
                when(readerBuilder.head(BookImportDTO.class)).thenReturn(readerBuilder);
                when(readerBuilder.sheet()).thenReturn(sheetBuilder);
                when(sheetBuilder.doReadSync()).thenReturn(dataList);

                ImportResultDTO result = bookService.importBooks(emptyInputStream());

                assertEquals(1, result.getSuccessCount());
                // saveBatch 接收 Collection<Book>，用 ArgumentCaptor 验证传入的图书字段
                @SuppressWarnings("unchecked")
                org.mockito.ArgumentCaptor<List<Book>> captor =
                        org.mockito.ArgumentCaptor.forClass(List.class);
                verify(bookService).saveBatch(captor.capture());
                List<Book> savedBooks = captor.getValue();
                assertFalse(savedBooks.isEmpty());
                assertEquals(5L, savedBooks.get(0).getCategoryId());
                assertEquals("文学", savedBooks.get(0).getCategoryName());
            }
        }

        @Test
        @DisplayName("分类名不匹配时应保持 categoryId 为 null（不报错）")
        void importBooks_withUnknownCategoryName_shouldLeaveCategoryNull() {
            List<BookImportDTO> dataList = new ArrayList<>();
            BookImportDTO dto = buildDto("图书1", "978-7-111-00001");
            dto.setCategoryName("不存在的分类");
            dataList.add(dto);

            try (MockedStatic<EasyExcel> mocked = mockStatic(EasyExcel.class)) {
                ExcelReaderBuilder readerBuilder = mock(ExcelReaderBuilder.class);
                ReadSheetBuilder sheetBuilder = mock(ReadSheetBuilder.class);
                mocked.when(() -> EasyExcel.read(any(InputStream.class))).thenReturn(readerBuilder);
                when(readerBuilder.head(BookImportDTO.class)).thenReturn(readerBuilder);
                when(readerBuilder.sheet()).thenReturn(sheetBuilder);
                when(sheetBuilder.doReadSync()).thenReturn(dataList);

                ImportResultDTO result = bookService.importBooks(emptyInputStream());

                // 未知分类不应导致导入失败
                assertEquals(1, result.getSuccessCount());
                @SuppressWarnings("unchecked")
                org.mockito.ArgumentCaptor<List<Book>> captor =
                        org.mockito.ArgumentCaptor.forClass(List.class);
                verify(bookService).saveBatch(captor.capture());
                List<Book> savedBooks = captor.getValue();
                assertFalse(savedBooks.isEmpty());
                assertNull(savedBooks.get(0).getCategoryId());
            }
        }
    }
}
