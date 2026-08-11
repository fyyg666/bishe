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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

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
        testSource.setName("test-source");
        testSource.setHost("example.com");
        testSource.setPort(80);
        testSource.setDatabase("db");
        testSource.setEnabled(true);
        testSource.setDeleted(0);
    }

    @Test
    @DisplayName("search - XXE payload应被拒绝，不得解析外部实体")
    void search_xxePayload_shouldBeRejected() {
        when(z3950SourceMapper.selectById(1L)).thenReturn(testSource);
        // 构造包含XXE外部实体引用的SRU响应
        String xxePayload = """
                <?xml version="1.0"?>
                <!DOCTYPE foo [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
                <zs:searchRetrieveResponse xmlns:zs="http://www.loc.gov/zing/srw/">
                  <zs:numberOfRecords>1</zs:numberOfRecords>
                  <zs:records><zs:record><zs:recordData>
                    <datafield tag="245"><subfield code="a">&xxe;</subfield></datafield>
                  </zs:recordData></zs:record></zs:records>
                </zs:searchRetrieveResponse>
                """;
        when(restTemplate.getForObject(anyString(), eq(String.class))).thenReturn(xxePayload);

        Z3950SearchResult result = z3950Service.search(1L, "test", "title", 10);

        // FIXED: 禁用DOCTYPE后，XXE payload应导致解析失败，返回空结果
        assertNotNull(result);
        assertEquals(0, result.getTotalResults());
        assertTrue(result.getRecords().isEmpty(),
                "XXE payload must not be parsed; external entity must not be resolved");
        // 确保没有任何记录的title包含/etc/passwd的内容
        result.getRecords().forEach(r -> {
            assertNull(r.getTitle());
            assertNull(r.getAuthor());
        });
    }

    @Test
    @DisplayName("search - 正常SRU XML响应应正确解析")
    void search_validXml_shouldParseCorrectly() {
        when(z3950SourceMapper.selectById(1L)).thenReturn(testSource);
        String validXml = """
                <?xml version="1.0"?>
                <searchRetrieveResponse>
                  <numberOfRecords>1</numberOfRecords>
                  <records><record><recordData>
                    <datafield tag="245"><subfield code="a">Effective Java</subfield></datafield>
                    <datafield tag="100"><subfield code="a">Joshua Bloch</subfield></datafield>
                  </recordData></record></records>
                </searchRetrieveResponse>
                """;
        when(restTemplate.getForObject(anyString(), eq(String.class))).thenReturn(validXml);

        Z3950SearchResult result = z3950Service.search(1L, "java", "title", 10);

        assertNotNull(result);
        assertEquals(1, result.getTotalResults());
        assertEquals(1, result.getRecords().size());
        assertEquals("Effective Java", result.getRecords().get(0).getTitle());
        assertEquals("Joshua Bloch", result.getRecords().get(0).getAuthor());
    }
}
