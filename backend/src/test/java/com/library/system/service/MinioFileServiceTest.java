package com.library.system.service;

import com.library.system.base.BaseTest;
import com.library.system.config.MinioConfig;
import com.library.system.enums.ErrorCode;
import com.library.system.exception.BusinessException;
import com.library.system.service.impl.MinioFileServiceImpl;
import io.minio.BucketExistsArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("MinioFileService 单元测试")
class MinioFileServiceTest extends BaseTest {

    @Mock
    private MinioClient minioClient;

    @Mock
    private MinioConfig minioConfig;

    @InjectMocks
    private MinioFileServiceImpl minioFileService;

    @BeforeEach
    void setUpMinio() {
        lenient().when(minioConfig.getBucketName()).thenReturn("library");
        lenient().when(minioConfig.getMaxFileSize()).thenReturn(10);
    }

    /**
     * 可追踪 close() 调用的 InputStream 包装器，用于验证 try-with-resources 是否正确关闭流。
     */
    private static class TrackingInputStream extends InputStream {
        private final ByteArrayInputStream delegate;
        private volatile boolean closed = false;

        TrackingInputStream(byte[] data) {
            this.delegate = new ByteArrayInputStream(data);
        }

        @Override
        public int read() {
            return delegate.read();
        }

        @Override
        public void close() {
            closed = true;
            try {
                delegate.close();
            } catch (Exception ignored) {
            }
        }

        boolean isClosed() {
            return closed;
        }
    }

    private MultipartFile mockFile(String filename, String contentType, byte[] content) {
        MultipartFile file = mock(MultipartFile.class);
        lenient().when(file.isEmpty()).thenReturn(false);
        lenient().when(file.getOriginalFilename()).thenReturn(filename);
        lenient().when(file.getContentType()).thenReturn(contentType);
        lenient().when(file.getSize()).thenReturn((long) content.length);
        return file;
    }

    @Nested
    @DisplayName("文件上传用例")
    class UploadTests {

        @Test
        @DisplayName("upload - 正常上传应返回objectKey")
        void upload_normal_shouldReturnObjectKey() throws Exception {
            byte[] content = "test-content".getBytes();
            MultipartFile file = mockFile("cover.png", "image/png", content);
            when(file.getInputStream()).thenReturn(new ByteArrayInputStream(content));
            when(minioClient.bucketExists(any(BucketExistsArgs.class))).thenReturn(true);

            String objectKey = minioFileService.upload(file, "covers");

            assertNotNull(objectKey);
            assertTrue(objectKey.startsWith("covers/"));
            assertTrue(objectKey.endsWith(".png"));
            verify(minioClient).putObject(any(PutObjectArgs.class));
        }

        @Test
        @DisplayName("upload - putObject抛异常时InputStream必须被关闭（修复句柄泄漏）")
        void upload_whenPutObjectThrows_shouldCloseInputStream() throws Exception {
            // FIXED: 旧代码未用 try-with-resources，putObject 抛异常时 InputStream 不会被关闭，
            //   导致文件句柄泄漏（高并发上传失败场景下句柄耗尽）。
            byte[] content = "leak-test".getBytes();
            TrackingInputStream trackingStream = new TrackingInputStream(content);
            MultipartFile file = mockFile("doc.pdf", "application/pdf", content);
            when(file.getInputStream()).thenReturn(trackingStream);
            when(minioClient.bucketExists(any(BucketExistsArgs.class))).thenReturn(true);
            // 模拟 MinIO 上传失败
            doThrow(new RuntimeException("MinIO连接中断"))
                    .when(minioClient).putObject(any(PutObjectArgs.class));

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> minioFileService.upload(file, "docs"));
            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());

            // 关键断言：即使 putObject 抛异常，InputStream 也必须被 try-with-resources 关闭
            assertTrue(trackingStream.isClosed(),
                    "putObject 失败时 InputStream 必须被关闭，否则文件句柄泄漏");
        }

        @Test
        @DisplayName("upload - 空文件应抛出参数异常")
        void upload_emptyFile_shouldThrow() throws Exception {
            MultipartFile file = mock(MultipartFile.class);
            when(file.isEmpty()).thenReturn(true);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> minioFileService.upload(file, "docs"));
            assertEquals(ErrorCode.PARAMETER_ERROR, ex.getErrorCode());
            verify(minioClient, never()).putObject(any(PutObjectArgs.class));
        }

        @Test
        @DisplayName("upload - 不支持的文件类型应抛出参数异常")
        void upload_unsupportedType_shouldThrow() throws Exception {
            MultipartFile file = mockFile("malware.exe", "application/octet-stream", new byte[]{1});

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> minioFileService.upload(file, "docs"));
            assertEquals(ErrorCode.PARAMETER_ERROR, ex.getErrorCode());
            verify(minioClient, never()).putObject(any(PutObjectArgs.class));
        }

        @Test
        @DisplayName("upload - 文件超限应抛出参数异常")
        void upload_oversized_shouldThrow() {
            // maxFileSize=10MB，构造一个超过限制的文件
            MultipartFile file = mockFile("big.png", "image/png", new byte[]{1, 2});
            when(file.getSize()).thenReturn((long) 11 * 1024 * 1024); // 11MB > 10MB

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> minioFileService.upload(file, "docs"));
            assertEquals(ErrorCode.PARAMETER_ERROR, ex.getErrorCode());
        }
    }

    @Nested
    @DisplayName("文件删除用例")
    class DeleteTests {

        @Test
        @DisplayName("delete - 删除失败应抛出业务异常")
        void delete_whenFails_shouldThrow() throws Exception {
            doThrow(new RuntimeException("删除失败"))
                    .when(minioClient).removeObject(any());

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> minioFileService.delete("docs/test.pdf"));
            assertEquals(ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
        }

        @Test
        @DisplayName("delete - 正常删除不应抛异常")
        void delete_normal_shouldNotThrow() throws Exception {
            assertDoesNotThrow(() -> minioFileService.delete("docs/test.pdf"));
            verify(minioClient).removeObject(any());
        }
    }
}
