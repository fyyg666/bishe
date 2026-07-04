package com.library.system.sip2;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SIP2 协议消息解析/构建单元测试
 * <p>
 * Sip2ServerHandler 直接调用 {@link Sip2Message#parse(String)} 解析来自自助设备的原始报文，
 * 并调用 build* 方法构造响应。解析逻辑使用 substring/indexOf，对长度和字段定界符（| 与 \r）
 * 极其敏感，回归将导致借还/读者状态查询全线失败，属业务关键解析路径。
 * </p>
 */
@DisplayName("Sip2Message 协议解析与构建测试")
class Sip2MessageTest extends BaseTest {

    /** 构造一段符合 SIP2 固定头长度（前2位code + 18位transactionDate）的报文前缀。 */
    private static final String TX_DATE = "20260101    120000";

    @Nested
    @DisplayName("parse - 字段定界符解析")
    class ParseVariableFieldTests {

        @Test
        void parse_patronStatus_shouldExtractAoAaAcAd() {
            String raw = "23" + TX_DATE
                    + "AO" + "LIB001" + "|"
                    + "AA" + "PATRON01" + "|"
                    + "AC" + "TERM-PWD" + "|"
                    + "AD" + "PATRON-PWD" + "|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("23", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("PATRON01", msg.getPatronIdentifier());
            assertEquals("TERM-PWD", msg.getTerminalPassword());
            assertEquals("PATRON-PWD", msg.getPatronPassword());
        }

        @Test
        void parse_checkout_shouldExtractAllCheckoutFields() {
            String raw = "29" + TX_DATE
                    + "N" + "N"          // SC 2位 (renewalAllowed + noBlock)
                    + "20260101    120000" // nbDueDate (18)
                    + "AO" + "LIB001" + "|"
                    + "AA" + "PATRON01" + "|"
                    + "AB" + "ITEM0001" + "|"
                    + "AC" + "TERM-PWD" + "|"
                    + "AD" + "PATRON-PWD" + "|"
                    + "CH" + "PROP-X" + "|"
                    + "BO" + "Y" + "|"
                    + "BI" + "N" + "|"
                    + "BV" + "M" + "|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("29", msg.getCode());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("PATRON01", msg.getPatronIdentifier());
            assertEquals("ITEM0001", msg.getItemIdentifier());
            assertEquals("TERM-PWD", msg.getTerminalPassword());
            assertEquals("PATRON-PWD", msg.getPatronPassword());
            assertEquals("PROP-X", msg.getItemProperties());
            assertEquals("Y", msg.getFeeAcknowledged());
            assertEquals("N", msg.getCancel());
            assertEquals("M", msg.getMagneticMedia());
        }

        @Test
        void parse_checkin_shouldExtractReturnDateAndItemFields() {
            String returnDate = "20260101    130000";
            String raw = "09" + TX_DATE + returnDate
                    + "AO" + "LIB001" + "|"
                    + "AB" + "ITEM0001" + "|"
                    + "AC" + "TERM-PWD" + "|"
                    + "CH" + "PROP-X" + "|"
                    + "BI" + "N" + "|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("09", msg.getCode());
            assertEquals(returnDate, msg.getReturnDate());
            assertEquals("ITEM0001", msg.getItemIdentifier());
            assertEquals("PROP-X", msg.getItemProperties());
            assertEquals("N", msg.getCancel());
        }

        @Test
        void parse_unknownCode_shouldOnlySetCodeAndNotThrow() {
            // 未知 code 走 default 分支，不应抛异常，仅设置 code
            Sip2Message msg = Sip2Message.parse("99XYZ");
            assertEquals("99", msg.getCode());
        }

        @Test
        void parse_varFieldTerminatedByCarriageReturn_shouldStopAtCR() {
            // extractVar 同时识别 '|' 与 '\r' 作为定界符，验证 \r 边界
            String raw = "23" + TX_DATE
                    + "AA" + "PATRON-CR" + "\r"
                    + "AO" + "LIB001" + "|";

            Sip2Message msg = Sip2Message.parse(raw);
            assertEquals("PATRON-CR", msg.getPatronIdentifier());
        }

        @Test
        void parse_missingVarField_shouldReturnEmptyString() {
            // 报文中未出现某标签时，extractVar 返回空串而非null
            String raw = "23" + TX_DATE + "AO" + "LIB001" + "|";

            Sip2Message msg = Sip2Message.parse(raw);
            assertEquals("", msg.getPatronIdentifier());
            assertEquals("", msg.getPatronPassword());
        }
    }

    @Nested
    @DisplayName("extract - 固定长度截取边界")
    class ExtractFixedLengthTests {

        @Test
        void parse_rawShorterThanExpected_shouldReturnEmptyForFixedFields() {
            // 报文长度不足以截取 18 位 transactionDate，应返回空串而非抛越界异常
            Sip2Message msg = Sip2Message.parse("23short");
            assertEquals("23", msg.getCode());
            assertEquals("", msg.getTransactionDate());
        }
    }

    @Nested
    @DisplayName("buildXxxResponse - 响应构建")
    class BuildResponseTests {

        @Test
        void buildCheckoutResponse_success_shouldContainSuccessMarkerAndItemFields() {
            Sip2Message msg = Sip2Message.builder()
                    .patronIdentifier("PATRON01")
                    .itemIdentifier("ITEM0001")
                    .build();

            String resp = msg.buildCheckoutResponse(true, "Book Title", "20260101    120000");

            assertTrue(resp.startsWith("29"), "响应应以code 29开头");
            assertTrue(resp.contains("11"), "成功响应应包含 11 标记");
            assertTrue(resp.contains("AAPATRON01|"));
            assertTrue(resp.contains("ABITEM0001|"));
            assertTrue(resp.contains("AJBook Title|"));
            assertTrue(resp.contains("AH20260101    120000|"));
            assertTrue(!resp.contains("AF"), "成功响应不应包含失败消息 AF");
        }

        @Test
        void buildCheckoutResponse_failure_shouldContainFailureMessage() {
            Sip2Message msg = Sip2Message.builder()
                    .patronIdentifier("PATRON01")
                    .itemIdentifier("ITEM0001")
                    .build();

            String resp = msg.buildCheckoutResponse(false, "Book Title", "20260101    120000");

            assertTrue(resp.contains("00"), "失败响应应包含 00 标记");
            assertTrue(resp.contains("AFCheckout failed|"), "失败响应应包含 AF 失败消息");
        }

        @Test
        void buildPatronStatusResponse_valid_shouldContainValidMarkers() {
            Sip2Message msg = Sip2Message.builder()
                    .patronIdentifier("PATRON01")
                    .build();

            String resp = msg.buildPatronStatusResponse(true, "张三", 2);

            assertTrue(resp.startsWith("24"));
            assertTrue(resp.contains("000"), "valid=true 时状态码应为 000");
            assertTrue(resp.contains("AE张三|"));
            assertTrue(resp.contains("BLY|"));
            assertTrue(resp.contains("CQY|"));
        }

        @Test
        void buildPatronStatusResponse_invalid_shouldContainDenyMarkers() {
            Sip2Message msg = Sip2Message.builder()
                    .patronIdentifier("PATRON01")
                    .build();

            String resp = msg.buildPatronStatusResponse(false, "", 0);

            assertTrue(resp.contains("Y00"), "valid=false 时状态码应以 Y 开头");
            assertTrue(resp.contains("BLN|"));
            assertTrue(resp.contains("CQN|"));
        }

        @Test
        void buildItemInformationResponse_shouldContainAvailabilityAndMetadata() {
            Sip2Message msg = Sip2Message.builder()
                    .itemIdentifier("ITEM0001")
                    .build();

            String resp = msg.buildItemInformationResponse(true, "Book Title", "Author Name");

            assertTrue(resp.startsWith("18"));
            assertTrue(resp.contains("1"), "available=true 时应有可用标记");
            assertTrue(resp.contains("ABITEM0001|"));
            assertTrue(resp.contains("AJBook Title|"));
            assertTrue(resp.contains("BDAuthor Name|"));
        }

        @Test
        void buildAcsStatus_shouldContainInstitutionIdOrDefault() {
            Sip2Message msg = Sip2Message.builder().build();
            String resp = msg.buildAcsStatus();
            assertTrue(resp.startsWith("98"));
            // institutionId 为 null 时使用默认 LIB001
            assertTrue(resp.contains("AOLIB001|"));
            assertTrue(resp.contains("AMLibrary System|"));
        }
    }

    @Nested
    @DisplayName("getTransactionDate - 默认值生成")
    class TransactionDateDefaultTests {

        @Test
        void getTransactionDate_whenNull_shouldGenerateNowTimestamp() {
            Sip2Message msg = Sip2Message.builder().build();
            // 未显式设置时应回填当前时间，确保响应报文头合法
            String date = msg.getTransactionDate();
            assertNotNull(date);
            assertEquals(18, date.length(), "SIP2 时间戳固定为18字符 yyyyMMdd    HHmmss");
        }
    }
}
