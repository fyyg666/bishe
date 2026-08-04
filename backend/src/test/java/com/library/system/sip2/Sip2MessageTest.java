package com.library.system.sip2;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link Sip2Message} 单元测试
 * <p>
 * SIP2 是图书馆自助设备（SC）与服务端（ACS）之间的二进制字符串协议。
 * {@link Sip2Message#parse(String)} 负责解析请求消息，错误的解析会导致借还书、读者状态
 * 查询等核心流程失败。该测试覆盖所有支持的请求码以及边界条件（短消息、未知码），
 * 并验证响应构建方法的格式契约。
 * </p>
 */
@DisplayName("Sip2Message 协议解析与响应构建测试")
class Sip2MessageTest extends BaseTest {

    private static final String TX_DATE = "20240101    120000"; // 18 字符

    // ==================== parse: 各请求码 ====================
    @Nested
    @DisplayName("parse: 各 SIP2 请求码字段抽取")
    class ParseTests {

        @Test
        @DisplayName("23 Patron Status Request: 抽取日期与 AO/AA/AC/AD 字段")
        void parse_patronStatus_shouldExtractAllFields() {
            String raw = "23" + TX_DATE
                    + "AOLIB001|AA12345|ACtermPw|ADpatronPw|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("23", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("12345", msg.getPatronIdentifier());
            assertEquals("termPw", msg.getTerminalPassword());
            assertEquals("patronPw", msg.getPatronPassword());
        }

        @Test
        @DisplayName("35 End Session Request: 抽取日期与 AO/AA/AC/AD 字段")
        void parse_endSession_shouldExtractAllFields() {
            String raw = "35" + TX_DATE
                    + "AOLIB001|AA12345|ACtermPw|ADpatronPw|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("35", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("12345", msg.getPatronIdentifier());
        }

        @Test
        @DisplayName("63 Patron Information Request: 抽取日期与 AO/AA/AC/AD 字段")
        void parse_patronInformation_shouldExtractAllFields() {
            String raw = "63" + TX_DATE
                    + "AOLIB001|AA12345|ACtermPw|ADpatronPw|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("63", msg.getCode());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("12345", msg.getPatronIdentifier());
            assertEquals("patronPw", msg.getPatronPassword());
        }

        @Test
        @DisplayName("09 Checkin Request: 抽取 returnDate 与 AO/AB/AC/CH/BI 字段")
        void parse_checkin_shouldExtractReturnDateAndItemFields() {
            String returnDate = "20240102    150000"; // 18 字符
            String raw = "09" + TX_DATE + returnDate
                    + "AOLIB001|ABitem001|ACtermPw|CHprops|BIY|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("09", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals(returnDate, msg.getReturnDate());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("item001", msg.getItemIdentifier());
            assertEquals("termPw", msg.getTerminalPassword());
            assertEquals("props", msg.getItemProperties());
            assertEquals("Y", msg.getCancel());
        }

        @Test
        @DisplayName("29 Checkout Request: 抽取 nbDueDate 与全部变量字段（含 BV/BO/BI）")
        void parse_checkout_shouldExtractDueDateAndAllVariableFields() {
            String dueDate = "20240115    000000"; // 18 字符
            String raw = "29" + TX_DATE + dueDate
                    + "AOLIB001|AA12345|ABitem001|ACtermPw|ADpatronPw|"
                    + "CHprops|BOY|BIN|BVY|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("29", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals(dueDate, msg.getNbDueDate());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("12345", msg.getPatronIdentifier());
            assertEquals("item001", msg.getItemIdentifier());
            assertEquals("termPw", msg.getTerminalPassword());
            assertEquals("patronPw", msg.getPatronPassword());
            assertEquals("props", msg.getItemProperties());
            assertEquals("Y", msg.getFeeAcknowledged());
            assertEquals("N", msg.getCancel());
            assertEquals("Y", msg.getMagneticMedia());
        }

        @Test
        @DisplayName("17 Item Information Request: 抽取日期与 AO/AB/AC 字段")
        void parse_itemInformation_shouldExtractItemFields() {
            String raw = "17" + TX_DATE
                    + "AOLIB001|ABitem001|ACtermPw|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("17", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("item001", msg.getItemIdentifier());
            assertEquals("termPw", msg.getTerminalPassword());
        }

        @Test
        @DisplayName("93 SC Status Request: 仅抽取日期与 AO 字段")
        void parse_scStatus_shouldExtractOnlyDateAndInstitution() {
            String raw = "93" + TX_DATE + "AOLIB001|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("93", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("LIB001", msg.getInstitutionId());
            assertNull(msg.getPatronIdentifier());
            assertNull(msg.getItemIdentifier());
        }

        @Test
        @DisplayName("未知请求码（如 99）：仅设置 code，其余字段保持 null")
        void parse_unknownCode_shouldOnlySetCode() {
            Sip2Message msg = Sip2Message.parse("99something");
            assertEquals("99", msg.getCode());
            assertNull(msg.getInstitutionId());
            assertNull(msg.getPatronIdentifier());
        }
    }

    // ==================== parse: 边界条件 ====================
    @Nested
    @DisplayName("parse: 边界条件")
    class ParseBoundaryTests {

        @Test
        @DisplayName("消息长度不足以容纳 transactionDate 时返回空字符串而非异常")
        void parse_shortMessage_shouldReturnEmptyDateWithoutThrowing() {
            // 93 + 3 字符 -> 不足以容纳 18 字符日期
            Sip2Message msg = Sip2Message.parse("93abc");
            assertEquals("93", msg.getCode());
            assertEquals("", msg.getTransactionDate());
            assertEquals("", msg.getInstitutionId());
        }

        @Test
        @DisplayName("变量字段缺失对应标签时返回空字符串")
        void parse_missingTags_shouldReturnEmptyStrings() {
            // 93 仅含日期，无 AO 标签
            String raw = "93" + TX_DATE;
            Sip2Message msg = Sip2Message.parse(raw);
            assertEquals("93", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("", msg.getInstitutionId());
        }

        @Test
        @DisplayName("变量字段以回车(\\r)结尾时正确截断")
        void parse_fieldTerminatedByCr_shouldStopAtCr() {
            String raw = "93" + TX_DATE + "AOLIB001\r";
            Sip2Message msg = Sip2Message.parse(raw);
            assertEquals("LIB001", msg.getInstitutionId());
        }
    }

    // ==================== getTransactionDate ====================
    @Nested
    @DisplayName("getTransactionDate: 缺省值兜底")
    class TransactionDateTests {

        @Test
        @DisplayName("transactionDate 为 null 时返回当前时间格式化串")
        void getTransactionDate_null_shouldReturnCurrentTimeFormatted() {
            Sip2Message msg = Sip2Message.builder().code("98").build();
            String date = msg.getTransactionDate();
            assertNotNull(date);
            // 格式 yyyyMMdd    HHmmss，长度为 18
            assertEquals(18, date.length());
        }

        @Test
        @DisplayName("transactionDate 已设置时原样返回")
        void getTransactionDate_set_shouldReturnSetValue() {
            Sip2Message msg = Sip2Message.builder().code("98").transactionDate(TX_DATE).build();
            assertEquals(TX_DATE, msg.getTransactionDate());
        }
    }

    // ==================== 响应构建方法 ====================
    @Nested
    @DisplayName("响应构建方法: 格式契约")
    class ResponseBuilderTests {

        @Test
        @DisplayName("buildAcsStatus: 以 98 开头并包含机构ID")
        void buildAcsStatus_shouldStartWith98AndContainInstitution() {
            Sip2Message msg = Sip2Message.builder()
                    .code("98")
                    .transactionDate(TX_DATE)
                    .institutionId("LIB001")
                    .build();
            String resp = msg.buildAcsStatus();
            assertTrue(resp.startsWith("98" + TX_DATE), "响应应以 98+日期 开头");
            assertTrue(resp.contains("AOLIB001|"), "响应应包含机构ID字段");
            assertTrue(resp.endsWith("\r"), "响应应以\\r结尾");
        }

        @Test
        @DisplayName("buildAcsStatus: institutionId 为 null 时使用默认 LIB001")
        void buildAcsStatus_nullInstitution_shouldUseDefault() {
            Sip2Message msg = Sip2Message.builder()
                    .code("98")
                    .transactionDate(TX_DATE)
                    .build();
            String resp = msg.buildAcsStatus();
            assertTrue(resp.contains("AOLIB001|"));
        }

        @Test
        @DisplayName("buildCheckoutResponse: 成功时包含成功标志与书名/到期日")
        void buildCheckoutResponse_success_shouldContainSuccessFlag() {
            Sip2Message msg = Sip2Message.builder()
                    .code("29")
                    .transactionDate(TX_DATE)
                    .patronIdentifier("12345")
                    .itemIdentifier("item001")
                    .build();
            String resp = msg.buildCheckoutResponse(true, "Book Title", "20240115    000000");
            assertTrue(resp.startsWith("29" + TX_DATE + "11"), "成功响应第3-4位应为11");
            assertTrue(resp.contains("AA12345|"));
            assertTrue(resp.contains("ABitem001|"));
            assertTrue(resp.contains("AJBook Title|"));
            assertFalse(resp.contains("AF"), "成功响应不应包含 AF 失败字段");
        }

        @Test
        @DisplayName("buildCheckoutResponse: 失败时包含 AF Checkout failed 字段")
        void buildCheckoutResponse_failure_shouldContainFailureField() {
            Sip2Message msg = Sip2Message.builder()
                    .code("29")
                    .transactionDate(TX_DATE)
                    .patronIdentifier("12345")
                    .itemIdentifier("item001")
                    .build();
            String resp = msg.buildCheckoutResponse(false, "Title", "20240115    000000");
            assertTrue(resp.startsWith("29" + TX_DATE + "00"), "失败响应第3-4位应为00");
            assertTrue(resp.contains("AF" + "Checkout failed|"), "失败响应应包含 AF 字段");
        }

        @Test
        @DisplayName("buildCheckinResponse: 成功时不包含 AF 字段")
        void buildCheckinResponse_success_shouldNotContainFailureField() {
            Sip2Message msg = Sip2Message.builder()
                    .code("09")
                    .transactionDate(TX_DATE)
                    .itemIdentifier("item001")
                    .build();
            String resp = msg.buildCheckinResponse(true, "Title");
            assertTrue(resp.startsWith("09" + TX_DATE), "响应应以 09+日期 开头");
            assertTrue(resp.contains("ABitem001|"));
            assertTrue(resp.contains("AJTitle|"));
            assertFalse(resp.contains("AF"), "成功响应不应包含 AF 字段");
        }

        @Test
        @DisplayName("buildCheckinResponse: 失败时包含 AF Checkin failed 字段")
        void buildCheckinResponse_failure_shouldContainFailureField() {
            Sip2Message msg = Sip2Message.builder()
                    .code("09")
                    .transactionDate(TX_DATE)
                    .itemIdentifier("item001")
                    .build();
            String resp = msg.buildCheckinResponse(false, "Title");
            assertTrue(resp.contains("AF" + "Checkin failed|"));
        }

        @Test
        @DisplayName("buildPatronStatusResponse: valid=true 时 BL/CQ 为 Y，validity 标志为 000")
        void buildPatronStatusResponse_valid_shouldHaveYFlags() {
            Sip2Message msg = Sip2Message.builder()
                    .code("24")
                    .transactionDate(TX_DATE)
                    .patronIdentifier("12345")
                    .build();
            String resp = msg.buildPatronStatusResponse(true, "张三", 2);
            assertTrue(resp.startsWith("24" + TX_DATE + "000"), "valid=true 时第3-5位应为000");
            assertTrue(resp.contains("AE张三|"));
            assertTrue(resp.contains("AA12345|"));
            assertTrue(resp.contains("BLY|"));
            assertTrue(resp.contains("CQY|"));
        }

        @Test
        @DisplayName("buildPatronStatusResponse: valid=false 时 BL/CQ 为 N，validity 标志为 Y00")
        void buildPatronStatusResponse_invalid_shouldHaveNFlags() {
            Sip2Message msg = Sip2Message.builder()
                    .code("24")
                    .transactionDate(TX_DATE)
                    .patronIdentifier("12345")
                    .build();
            String resp = msg.buildPatronStatusResponse(false, "张三", 0);
            assertTrue(resp.startsWith("24" + TX_DATE + "Y00"), "valid=false 时第3-5位应为Y00");
            assertTrue(resp.contains("BLN|"));
            assertTrue(resp.contains("CQN|"));
        }

        @Test
        @DisplayName("buildItemInformationResponse: available=true 时状态位为1")
        void buildItemInformationResponse_available_shouldHaveStatus1() {
            Sip2Message msg = Sip2Message.builder()
                    .code("18")
                    .transactionDate(TX_DATE)
                    .itemIdentifier("item001")
                    .build();
            String resp = msg.buildItemInformationResponse(true, "Title", "Author");
            assertTrue(resp.startsWith("18" + TX_DATE + "1"), "available=true 时状态位为1");
            assertTrue(resp.contains("ABitem001|"));
            assertTrue(resp.contains("AJTitle|"));
            assertTrue(resp.contains("BDAuthor|"));
        }

        @Test
        @DisplayName("buildItemInformationResponse: available=false 时状态位为0")
        void buildItemInformationResponse_unavailable_shouldHaveStatus0() {
            Sip2Message msg = Sip2Message.builder()
                    .code("18")
                    .transactionDate(TX_DATE)
                    .itemIdentifier("item001")
                    .build();
            String resp = msg.buildItemInformationResponse(false, "Title", "Author");
            assertTrue(resp.startsWith("18" + TX_DATE + "0"), "available=false 时状态位为0");
        }
    }
}
