package com.library.system.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.library.system.base.BaseTest;
import com.library.system.dto.PageResult;
import com.library.system.dto.UnifiedSearchResponse;
import com.library.system.entity.Book;
import com.library.system.entity.DigitalResource;
import com.library.system.mapper.BookMapper;
import com.library.system.mapper.DigitalResourceMapper;
import com.library.system.service.impl.UnifiedSearchServiceImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * UnifiedSearchServiceImpl 在 15b761a 中被重写为"印刷/数字资源交错分页"算法：
 * 交替穿插两类结果并在尾部追加较长一方，分页通过 LIMIT offset,limit 切片计算。
 * 该算法涉及大量边界条件（单源、越页、交错区与尾部交界、较长方判定），
 * 此前无任何测试覆盖。本类固化其分页与交错顺序，防止回归。
 */
@DisplayName("UnifiedSearchService 单元测试")
class UnifiedSearchServiceTest extends BaseTest {

    @Mock
    private BookMapper bookMapper;

    @Mock
    private DigitalResourceMapper digitalResourceMapper;

    @InjectMocks
    private UnifiedSearchServiceImpl searchService;

    private Book book(long id, String title) {
        Book b = new Book();
        b.setId(id);
        b.setTitle(title);
        b.setDeleted(0);
        b.setStatus(0);
        b.setBorrowCount(0);
        return b;
    }

    private DigitalResource digital(long id, String title) {
        DigitalResource d = new DigitalResource();
        d.setId(id);
        d.setTitle(title);
        d.setResourceType("EBOOK");
        d.setDeleted(0);
        d.setStatus(0);
        d.setBorrowCount(0);
        return d;
    }

    private void assertOrder(PageResult<UnifiedSearchResponse> result, String... expectedTitles) {
        assertEquals(expectedTitles.length, result.getRecords().size(), "返回记录数应与预期一致");
        for (int i = 0; i < expectedTitles.length; i++) {
            assertEquals(expectedTitles[i], result.getRecords().get(i).getTitle(),
                    "第 " + i + " 条记录顺序应匹配");
        }
    }

    @Nested
    @DisplayName("边界与单源分页")
    class BoundaryTests {

        @Test
        @DisplayName("两类均无结果：返回空列表，total=0，不触达列表查询")
        void search_noResults() {
            when(bookMapper.selectCount(any())).thenReturn(0L);
            when(digitalResourceMapper.selectCount(any())).thenReturn(0L);

            PageResult<UnifiedSearchResponse> result = searchService.search("不存在的关键词", null, 1L, 10L);

            assertEquals(0L, result.getTotal());
            assertTrue(result.getRecords().isEmpty());
            verify(bookMapper, never()).selectList(any());
            verify(digitalResourceMapper, never()).selectList(any());
        }

        @Test
        @DisplayName("请求页超出总数：返回空列表但保留正确的 total")
        void search_pageBeyondRange() {
            when(bookMapper.selectCount(any())).thenReturn(2L);
            when(digitalResourceMapper.selectCount(any())).thenReturn(2L);

            // total=4, current=2 & size=10 → fromIndex=10 >= 4
            PageResult<UnifiedSearchResponse> result = searchService.search("k", null, 2L, 10L);

            assertEquals(4L, result.getTotal());
            assertTrue(result.getRecords().isEmpty());
            verify(bookMapper, never()).selectList(any());
            verify(digitalResourceMapper, never()).selectList(any());
        }

        @Test
        @DisplayName("仅印刷资源(resourceType=PRINT)：走单源分页，total=印刷数")
        void search_printOnly_usesPagedPath() {
            when(bookMapper.selectCount(any())).thenReturn(5L);
            when(bookMapper.selectPage(any(), any())).thenAnswer(inv -> {
                Page<Book> p = inv.getArgument(0);
                p.setRecords(List.of(book(1L, "P0"), book(2L, "P1")));
                return p;
            });

            PageResult<UnifiedSearchResponse> result = searchService.search("k", "PRINT", 1L, 2L);

            assertEquals(5L, result.getTotal());
            assertEquals(2, result.getRecords().size());
            result.getRecords().forEach(r -> assertEquals("PRINT", r.getResourceType()));
            verify(digitalResourceMapper, never()).selectCount(any());
            verify(bookMapper, never()).selectList(any());
        }
    }

    @Nested
    @DisplayName("交错分页顺序")
    class InterleavingTests {

        @Test
        @DisplayName("印刷多于数字：首页交错后尾部追加印刷(P0,D0,P1,P2)")
        void interleaved_printLonger() {
            when(bookMapper.selectCount(any())).thenReturn(3L);
            when(digitalResourceMapper.selectCount(any())).thenReturn(1L);
            when(bookMapper.selectList(any())).thenReturn(List.of(
                    book(1L, "P0"), book(2L, "P1"), book(3L, "P2")));
            when(digitalResourceMapper.selectList(any())).thenReturn(List.of(
                    digital(10L, "D0")));

            PageResult<UnifiedSearchResponse> result = searchService.search("k", null, 1L, 4L);

            assertEquals(4L, result.getTotal());
            assertOrder(result, "P0", "D0", "P1", "P2");
        }

        @Test
        @DisplayName("数字多于印刷：首页交错后尾部追加数字(P0,D0,D1,D2)")
        void interleaved_digitalLonger() {
            when(bookMapper.selectCount(any())).thenReturn(1L);
            when(digitalResourceMapper.selectCount(any())).thenReturn(3L);
            when(bookMapper.selectList(any())).thenReturn(List.of(book(1L, "P0")));
            when(digitalResourceMapper.selectList(any())).thenReturn(List.of(
                    digital(10L, "D0"), digital(11L, "D1"), digital(12L, "D2")));

            PageResult<UnifiedSearchResponse> result = searchService.search("k", null, 1L, 4L);

            assertEquals(4L, result.getTotal());
            assertOrder(result, "P0", "D0", "D1", "D2");
        }
    }
}
