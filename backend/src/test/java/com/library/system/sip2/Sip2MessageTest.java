package com.library.system.sip2;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SIP2 协议消息解析与构建测试
 * <p>
 * SIP2 是自助设备(SC)与图书馆系统(ACS)之间的二进制文本协议，解析逻辑直接影响
 * 借还书终端的可用性。本测试锁固定长字段截取、变量字段(双字母标签)提取、
 * 缺失标签、未知命令码等关键路径。
 */
@DisplayName("Sip2Message 协议解析与构建测试")
class Sip2MessageTest extends BaseTest {

    /** SIP2 事务时间格式 yyyyMMdd    HHmmss，固定18字符 */
    private static final String TX_DATE = "20260101    120000";

    @Nested
    @DisplayName("命令码解析")
    class ParseTests {

        @Test
        @DisplayName("23-读者状态请求应正确解析固定字段与变量字段")
        void parse_patronStatus_shouldExtractFields() {
            String raw = "23" + TX_DATE + "AOINST001|AAPATRON123|ACTERM|ADPASS|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("23", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("INST001", msg.getInstitutionId());
            assertEquals("PATRON123", msg.getPatronIdentifier());
            assertEquals("TERM", msg.getTerminalPassword());
            assertEquals("PASS", msg.getPatronPassword());
        }

        @Test
        @DisplayName("29-借出请求应解析nbDueDate及全部变量字段")
        void parse_checkout_shouldExtractDueDateAndVars() {
            String nbDueDate = "20260115    120000";
            String raw = "29" + TX_DATE + nbDueDate
                    + "AOINST|AAR1|ABBK001|ACTERM|ADPASS|CHPROP|BOY|BIN|BV001|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("29", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals(nbDueDate, msg.getNbDueDate());
            assertEquals("INST", msg.getInstitutionId());
            assertEquals("R1", msg.getPatronIdentifier());
            assertEquals("BK001", msg.getItemIdentifier());
            assertEquals("TERM", msg.getTerminalPassword());
            assertEquals("PASS", msg.getPatronPassword());
            assertEquals("PROP", msg.getItemProperties());
            assertEquals("Y", msg.getFeeAcknowledged());
            assertEquals("N", msg.getCancel());
            assertEquals("001", msg.getMagneticMedia());
        }

        @Test
        @DisplayName("09-归还请求应解析returnDate")
        void parse_checkin_shouldExtractReturnDate() {
            String returnDate = "20260110    090000";
            String raw = "09" + TX_DATE + returnDate
                    + "AOINST|ABBK001|ACTERM|CHPROP|BIN|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("09", msg.getCode());
            assertEquals(returnDate, msg.getReturnDate());
            assertEquals("BK001", msg.getItemIdentifier());
            assertEquals("PROP", msg.getItemProperties());
            assertEquals("N", msg.getCancel());
        }

        @Test
        @DisplayName("93-SC状态请求应仅解析事务时间与机构ID")
        void parse_scStatus_shouldExtractMinimal() {
            String raw = "93" + TX_DATE + "AOINST|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("93", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("INST", msg.getInstitutionId());
            assertNull(msg.getPatronIdentifier());
        }

        @Test
        @DisplayName("未知命令码应只设置code不抛异常")
        void parse_unknownCode_shouldNotThrow() {
            Sip2Message msg = Sip2Message.parse("99" + TX_DATE + "AOINST|");

            assertEquals("99", msg.getCode());
            assertNull(msg.getInstitutionId());
        }

        @Test
        @DisplayName("缺失的变量标签应返回空串而非null")
        void parse_missingTag_shouldReturnEmptyString() {
            String raw = "23" + TX_DATE + "AOINST|AAPATRON|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("INST", msg.getInstitutionId());
            assertEquals("PATRON", msg.getPatronIdentifier());
            assertEquals("", msg.getTerminalPassword());
            assertEquals("", msg.getPatronPassword());
        }

        @Test
        @DisplayName("变量字段以回车分隔时应在回车处截断")
        void parse_varTerminatedByCr_shouldStopAtCr() {
            String raw = "23" + TX_DATE + "AOINST\rAAPATRON|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("INST", msg.getInstitutionId());
            assertEquals("PATRON", msg.getPatronIdentifier());
        }
    }

    @Nested
    @DisplayName("响应消息构建")
    class BuildTests {

        @Test
        @DisplayName("buildAcsStatus应以98开头并以回车结尾，包含机构ID")
        void buildAcsStatus_shouldHaveExpectedStructure() {
            Sip2Message msg = Sip2Message.builder().institutionId("LIB001").build();

            String result = msg.buildAcsStatus();

            assertTrue(result.startsWith("98"), "应以98开头");
            assertTrue(result.contains("AOLIB001|"), "应包含机构ID字段");
            assertTrue(result.endsWith("\r"), "应以回车结尾");
        }

        @Test
        @DisplayName("buildAcsStatus在机构ID为null时应使用默认LIB001")
        void buildAcsStatus_nullInstitution_shouldUseDefault() {
            Sip2Message msg = Sip2Message.builder().build();

            String result = msg.buildAcsStatus();

            assertTrue(result.contains("AOLIB001|"));
        }

        @Test
        @DisplayName("借出成功响应应包含成功标志且不含AF失败字段")
        void buildCheckoutResponse_success_shouldNotContainFailureField() {
            Sip2Message msg = Sip2Message.builder()
                    .patronIdentifier("P1")
                    .itemIdentifier("I1")
                    .build();

            String result = msg.buildCheckoutResponse(true, "Title", "20260115    120000");

            assertTrue(result.startsWith("29"));
            assertTrue(result.contains("11"), "成功时应有两个1标志");
            assertTrue(result.contains("AAP1|"));
            assertTrue(result.contains("ABI1|"));
            assertTrue(result.contains("AJTitle|"));
            assertFalse(result.contains("AF"), "成功响应不应包含失败字段");
            assertTrue(result.endsWith("\r"));
        }

        @Test
        @DisplayName("借出失败响应应包含AF失败字段")
        void buildCheckoutResponse_failure_shouldContainFailureField() {
            Sip2Message msg = Sip2Message.builder().build();

            String result = msg.buildCheckoutResponse(false, "Title", "20260115    120000");

            assertTrue(result.contains("AF"));
            assertTrue(result.contains("Checkout failed|"));
        }

        @Test
        @DisplayName("归还响应成功时应包含条目与标题且无AF字段")
        void buildCheckinResponse_success_shouldNotContainFailureField() {
            Sip2Message msg = Sip2Message.builder().itemIdentifier("I1").build();

            String result = msg.buildCheckinResponse(true, "Title");

            assertTrue(result.startsWith("09"));
            assertTrue(result.contains("ABI1|"));
            assertTrue(result.contains("AJTitle|"));
            assertFalse(result.contains("AF"));
        }

        @Test
        @DisplayName("读者状态响应-valid时应为000且BL/CQ为Y")
        void buildPatronStatusResponse_valid_shouldHaveValidFlags() {
            Sip2Message msg = Sip2Message.builder().patronIdentifier("P1").build();

            String result = msg.buildPatronStatusResponse(true, "张三", 3);

            assertTrue(result.startsWith("24"));
            assertTrue(result.contains("000"));
            assertTrue(result.contains("AE张三|"));
            assertTrue(result.contains("BLY|"));
            assertTrue(result.contains("CQY|"));
        }

        @Test
        @DisplayName("读者状态响应-invalid时应为Y00且BL/CQ为N")
        void buildPatronStatusResponse_invalid_shouldHaveInvalidFlags() {
            Sip2Message msg = Sip2Message.builder().patronIdentifier("P1").build();

            String result = msg.buildPatronStatusResponse(false, "name", 0);

            assertTrue(result.contains("Y00"));
            assertTrue(result.contains("BLN|"));
            assertTrue(result.contains("CQN|"));
        }

        @Test
        @DisplayName("itemInformation响应-available时应标志1并包含作者")
        void buildItemInformationResponse_available_shouldContainAuthor() {
            Sip2Message msg = Sip2Message.builder().itemIdentifier("I1").build();

            String result = msg.buildItemInformationResponse(true, "Title", "Author");

            assertTrue(result.startsWith("18"));
            assertTrue(result.contains("1"));
            assertTrue(result.contains("ABI1|"));
            assertTrue(result.contains("AJTitle|"));
            assertTrue(result.contains("BDAuthor|"));
        }
    }
}
