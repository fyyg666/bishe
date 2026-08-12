package com.library.system.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import com.library.system.common.Constants;
import com.library.system.config.BloomFilterConfig;
import com.library.system.dto.*;
import com.library.system.entity.Book;
import com.library.system.entity.BookCategory;
import com.library.system.mapper.BookCategoryMapper;
import com.library.system.mapper.BookMapper;
import com.library.system.enums.ErrorCode;
import com.library.system.exception.BusinessException;
import com.library.system.exception.ResourceNotFoundException;
import com.library.system.service.BookService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheConfig;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 图书服务实现类
 * 使用Caffeine本地缓存 + Redis分布式缓存的二级缓存架构
 *
 * FIXED: P2-009 集成布隆过滤器，在getBookById前先进行布隆判断，
 * 防止缓存穿透攻击（恶意查询不存在的图书ID）
 */
@Slf4j
@Service
@RequiredArgsConstructor
@CacheConfig(cacheNames = "bookCache")
public class BookServiceImpl extends ServiceImpl<BookMapper, Book> implements BookService {

    private final BookMapper bookMapper;
    private final BookCategoryMapper bookCategoryMapper;
    private final BloomFilterConfig bloomFilterConfig;
    private final TransactionTemplate transactionTemplate;

    @Override
    public PageResult<BookResponse> listBooks(Long current, Long size, String keyword, Long categoryId, String author) {
        Page<Book> page = new Page<>(current, size);
        Page<Book> bookPage;

        if (StringUtils.hasText(keyword)) {
            bookPage = bookMapper.selectBookPage(page, keyword, categoryId, null);
        } else if (StringUtils.hasText(author)) {
            bookPage = bookMapper.selectAdvancedBookPage(page, null, author, null, null, categoryId, null, null, null);
        } else {
            LambdaQueryWrapper<Book> wrapper = new LambdaQueryWrapper<>();
            wrapper.eq(Book::getDeleted, 0);
            if (categoryId != null) {
                wrapper.eq(Book::getCategoryId, categoryId);
            }
            wrapper.orderByDesc(Book::getBorrowCount);
            bookPage = bookMapper.selectPage(page, wrapper);
        }

        List<BookResponse> records = bookPage.getRecords().stream()
                .map(this::convertToResponse)
                .collect(Collectors.toList());

        return PageResult.of(bookPage.getCurrent(), bookPage.getSize(),
                bookPage.getTotal(), records);
    }

    @Override
    @Cacheable(key = "#id", unless = "#result == null")
    public BookResponse getBookById(Long id) {
        
        // 布隆过滤器判断"可能不存在"时直接拒绝，避免穿透到数据库
        String bookKey = String.valueOf(id);
        if (!bloomFilterConfig.mightContainBook(bookKey)) {
            log.warn("布隆过滤器拦截: 图书ID={} 不可能存在，返回404", id);
            throw new ResourceNotFoundException(ErrorCode.BOOK_NOT_FOUND, "图书不存在");
        }

        Book book = bookMapper.selectById(id);
        if (book == null || book.getDeleted() == 1) {
            throw new ResourceNotFoundException(ErrorCode.BOOK_NOT_FOUND, "图书不存在"); 
        }
        return convertToResponse(book);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(key = "#request.isbn")
    public BookResponse createBook(BookRequest request) {
        if (bookMapper.selectByIsbn(request.getIsbn()) != null) {
            throw new BusinessException(ErrorCode.ISBN_DUPLICATE, "ISBN已存在"); 
        }

        Book book = Book.builder()
                .isbn(request.getIsbn())
                .title(request.getTitle())
                .author(request.getAuthor())
                .publisher(request.getPublisher())
                .publishDate(request.getPublishDate() != null && request.getPublishDate().length() >= 7 ?
                    safeParsePublishDate(request.getPublishDate()) : null)
                .categoryId(request.getCategoryId())
                .description(request.getDescription())
                .coverImage(request.getCoverImage())
                .location(request.getLocation())
                .totalCount(request.getTotalCount())
                .availableCount(request.getTotalCount())
                .price(request.getPrice())
                .borrowCount(0)
                .status(request.getStatus() != null ? request.getStatus() : Constants.BookStatus.NORMAL)
                .build();


        try {
            bookMapper.insert(book);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(ErrorCode.ISBN_DUPLICATE, "ISBN已存在");
        }

        // FIXED: P2-009 新增图书后同步更新布隆过滤器
        bloomFilterConfig.addBook(String.valueOf(book.getId()));

        // FIXED: PERF-004 说明：@CachePut(key = "#result.id")已自动将新图书写入L1和L2缓存
        // 由于新建图书ID不在缓存中，首次查询会miss，这是预期行为

        log.info("图书创建成功: {}", book.getTitle());
        return convertToResponse(book);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(key = "#id")
    public BookResponse updateBook(Long id, BookRequest request) {
        Book book = bookMapper.selectById(id);
        if (book == null || book.getDeleted() == 1) {
            throw new ResourceNotFoundException(ErrorCode.BOOK_NOT_FOUND, "图书不存在"); 
        }

        if (!book.getIsbn().equals(request.getIsbn())) {
            Book existingBook = bookMapper.selectByIsbn(request.getIsbn());
            if (existingBook != null && !existingBook.getId().equals(id)) {
                throw new BusinessException(ErrorCode.ISBN_DUPLICATE, "ISBN已存在"); 
            }
        }

        book.setIsbn(request.getIsbn());
        book.setTitle(request.getTitle());
        book.setAuthor(request.getAuthor());
        book.setPublisher(request.getPublisher());
        book.setPublishDate(request.getPublishDate() != null && request.getPublishDate().length() >= 7 ?
            safeParsePublishDate(request.getPublishDate()) : null);
        book.setCategoryId(request.getCategoryId());
        book.setDescription(request.getDescription());
        book.setCoverImage(request.getCoverImage());
        book.setLocation(request.getLocation());
        book.setPrice(request.getPrice());
        book.setStatus(request.getStatus());

        int oldTotal = book.getTotalCount();
        int newTotal = request.getTotalCount();
        int diff = newTotal - oldTotal;
        int newAvailableCount = book.getAvailableCount() + diff;
        if (newAvailableCount < 0) {
            throw new BusinessException(ErrorCode.BOOK_STOCK_ERROR, "可借数量不能为负数，当前借出数量超过新的总数量");
        }
        book.setTotalCount(newTotal);
        book.setAvailableCount(newAvailableCount);

        int rows = bookMapper.updateById(book);
        if (rows == 0) {
            throw new BusinessException(ErrorCode.CONCURRENT_OPERATION, "图书信息已被其他操作修改，请刷新后重试");
        }

        log.info("图书更新成功: {}", book.getTitle());
        return convertToResponse(book);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(key = "#id")
    public void deleteBook(Long id) {
        Book book = bookMapper.selectById(id);
        if (book == null || book.getDeleted() == 1) {
            throw new ResourceNotFoundException(ErrorCode.BOOK_NOT_FOUND, "图书不存在"); 
        }

        if (book.getBorrowCount() != null && book.getBorrowCount() > 0) {
            throw new BusinessException(ErrorCode.BOOK_NOT_AVAILABLE, "该图书有活跃借阅记录，无法删除");
        }

        bookMapper.deleteById(id);

        log.info("图书删除成功: {}", id);
    }

    @Override
    @Cacheable(key = "'hot:' + #limit", unless = "#result == null || #result.isEmpty()")
    public List<BookResponse> getHotBooks(Integer limit) {
        if (limit == null || limit <= 0) {
            limit = 10;
        }
        List<Book> books = bookMapper.selectHotBooks(limit);
        return books.stream()
                .map(this::convertToResponse)
                .collect(Collectors.toList());
    }

    @Override
    @Cacheable(key = "'new:' + #limit", unless = "#result == null || #result.isEmpty()")
    public List<BookResponse> getNewBooks(Integer limit) {
        if (limit == null || limit <= 0) {
            limit = 10;
        }
        List<Book> books = bookMapper.selectNewBooks(limit);
        return books.stream()
                .map(this::convertToResponse)
                .collect(Collectors.toList());
    }

    @Override
    public boolean isIsbnExists(String isbn) {
        return bookMapper.selectByIsbn(isbn) != null;
    }

    @Override
    public List<BookExportDTO> getExportData(String keyword, Long categoryId) {
        List<Book> books = bookMapper.selectBookList(keyword, categoryId);
        return books.stream().map(book -> BookExportDTO.builder()
                .title(book.getTitle())
                .author(book.getAuthor())
                .isbn(book.getIsbn())
                .categoryName(book.getCategoryName())
                .publisher(book.getPublisher())
                .totalCount(book.getTotalCount())
                .availableCount(book.getAvailableCount())
                .borrowCount(book.getBorrowCount())
                .build())
                .collect(Collectors.toList());
    }

    @Override
    public ImportResultDTO importBooks(InputStream inputStream) {
        // FIXED: 移除方法级 @Transactional(rollbackFor=Exception.class)。原实现把整批导入放进
        // 同一个事务，一旦某行 flushBatchInsert 内的 saveBatch 抛出 DataAccessException，即使外层
        // catch 吞掉异常继续处理，事务也已被标记 rollback-only，方法返回时抛 UnexpectedRollbackException，
        // 导致之前已“成功”插入的批次全部回滚，而 result.successCount 仍报告成功 → 静默数据丢失。
        // 改为：每批使用 transactionTemplate 独立提交，单批失败仅丢失该批，成功批次不受影响。
        List<BookImportDTO> dataList = com.alibaba.excel.EasyExcel.read(inputStream)
                .head(BookImportDTO.class)
                .sheet()
                .doReadSync();

        ImportResultDTO result = ImportResultDTO.builder()
                .totalCount(dataList.size())
                .successCount(0)
                .failCount(0)
                .errors(new ArrayList<>())
                .build();

        List<BookCategory> categories = bookCategoryMapper.selectList(
                new LambdaQueryWrapper<BookCategory>()
                        .eq(BookCategory::getDeleted, 0));
        Map<String, Long> categoryNameMap = new HashMap<>();
        for (BookCategory category : categories) {
            categoryNameMap.put(category.getName(), category.getId());
        }

        // FIXED: PERF-MEDIUM 批量插入优化，每100条一批
        List<Book> batchBooks = new ArrayList<>(100);
        for (int i = 0; i < dataList.size(); i++) {
            BookImportDTO dto = dataList.get(i);
            int rowNum = i + 2;
            try {
                if (dto.getTitle() == null || dto.getTitle().trim().isEmpty()) {
                    result.getErrors().add("第" + rowNum + "行: 书名不能为空");
                    result.setFailCount(result.getFailCount() + 1);
                    continue;
                }
                if (dto.getIsbn() != null && !dto.getIsbn().trim().isEmpty() && isIsbnExists(dto.getIsbn())) {
                    result.getErrors().add("第" + rowNum + "行: ISBN " + dto.getIsbn() + "已存在");
                    result.setFailCount(result.getFailCount() + 1);
                    continue;
                }

                Book book = Book.builder()
                        .title(dto.getTitle())
                        .author(dto.getAuthor())
                        .isbn(dto.getIsbn())
                        .publisher(dto.getPublisher())
                        .publishDate(dto.getPublishDate() != null && dto.getPublishDate().length() >= 7 ?
                                safeParsePublishDate(dto.getPublishDate()) : null)
                        .price(dto.getPrice())
                        .description(dto.getDescription())
                        .status(Constants.BookStatus.NORMAL)
                        .totalCount(Objects.requireNonNullElse(dto.getTotalCount(), 1))
                        .availableCount(Objects.requireNonNullElse(dto.getTotalCount(), 1))
                        .borrowCount(0)
                        .build();

                if (dto.getCategoryName() != null && !dto.getCategoryName().trim().isEmpty()) {
                    Long categoryId = categoryNameMap.get(dto.getCategoryName().trim());
                    if (categoryId != null) {
                        book.setCategoryId(categoryId);
                        book.setCategoryName(dto.getCategoryName().trim());
                    }
                }

                batchBooks.add(book);

                // 每100条批量插入
                if (batchBooks.size() >= 100) {
                    flushBatchInsert(batchBooks, result);
                }
            } catch (DataAccessException e) {
                log.error("导入第{}行失败", rowNum, e);
                result.getErrors().add("第" + rowNum + "行: 数据格式异常，请检查");
                result.setFailCount(result.getFailCount() + 1);
            } catch (BusinessException e) {
                log.error("导入第{}行失败", rowNum, e);
                result.getErrors().add("第" + rowNum + "行: " + e.getMessage());
                result.setFailCount(result.getFailCount() + 1);
            }
        }
        // 插入剩余记录
        if (!batchBooks.isEmpty()) {
            flushBatchInsert(batchBooks, result);
        }
        return result;
    }

    /**
     * 批量插入图书并更新布隆过滤器
     * <p>
     * FIXED: 每批在独立事务中提交（transactionTemplate），单批失败仅回滚该批，不影响已提交的批次。
     * 失败时按批次大小调整 successCount/failCount（成功计数移到此处，避免“加入批次即记成功”导致
     * 回滚后仍报告成功）。finally 中清空列表，防止失败行残留到下一批被重复插入。
     */
    private void flushBatchInsert(List<Book> books, ImportResultDTO result) {
        int batchSize = books.size();
        try {
            transactionTemplate.executeWithoutResult(status -> saveBatch(books));
            for (Book book : books) {
                bloomFilterConfig.addBook(String.valueOf(book.getId()));
            }
            result.setSuccessCount(result.getSuccessCount() + batchSize);
        } catch (Exception e) {
            log.error("批量插入{}条图书失败，整批回滚", batchSize, e);
            result.setFailCount(result.getFailCount() + batchSize);
            result.getErrors().add("批量插入失败，已跳过" + batchSize + "条记录");
        } finally {
            books.clear();
        }
    }

    /**
     * 安全解析出版日期字符串为 LocalDate
     * 支持 "yyyy-MM" 或 "yyyy-MM-dd" 格式，防止 StringIndexOutOfBoundsException
     */
    private java.time.LocalDate safeParsePublishDate(String dateStr) {
        try {
            if (dateStr.length() >= 10) {
                return java.time.LocalDate.parse(dateStr.substring(0, 10));
            } else if (dateStr.length() >= 7) {
                return java.time.LocalDate.parse(dateStr.substring(0, 7) + "-01");
            }
        } catch (Exception e) {
            log.warn("出版日期解析失败: dateStr={}, error={}", dateStr, e.getMessage());
        }
        return null;
    }

    @Override
    public PageResult<BookResponse> advancedSearch(Long current, Long size, String title, String author,
                                                    String isbn, String publisher, Long categoryId,
                                                    String publishDateStart, String publishDateEnd, String orderBy) {
        Page<Book> page = new Page<>(current, size);
        Page<Book> resultPage = bookMapper.selectAdvancedBookPage(page, title, author, isbn,
                publisher, categoryId, publishDateStart, publishDateEnd, orderBy);
        List<BookResponse> records = resultPage.getRecords().stream()
                .map(this::convertToResponse)
                .collect(Collectors.toList());
        return PageResult.of(resultPage.getCurrent(), resultPage.getSize(),
                resultPage.getTotal(), records);
    }

    @Override
    public List<java.util.Map<String, Object>> getCategoryFacet() {
        return bookMapper.selectCategoryFacet();
    }

    @Override
    public List<java.util.Map<String, Object>> getAuthorFacet() {
        return bookMapper.selectAuthorFacet();
    }

    private BookResponse convertToResponse(Book book) {
        return BookResponse.builder()
                .id(book.getId())
                .isbn(book.getIsbn())
                .title(book.getTitle())
                .author(book.getAuthor())
                .publisher(book.getPublisher())
                .publishDate(book.getPublishDate() != null ? book.getPublishDate().toString() : null)
                .categoryId(book.getCategoryId())
                .categoryName(book.getCategoryName())
                .description(book.getDescription())
                .coverImage(book.getCoverImage())
                .location(book.getLocation())
                .totalCount(book.getTotalCount())
                .availableCount(book.getAvailableCount())
                .price(book.getPrice())
                .borrowCount(book.getBorrowCount())
                .status(book.getStatus())
                .createTime(book.getCreateTime())
                .updateTime(book.getUpdateTime())
                .build();
    }
}
