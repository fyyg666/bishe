package com.library.system.sip2;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SIP2 协议消息解析/构建单元测试。
 *
 * 覆盖动机：Sip2Message 是手写的二进制/文本协议解析器，被 Netty 的
 * Sip2ServerHandler 直接调用以驱动借还书流程。解析器对偏移、字段定界符
 * （| / \r）和未知 code 的处理一旦回归，将导致自助设备借还书失败。此前无任何测试。
 */
@DisplayName("Sip2Message 协议解析与构建测试")
class Sip2MessageTest extends BaseTest {

    private static final String TX_DATE = "20260807    143025"; // 18 chars, 4 spaces

    // ==================== 解析 ====================

    @Nested
    @DisplayName("parse 解析")
    class Parse {

        @Test
        void parseCheckout_shouldExtractAllFields() {
            String raw = "29" + TX_DATE + "20260907    143025"
                    + "AOINST|AAPATRON|ABITEM|ACTERM|ADPATPW|CHPROP|BOY|BIN|BVY|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("29", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("20260907    143025", msg.getNbDueDate());
            assertEquals("INST", msg.getInstitutionId());
            assertEquals("PATRON", msg.getPatronIdentifier());
            assertEquals("ITEM", msg.getItemIdentifier());
            assertEquals("TERM", msg.getTerminalPassword());
            assertEquals("PATPW", msg.getPatronPassword());
            assertEquals("PROP", msg.getItemProperties());
            assertEquals("Y", msg.getFeeAcknowledged());
            assertEquals("N", msg.getCancel());
            assertEquals("Y", msg.getMagneticMedia());
        }

        @Test
        void parseCheckin_shouldExtractReturnDateAndItemFields() {
            String raw = "09" + TX_DATE + "20260907    143025"
                    + "AOINST|ABITEM|ACTERM|CHPROP|BIN|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("09", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("20260907    143025", msg.getReturnDate());
            assertEquals("INST", msg.getInstitutionId());
            assertEquals("ITEM", msg.getItemIdentifier());
            assertEquals("TERM", msg.getTerminalPassword());
            assertEquals("PROP", msg.getItemProperties());
            assertEquals("N", msg.getCancel());
        }

        @Test
        void parsePatronStatus_shouldExtractPatronFields() {
            String raw = "23" + TX_DATE + "AOINST|AAPATRON|ACTERM|ADPATPW|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("23", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("INST", msg.getInstitutionId());
            assertEquals("PATRON", msg.getPatronIdentifier());
            assertEquals("TERM", msg.getTerminalPassword());
            assertEquals("PATPW", msg.getPatronPassword());
        }

        @Test
        void parseScStatus_shouldExtractInstitutionOnly() {
            String raw = "93" + TX_DATE + "AOINST|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("93", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("INST", msg.getInstitutionId());
        }

        @Test
        void parseUnknownCode_shouldNotThrowAndLeaveFieldsNull() {
            Sip2Message msg = Sip2Message.parse("99something");

            assertEquals("99", msg.getCode());
            assertNull(msg.getInstitutionId());
            assertNull(msg.getPatronIdentifier());
        }

        @Test
        void parseShortRaw_shouldReturnEmptyTransactionDateWithoutCrash() {
            // 仅有 code，长度不足以截取 transactionDate，应返回 "" 而非抛异常
            Sip2Message msg = Sip2Message.parse("23");

            assertEquals("23", msg.getCode());
            assertEquals("", msg.getTransactionDate());
        }

        @Test
        void extractVar_shouldStopAtCarriageReturn() {
            // 字段以 \r 而非 | 结尾
            String raw = "23" + TX_DATE + "AOINST\rAAPATRON|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("INST", msg.getInstitutionId());
        }
    }

    // ==================== 构建 ====================

    @Nested
    @DisplayName("build 响应构建")
    class Build {

        @Test
        void buildAcsStatus_shouldUseConfiguredInstitutionOrDefault() {
            Sip2Message msg = Sip2Message.builder().institutionId("MYLIB").build();

            String result = msg.buildAcsStatus();

            assertTrue(result.startsWith("98"), "应以 98 开头");
            assertTrue(result.contains("AOMYLIB|"), "应包含机构ID");
            assertTrue(result.contains("AMLibrary System|"));
            assertTrue(result.endsWith("\r"), "应以 CR 结尾");
        }

        @Test
        void buildAcsStatus_nullInstitution_shouldFallbackToDefault() {
            Sip2Message msg = Sip2Message.builder().build();

            String result = msg.buildAcsStatus();

            assertTrue(result.contains("AOLIB001|"));
        }

        @Test
        void buildCheckoutResponse_success_shouldNotContainFailureMessage() {
            Sip2Message msg = Sip2Message.builder()
                    .patronIdentifier("PATRON")
                    .itemIdentifier("ITEM")
                    .build();

            String result = msg.buildCheckoutResponse(true, "Title", "20260907    143025");

            assertTrue(result.startsWith("29"));
            assertTrue(result.contains("AAPATRON|"));
            assertTrue(result.contains("ABITEM|"));
            assertTrue(result.contains("AJTitle|"));
            assertTrue(result.contains("AH20260907    143025|"));
            assertFalse(result.contains("AF"), "成功响应不应包含失败消息");
            assertTrue(result.endsWith("\r"));
        }

        @Test
        void buildCheckoutResponse_failure_shouldContainFailureMessage() {
            Sip2Message msg = Sip2Message.builder()
                    .patronIdentifier("PATRON")
                    .itemIdentifier("ITEM")
                    .build();

            String result = msg.buildCheckoutResponse(false, "Title", "20260907    143025");

            assertTrue(result.contains("AFCheckout failed|"));
        }

        @Test
        void buildCheckinResponse_successAndFailure_shouldDifferByMessage() {
            Sip2Message msg = Sip2Message.builder().itemIdentifier("ITEM").build();

            String ok = msg.buildCheckinResponse(true, "Title");
            String fail = msg.buildCheckinResponse(false, "Title");

            assertTrue(ok.startsWith("09"));
            assertTrue(ok.contains("AJTitle|"));
            assertFalse(ok.contains("AF"));
            assertTrue(fail.contains("AFCheckin failed|"));
        }

        @Test
        void buildPatronStatusResponse_validAndInvalid_shouldDiffer() {
            Sip2Message msg = Sip2Message.builder().patronIdentifier("PATRON").build();

            String valid = msg.buildPatronStatusResponse(true, "张三", 1);
            String invalid = msg.buildPatronStatusResponse(false, "张三", 1);

            assertTrue(valid.startsWith("24"));
            assertTrue(valid.contains("AE张三|"));
            assertTrue(valid.contains("BLY|"));
            assertTrue(valid.contains("CQY|"));
            assertTrue(invalid.contains("Y00"));
            assertTrue(invalid.contains("BLN|"));
            assertTrue(invalid.contains("CQN|"));
        }

        @Test
        void buildItemInformationResponse_availableAndUnavailable_shouldDiffer() {
            Sip2Message msg = Sip2Message.builder().itemIdentifier("ITEM").build();

            String avail = msg.buildItemInformationResponse(true, "Title", "Author");
            String unavail = msg.buildItemInformationResponse(false, "Title", "Author");

            assertTrue(avail.startsWith("18"));
            assertTrue(avail.contains("ABITEM|"));
            assertTrue(avail.contains("AJTitle|"));
            assertTrue(avail.contains("BDAuthor|"));
            // "18"(2) + transactionDate(18) = 20，状态位在 index 20
            assertEquals('1', avail.charAt(20));
            assertEquals('0', unavail.charAt(20));
        }
    }

    // ==================== getTransactionDate 兜底 ====================

    @Nested
    @DisplayName("getTransactionDate 兜底")
    class TransactionDateFallback {

        @Test
        void nullTransactionDate_shouldReturnCurrentTimeFormatted() {
            Sip2Message msg = Sip2Message.builder().build();

            String date = msg.getTransactionDate();

            assertNotNull(date);
            // 格式 yyyyMMdd    HHmmss：8位数字 + 4个空格 + 6位数字 = 18
            assertEquals(18, date.length());
            assertTrue(date.matches("\\d{8}    \\d{6}"),
                    "应匹配 SIP2 日期格式(含4个空格), 实际: " + date);
        }

        @Test
        void setTransactionDate_shouldReturnExactValue() {
            Sip2Message msg = Sip2Message.builder().transactionDate(TX_DATE).build();

            assertEquals(TX_DATE, msg.getTransactionDate());
        }
    }
}
