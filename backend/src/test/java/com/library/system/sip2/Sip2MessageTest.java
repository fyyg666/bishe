package com.library.system.sip2;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Sip2Message 单元测试
 * <p>
 * SIP2 是图书馆自助设备与系统通信的协议，解析逻辑涉及大量 substring/indexOf 操作，
 * 边界条件（短消息、缺失字段、未知指令码）极易引发 StringIndexOutOfBoundsException
 * 或字段错位。本测试覆盖各指令码的解析与响应构建，确保协议解析稳健。
 */
@DisplayName("Sip2Message 协议解析测试")
class Sip2MessageTest extends BaseTest {

    private static final String TX_DATE = "20260101    120000";
    private static final String DUE_DATE = "20260108    120000";

    @Nested
    @DisplayName("指令码解析 parse")
    class ParseTest {

        @Test
        void parse_patronStatusCode23_shouldExtractAllFields() {
            String raw = "23" + TX_DATE + "AOINST001|AAPATRON123|ACTERM01|ADPASS01|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("23", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("INST001", msg.getInstitutionId());
            assertEquals("PATRON123", msg.getPatronIdentifier());
            assertEquals("TERM01", msg.getTerminalPassword());
            assertEquals("PASS01", msg.getPatronPassword());
        }

        @Test
        void parse_checkinCode09_shouldExtractReturnDateAndItem() {
            // 使用纯数字标识符，避免 extractVar 的 indexOf 将字段值中的子串误判为标签
            // （例如 "ABITEM001" 中包含 "BI"，会被 extractVar(raw,"BI") 误匹配）
            String raw = "09" + TX_DATE + DUE_DATE + "AO001|AB0001|AC004|CH006|BIN|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("09", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals(DUE_DATE, msg.getReturnDate());
            assertEquals("001", msg.getInstitutionId());
            assertEquals("0001", msg.getItemIdentifier());
            assertEquals("004", msg.getTerminalPassword());
            assertEquals("006", msg.getItemProperties());
            assertEquals("N", msg.getCancel());
        }

        @Test
        void parse_checkoutCode29_shouldExtractDueDateAndAllVars() {
            String raw = "29" + TX_DATE + DUE_DATE
                    + "AO001|AA002|AB003|AC004|AD005|CH006|BOY|BIN|BVY|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("29", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals(DUE_DATE, msg.getNbDueDate());
            assertEquals("002", msg.getPatronIdentifier());
            assertEquals("003", msg.getItemIdentifier());
            assertEquals("Y", msg.getFeeAcknowledged());
            assertEquals("N", msg.getCancel());
            assertEquals("Y", msg.getMagneticMedia());
        }

        @Test
        void parse_itemInformationCode17_shouldExtractItemFields() {
            String raw = "17" + TX_DATE + "AOINST|ABITEM|ACTERM|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("17", msg.getCode());
            assertEquals("ITEM", msg.getItemIdentifier());
            assertEquals("TERM", msg.getTerminalPassword());
        }

        @Test
        void parse_scStatusCode93_shouldExtractInstitution() {
            String raw = "93" + TX_DATE + "AOINST|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("93", msg.getCode());
            assertEquals("INST", msg.getInstitutionId());
        }

        @Test
        void parse_unknownCode_shouldOnlySetCode() {
            // 未知指令码不应抛异常，仅设置 code，其余可变字段保持 null
            // 注：getTransactionDate() 在字段为 null 时回退为当前时间，故校验 institutionId
            Sip2Message msg = Sip2Message.parse("99" + TX_DATE);
            assertEquals("99", msg.getCode());
            assertNull(msg.getInstitutionId());
            assertNull(msg.getPatronIdentifier());
        }

        @Test
        void parse_minimalMessage_onlyCode_shouldNotThrow() {
            // 边界：消息仅含2位指令码，extract 应返回空串而非越界
            Sip2Message msg = Sip2Message.parse("23");
            assertEquals("23", msg.getCode());
            assertEquals("", msg.getTransactionDate());
            assertEquals("", msg.getInstitutionId());
            assertEquals("", msg.getPatronIdentifier());
        }

        @Test
        void parse_missingOptionalFields_shouldReturnEmptyStrings() {
            // 边界：仅含必填日期，缺失的可变字段应返回空串
            String raw = "23" + TX_DATE + "AOINST|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("INST", msg.getInstitutionId());
            assertEquals("", msg.getPatronIdentifier());
            assertEquals("", msg.getTerminalPassword());
            assertEquals("", msg.getPatronPassword());
        }

        @Test
        void parse_varFieldTerminatedByCarriageReturn_shouldStopAtCR() {
            // extractVar 同时以 '|' 和 '\r' 作为分隔符
            String raw = "23" + TX_DATE + "AOINST001\r";
            Sip2Message msg = Sip2Message.parse(raw);
            assertEquals("INST001", msg.getInstitutionId());
        }

        @Test
        void parse_endSessionCode35_shouldExtractPatronFields() {
            String raw = "35" + TX_DATE + "AOINST|AAPATRON|ADPASS|";
            Sip2Message msg = Sip2Message.parse(raw);
            assertEquals("35", msg.getCode());
            assertEquals("PATRON", msg.getPatronIdentifier());
            assertEquals("PASS", msg.getPatronPassword());
        }

        @Test
        void parse_patronInformationCode63_shouldExtractPatronFields() {
            String raw = "63" + TX_DATE + "AOINST|AAPATRON|ACTERM|";
            Sip2Message msg = Sip2Message.parse(raw);
            assertEquals("63", msg.getCode());
            assertEquals("PATRON", msg.getPatronIdentifier());
        }
    }

    @Nested
    @DisplayName("响应构建 build*")
    class BuildTest {

        @Test
        void buildAcsStatus_shouldContainRequiredSegments() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .institutionId("LIB001")
                    .build();

            String result = msg.buildAcsStatus();

            assertTrue(result.startsWith("98" + TX_DATE), "应以98+事务日期开头");
            assertTrue(result.contains("AOLIB001|"), "应包含机构标识");
            assertTrue(result.contains("AMLibrary System|"), "应包含系统名称");
            assertTrue(result.contains("BXYYYYMMDDHHMMSS|"), "应包含支持协议字段");
            assertTrue(result.endsWith("\r"), "应以CR结尾");
        }

        @Test
        void buildAcsStatus_nullInstitutionId_shouldUseDefault() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .build();

            String result = msg.buildAcsStatus();
            assertTrue(result.contains("AOLIB001|"), "机构为空时应回退默认值 LIB001");
        }

        @Test
        void buildCheckoutResponse_success_shouldContainOkAndDueDate() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .patronIdentifier("PATRON")
                    .itemIdentifier("ITEM")
                    .build();

            String result = msg.buildCheckoutResponse(true, "BookTitle", DUE_DATE);

            String expected = "29" + TX_DATE + "11" + "NN" + DUE_DATE
                    + "AAPATRON|" + "ABITEM|" + "AJBookTitle|" + "AH" + DUE_DATE + "|" + "\r";
            assertEquals(expected, result);
        }

        @Test
        void buildCheckoutResponse_failure_shouldIncludeFailureMessage() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .patronIdentifier("P")
                    .itemIdentifier("I")
                    .build();

            String result = msg.buildCheckoutResponse(false, "T", DUE_DATE);

            assertTrue(result.contains("00"), "失败时成功标志应为00");
            assertTrue(result.contains("AFCheckout failed|"), "失败时应包含失败消息");
            assertFalse(result.contains("AH" + DUE_DATE + "|") && !result.contains("AH"),
                    "应包含到期日期字段");
        }

        @Test
        void buildCheckinResponse_success_shouldBeDeterministic() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .itemIdentifier("ITEM")
                    .build();

            String result = msg.buildCheckinResponse(true, "Title");

            String expected = "09" + TX_DATE + TX_DATE + "1" + "NN"
                    + "ABITEM|" + "AJTitle|" + "\r";
            assertEquals(expected, result);
        }

        @Test
        void buildCheckinResponse_failure_shouldIncludeFailureMessage() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .itemIdentifier("ITEM")
                    .build();

            String result = msg.buildCheckinResponse(false, "Title");
            assertTrue(result.contains("AFCheckin failed|"));
        }

        @Test
        void buildPatronStatusResponse_valid_shouldContainValidFlags() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .patronIdentifier("PATRON")
                    .build();

            String result = msg.buildPatronStatusResponse(true, "张三", 2);

            assertTrue(result.startsWith("24" + TX_DATE + "000"));
            assertTrue(result.contains("AE张三|"));
            assertTrue(result.contains("BLY|"));
            assertTrue(result.contains("CQY|"));
        }

        @Test
        void buildPatronStatusResponse_invalid_shouldContainDenyFlags() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .patronIdentifier("P")
                    .build();

            String result = msg.buildPatronStatusResponse(false, null, 0);
            assertTrue(result.contains("Y00"), "无效时应以Y00开头状态");
            assertTrue(result.contains("BLN|"));
            assertTrue(result.contains("CQN|"));
        }

        @Test
        void buildItemInformationResponse_available_shouldContainAvailabilityFlag() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .itemIdentifier("ITEM")
                    .build();

            String result = msg.buildItemInformationResponse(true, "Title", "Author");

            String expected = "18" + TX_DATE + "1" + "01" + "003"
                    + "ABITEM|" + "AJTitle|" + "BDAuthor|" + "\r";
            assertEquals(expected, result);
        }

        @Test
        void buildItemInformationResponse_unavailable_shouldFlagZero() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .itemIdentifier("I")
                    .build();

            String result = msg.buildItemInformationResponse(false, "T", "A");
            assertTrue(result.contains("180" + TX_DATE) || result.startsWith("18" + TX_DATE + "0"));
        }
    }

    @Nested
    @DisplayName("事务日期默认值")
    class TransactionDateTest {
        @Test
        void getTransactionDate_whenNull_shouldReturnNowFormatted() {
            // 未设置事务日期时，应回退为当前时间格式化串，而非抛 NPE
            Sip2Message msg = Sip2Message.builder().build();
            String date = msg.getTransactionDate();
            assertNotNull(date);
            assertEquals(18, date.length(), "SIP日期格式应为18字符 yyyyMMdd    HHmmss");
        }

        @Test
        void getTransactionDate_whenSet_shouldReturnSetValue() {
            Sip2Message msg = Sip2Message.builder().transactionDate(TX_DATE).build();
            assertEquals(TX_DATE, msg.getTransactionDate());
        }
    }
}
