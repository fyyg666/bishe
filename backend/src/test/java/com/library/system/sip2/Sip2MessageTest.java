package com.library.system.sip2;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SIP2 消息解析与构建单元测试
 * <p>
 * 覆盖目标：Sip2Message 是 SIP2 协议（图书自助设备互联标准）的核心解析器，
 * 解析外部设备传入的字符串消息。若解析逻辑回归（字段截取错位、标签未识别），
 * 将导致设备无法识别读者、无法完成借还、误判有效性，属业务关键且涉及
 * 外部输入解析的高风险路径。本测试覆盖各消息类型的字段提取与边界条件。
 * </p>
 */
@DisplayName("Sip2Message SIP2协议消息解析与构建单元测试")
class Sip2MessageTest extends BaseTest {

    // SIP2 日期格式：yyyyMMdd    HHmmss（注意中间4个空格）
    private static final String SAMPLE_TX_DATE = "20260101    120000";
    // 18位长度，含前导code 2位
    private static final String SAMPLE_TX_DATE_FROM_INDEX2 = "20260101    120000";

    // ==================== parse 方法 ====================

    @Nested
    @DisplayName("parse 各消息类型解析")
    class ParseTests {

        @Test
        @DisplayName("code=23 Patron Status Request - 应正确解析交易日期、机构ID、读者ID")
        void parse_patronStatusRequest_shouldParseAllFields() {
            String raw = "23" + SAMPLE_TX_DATE_FROM_INDEX2
                    + "AOInst001|AA12345|ACpwd-term|ADpwd-patron|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("23", msg.getCode());
            assertEquals(SAMPLE_TX_DATE_FROM_INDEX2, msg.getTransactionDate());
            assertEquals("Inst001", msg.getInstitutionId());
            assertEquals("12345", msg.getPatronIdentifier());
            assertEquals("pwd-term", msg.getTerminalPassword());
            assertEquals("pwd-patron", msg.getPatronPassword());
        }

        @Test
        @DisplayName("code=35 End Session - 应正确解析关键字段")
        void parse_endSession_shouldParseAllFields() {
            String raw = "35" + SAMPLE_TX_DATE_FROM_INDEX2
                    + "AOInst001|AA12345|ACterm-pwd|ADpatron-pwd|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("35", msg.getCode());
            assertEquals(SAMPLE_TX_DATE_FROM_INDEX2, msg.getTransactionDate());
            assertEquals("Inst001", msg.getInstitutionId());
            assertEquals("12345", msg.getPatronIdentifier());
        }

        @Test
        @DisplayName("code=63 Patron Information - 应正确解析字段")
        void parse_patronInformation_shouldParseAllFields() {
            String raw = "63" + SAMPLE_TX_DATE_FROM_INDEX2
                    + "AOInst001|AA12345|ACterm|ADpatron|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("63", msg.getCode());
            assertEquals(SAMPLE_TX_DATE_FROM_INDEX2, msg.getTransactionDate());
            assertEquals("Inst001", msg.getInstitutionId());
            assertEquals("12345", msg.getPatronIdentifier());
        }

        @Test
        @DisplayName("code=09 Checkin - 应解析returnDate及itemIdentifier")
        void parse_checkin_shouldParseReturnDateAndItem() {
            String returnDate = "20260102    130000";
            // raw: code(2) + txDate(18) + returnDate(18) + ...
            String raw = "09" + SAMPLE_TX_DATE_FROM_INDEX2 + returnDate
                    + "AOInst001|ABitem001|ACterm|CHprops|BIn|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("09", msg.getCode());
            assertEquals(SAMPLE_TX_DATE_FROM_INDEX2, msg.getTransactionDate());
            assertEquals(returnDate, msg.getReturnDate());
            assertEquals("Inst001", msg.getInstitutionId());
            assertEquals("item001", msg.getItemIdentifier());
            assertEquals("term", msg.getTerminalPassword());
            assertEquals("props", msg.getItemProperties());
            assertEquals("n", msg.getCancel());
        }

        @Test
        @DisplayName("code=29 Checkout - 应解析nbDueDate及magneticMedia等附加字段")
        void parse_checkout_shouldParseDueDateAndMagneticMedia() {
            String dueDate = "20260115    235959";
            // raw: code(2) + txDate(18) + nbDueDate(18) + ...
            String raw = "29" + SAMPLE_TX_DATE_FROM_INDEX2 + dueDate
                    + "AOInst001|AA12345|ABitem001|ACterm|ADpatron|CHprops|BOy|BIn|BVY|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("29", msg.getCode());
            assertEquals(SAMPLE_TX_DATE_FROM_INDEX2, msg.getTransactionDate());
            assertEquals(dueDate, msg.getNbDueDate());
            assertEquals("Inst001", msg.getInstitutionId());
            assertEquals("12345", msg.getPatronIdentifier());
            assertEquals("item001", msg.getItemIdentifier());
            assertEquals("props", msg.getItemProperties());
            assertEquals("y", msg.getFeeAcknowledged());
            assertEquals("n", msg.getCancel());
            assertEquals("Y", msg.getMagneticMedia());
        }

        @Test
        @DisplayName("code=17 Item Information - 应解析itemIdentifier")
        void parse_itemInformation_shouldParseItemIdentifier() {
            String raw = "17" + SAMPLE_TX_DATE_FROM_INDEX2
                    + "AOInst001|ABitem001|ACterm|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("17", msg.getCode());
            assertEquals(SAMPLE_TX_DATE_FROM_INDEX2, msg.getTransactionDate());
            assertEquals("item001", msg.getItemIdentifier());
        }

        @Test
        @DisplayName("code=93 SC Status - 应仅解析institutionId")
        void parse_scStatus_shouldParseInstitutionId() {
            String raw = "93" + SAMPLE_TX_DATE_FROM_INDEX2
                    + "AOInst001|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("93", msg.getCode());
            assertEquals(SAMPLE_TX_DATE_FROM_INDEX2, msg.getTransactionDate());
            assertEquals("Inst001", msg.getInstitutionId());
        }

        @Test
        @DisplayName("未知code - 应仅设置code字段，不解析其他字段")
        void parse_unknownCode_shouldOnlySetCode() {
            String raw = "99unknownformat";
            Sip2Message msg = Sip2Message.parse(raw);
            assertEquals("99", msg.getCode());
            // 未匹配任何解析分支，其他字段保持默认（null）
            assertNull(msg.getInstitutionId());
            assertNull(msg.getPatronIdentifier());
        }

        @Test
        @DisplayName("消息长度不足18位 - transactionDate应返回空字符串（边界条件）")
        void parse_shortMessage_shouldReturnEmptyTransactionDate() {
            // raw长度=5 < start+length = 2+18 = 20
            Sip2Message msg = Sip2Message.parse("23abc");
            assertEquals("23", msg.getCode());
            assertEquals("", msg.getTransactionDate());
        }

        @Test
        @DisplayName("缺失某个标签 - 该字段返回空字符串，不影响其他字段")
        void parse_missingTag_shouldReturnEmptyForMissingField() {
            // 仅提供AO机构ID，缺失AA读者ID
            String raw = "23" + SAMPLE_TX_DATE_FROM_INDEX2 + "AOInst001|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("Inst001", msg.getInstitutionId());
            assertEquals("", msg.getPatronIdentifier());
            assertEquals("", msg.getTerminalPassword());
        }

        @Test
        @DisplayName("标签以\\r分隔（行尾CR） - extractVar应正确识别字段终止")
        void parse_tagTerminatedByCR_shouldExtractUntilCR() {
            // 末尾使用 \r 而非 | 作为分隔符
            String raw = "23" + SAMPLE_TX_DATE_FROM_INDEX2 + "AOInst001\r";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("Inst001", msg.getInstitutionId());
        }

        @Test
        @DisplayName("code=09 Checkin 但消息长度不足（缺returnDate位置）- returnDate应为空")
        void parse_checkin_missingReturnDate_shouldReturnEmpty() {
            // raw长度=2(code)+18(txDate)+7("AOI|ABi|")=27，不足38(=20+18)
            // extract(raw, 20, 18) 因 raw.length() < 38 返回空串
            String raw = "09" + SAMPLE_TX_DATE_FROM_INDEX2 + "AOI|ABi|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("09", msg.getCode());
            assertEquals(SAMPLE_TX_DATE_FROM_INDEX2, msg.getTransactionDate());
            assertEquals("", msg.getReturnDate());
            // AO/AB仍能正确解析
            assertEquals("I", msg.getInstitutionId());
            assertEquals("i", msg.getItemIdentifier());
        }
    }

    // ==================== getTransactionDate 默认值 ====================

    @Nested
    @DisplayName("getTransactionDate 默认时间戳")
    class TransactionDateDefaultTests {

        @Test
        @DisplayName("未设置transactionDate - 应返回当前时间格式化字符串")
        void getTransactionDate_unset_shouldReturnCurrentTimeFormatted() {
            Sip2Message msg = new Sip2Message();
            String date = msg.getTransactionDate();
            assertNotNull(date);
            // 格式 yyyyMMdd    HHmmss，长度18（含4个空格）
            assertEquals(18, date.length());
            assertTrue(date.charAt(8) == ' ', "第9位应为空格");
            assertTrue(date.charAt(9) == ' ', "第10位应为空格");
        }

        @Test
        @DisplayName("已设置transactionDate - 应原样返回，不调用当前时间")
        void getTransactionDate_set_shouldReturnSetValue() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate("20251231    235959")
                    .build();
            assertEquals("20251231    235959", msg.getTransactionDate());
        }
    }

    // ==================== build 响应方法 ====================

    @Nested
    @DisplayName("响应消息构建")
    class BuildResponseTests {

        @Test
        @DisplayName("buildAcsStatus - 应返回98开头，包含默认或自定义institutionId")
        void buildAcsStatus_shouldContainInstitutionId() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(SAMPLE_TX_DATE_FROM_INDEX2)
                    .institutionId("LIB001")
                    .build();

            String response = msg.buildAcsStatus();

            assertTrue(response.startsWith("98" + SAMPLE_TX_DATE_FROM_INDEX2));
            assertTrue(response.contains("AOLIB001|"));
            assertTrue(response.contains("AMLibrary System|"));
            assertTrue(response.endsWith("\r"));
        }

        @Test
        @DisplayName("buildAcsStatus - institutionId为null时使用默认LIB001")
        void buildAcsStatus_nullInstitutionId_shouldUseDefault() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(SAMPLE_TX_DATE_FROM_INDEX2)
                    .build();

            String response = msg.buildAcsStatus();

            assertTrue(response.contains("AOLIB001|"));
        }

        @Test
        @DisplayName("buildCheckoutResponse success=true - 应包含成功标识且无AF失败标识")
        void buildCheckoutResponse_success_shouldContainSuccessFlags() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(SAMPLE_TX_DATE_FROM_INDEX2)
                    .patronIdentifier("p001")
                    .itemIdentifier("i001")
                    .build();

            String response = msg.buildCheckoutResponse(true, "Book Title", "20260201    120000");

            assertTrue(response.startsWith("29" + SAMPLE_TX_DATE_FROM_INDEX2 + "11"));
            assertTrue(response.contains("AAp001|"));
            assertTrue(response.contains("ABi001|"));
            assertTrue(response.contains("AJBook Title|"));
            assertFalse(response.contains("AF"), "成功响应不应包含AF失败标识");
        }

        @Test
        @DisplayName("buildCheckoutResponse success=false - 应包含AF失败标识")
        void buildCheckoutResponse_failure_shouldContainAF() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(SAMPLE_TX_DATE_FROM_INDEX2)
                    .patronIdentifier("p001")
                    .itemIdentifier("i001")
                    .build();

            String response = msg.buildCheckoutResponse(false, "Title", "20260201    120000");

            assertTrue(response.startsWith("29" + SAMPLE_TX_DATE_FROM_INDEX2 + "00"));
            assertTrue(response.contains("AFCheckout failed|"));
        }

        @Test
        @DisplayName("buildPatronStatusResponse valid=true - 应返回000状态与Y标识")
        void buildPatronStatusResponse_valid_shouldContainValidFlags() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(SAMPLE_TX_DATE_FROM_INDEX2)
                    .patronIdentifier("p001")
                    .build();

            String response = msg.buildPatronStatusResponse(true, "张三", 3);

            assertTrue(response.startsWith("24" + SAMPLE_TX_DATE_FROM_INDEX2 + "000"));
            assertTrue(response.contains("AE张三|"));
            assertTrue(response.contains("AAp001|"));
            assertTrue(response.contains("BLY|"));
            assertTrue(response.contains("CQY|"));
        }

        @Test
        @DisplayName("buildPatronStatusResponse valid=false - 应返回Y00状态与N标识")
        void buildPatronStatusResponse_invalid_shouldContainInvalidFlags() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(SAMPLE_TX_DATE_FROM_INDEX2)
                    .patronIdentifier("p002")
                    .build();

            String response = msg.buildPatronStatusResponse(false, "李四", 0);

            assertTrue(response.startsWith("24" + SAMPLE_TX_DATE_FROM_INDEX2 + "Y00"));
            assertTrue(response.contains("BLN|"));
            assertTrue(response.contains("CQN|"));
        }

        @Test
        @DisplayName("buildItemInformationResponse available=true - 应返回1标识")
        void buildItemInformationResponse_available_shouldReturnOne() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(SAMPLE_TX_DATE_FROM_INDEX2)
                    .itemIdentifier("i001")
                    .build();

            String response = msg.buildItemInformationResponse(true, "Title", "Author");

            assertTrue(response.startsWith("18" + SAMPLE_TX_DATE_FROM_INDEX2 + "1"));
            assertTrue(response.contains("ABi001|"));
            assertTrue(response.contains("AJTitle|"));
            assertTrue(response.contains("BDAuthor|"));
        }

        @Test
        @DisplayName("buildItemInformationResponse available=false - 应返回0标识")
        void buildItemInformationResponse_unavailable_shouldReturnZero() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(SAMPLE_TX_DATE_FROM_INDEX2)
                    .itemIdentifier("i001")
                    .build();

            String response = msg.buildItemInformationResponse(false, "Title", "Author");

            assertTrue(response.startsWith("18" + SAMPLE_TX_DATE_FROM_INDEX2 + "0"));
        }

        @Test
        @DisplayName("buildCheckinResponse success=true - 应返回1成功标识")
        void buildCheckinResponse_success_shouldReturnOne() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(SAMPLE_TX_DATE_FROM_INDEX2)
                    .itemIdentifier("i001")
                    .build();

            String response = msg.buildCheckinResponse(true, "Title");

            // buildCheckinResponse 调用 getTransactionDate 两次
            assertTrue(response.startsWith("09" + SAMPLE_TX_DATE_FROM_INDEX2));
            assertFalse(response.contains("AF"));
        }

        @Test
        @DisplayName("buildCheckinResponse success=false - 应包含AF Checkin failed")
        void buildCheckinResponse_failure_shouldContainAF() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(SAMPLE_TX_DATE_FROM_INDEX2)
                    .itemIdentifier("i001")
                    .build();

            String response = msg.buildCheckinResponse(false, "Title");

            assertTrue(response.contains("AFCheckin failed|"));
        }
    }
}
