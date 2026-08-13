package com.library.system.service;

import com.library.system.base.BaseTest;
import com.library.system.dto.Z3950SearchResult;
import com.library.system.entity.Z3950Source;
import com.library.system.mapper.Z3950SourceMapper;
import com.library.system.service.impl.Z3950ServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.web.client.RestTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Z3950ServiceImpl 单元测试。
 * 重点覆盖 XML 解析的 XXE 防护：外部 Z39.50 源返回的 SRU 响应（且走明文 http）
 * 必须被解析为不可执行外部实体的安全文档。
 */
@DisplayName("Z3950Service 单元测试")
class Z3950ServiceTest extends BaseTest {

    @Mock
    private Z3950SourceMapper z3950SourceMapper;

    @Mock
    private MarcRecordService marcRecordService;

    @Mock
    private RestTemplate restTemplate;

    @InjectMocks
    private Z3950ServiceImpl z3950Service;

    private Z3950Source testSource;

    @BeforeEach
    void setUp() {
        testSource = new Z3950Source();
        testSource.setId(1L);
        testSource.setName("TestCatalog");
        testSource.setHost("catalog.example.edu");
        testSource.setPort(80);
        testSource.setDatabase("sru");
        testSource.setEnabled(true);
    }

    @Test
    @DisplayName("search - 含 DOCTYPE/外部实体的 XXE 载荷必须被拒绝，不可泄露本地文件内容")
    void search_whenXxePayload_shouldRejectAndNotLeakFileContent() {
        // 载荷：通过 DOCTYPE 声明引用 file:///etc/passwd，并在 245$a(书名) 字段引用该实体。
        // 若未禁用 DOCTYPE，解析器会展开实体，导致 /etc/passwd 内容被回填进 title 并返回给调用方。
        String xxePayload = """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE searchRetrieveResponse [
                  <!ENTITY xxe SYSTEM "file:///etc/passwd">
                ]>
                <searchRetrieveResponse>
                  <numberOfRecords>1</numberOfRecords>
                  <records>
                    <record>
                      <recordData>
                        <record>
                          <datafield tag="245" ind1="1" ind2="0">
                            <subfield code="a">&xxe;</subfield>
                          </datafield>
                        </record>
                      </recordData>
                    </record>
                  </records>
                </searchRetrieveResponse>
                """;

        when(z3950SourceMapper.selectById(1L)).thenReturn(testSource);
        when(restTemplate.getForObject(anyString(), eq(String.class))).thenReturn(xxePayload);

        Z3950SearchResult result = z3950Service.search(1L, "keyword", "title", 10);

        assertNotNull(result);
        List<Z3950SearchResult.MarcRecordResponse> records = result.getRecords();
        // 防护生效时 DOCTYPE 被拒绝，解析降级为空结果。
        assertTrue(records == null || records.isEmpty(),
                "含 DOCTYPE 的 XXE 载荷应被拒绝，不应解析出任何记录");
        // 双重保险：即便有记录，也不得包含本地文件特征内容。
        if (records != null) {
            assertFalse(records.stream().anyMatch(r -> r.getTitle() != null
                    && (r.getTitle().contains("root:") || r.getTitle().contains("/bin/"))),
                    "本地文件内容不得通过 SRU 字段泄露");
        }
    }

    @Test
    @DisplayName("search - 无 DOCTYPE 的合法 SRU 响应仍可正常解析")
    void search_whenNormalPayload_shouldParseSuccessfully() {
        String normalPayload = """
                <?xml version="1.0" encoding="UTF-8"?>
                <searchRetrieveResponse>
                  <numberOfRecords>1</numberOfRecords>
                  <records>
                    <record>
                      <recordData>
                        <record>
                          <datafield tag="245" ind1="1" ind2="0">
                            <subfield code="a">Clean Title</subfield>
                          </datafield>
                        </record>
                      </recordData>
                    </record>
                  </records>
                </searchRetrieveResponse>
                """;

        when(z3950SourceMapper.selectById(1L)).thenReturn(testSource);
        when(restTemplate.getForObject(anyString(), eq(String.class))).thenReturn(normalPayload);

        Z3950SearchResult result = z3950Service.search(1L, "keyword", "title", 10);

        assertNotNull(result);
        assertEquals(1, result.getTotalResults());
        assertNotNull(result.getRecords());
        assertTrue(result.getRecords().stream().anyMatch(r -> "Clean Title".equals(r.getTitle())),
                "合法响应中的书名应被正确解析");
    }
}
