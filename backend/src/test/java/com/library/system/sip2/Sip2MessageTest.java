package com.library.system.sip2;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Sip2Message 单元测试
 *
 * 覆盖目标：
 * - 验证 SIP2 协议消息解析（自助借还书终端的核心通信协议）
 * - 验证各消息类型的字段抽取（Checkout/Checkin/PatronStatus/ItemInformation 等）
 * - 验证响应构建方法的格式正确性
 *
 * 风险背景：Sip2ServerHandler 直接调用 Sip2Message.parse() 处理来自外部设备的 TCP 消息，
 * 解析错误会导致借/还书数据丢失或归属错误，是业务关键路径上的纯解析逻辑。
 */
@DisplayName("Sip2Message 单元测试")
class Sip2MessageTest extends BaseTest {

    // SIP2 日期格式固定为 18 字符: "yyyyMMdd    HHmmss" (4 空格分隔)
    private static final String TX_DATE = "20260701    120000";
    private static final String DUE_DATE = "20260731    120000";

    // ==================== 消息解析 ====================
    @Nested
    @DisplayName("parse - 消息解析")
    class ParseTests {

        @Test
        @DisplayName("解析 29 (Checkout/借出) 消息 - 应抽取所有字段")
        void parseCheckout_shouldExtractAllFields() {
            // 构造一条标准 SIP2 借出请求
            // 格式: 29 + <transactionDate 18> + <nbDueDate 18> + 变长字段
            String raw = "29" + TX_DATE + DUE_DATE
                    + "AO" + "LIB001" + "|"
                    + "AA" + "CARD123" + "|"
                    + "AB" + "ISBN999" + "|"
                    + "AC" + "TERM_PWD" + "|"
                    + "AD" + "PATRON_PWD" + "|"
                    + "CH" + "ITEM_PROP" + "|"
                    + "BO" + "Y" + "|"
                    + "BI" + "N" + "|"
                    + "BV" + "M" + "|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("29", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals(DUE_DATE, msg.getNbDueDate());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("CARD123", msg.getPatronIdentifier());
            assertEquals("ISBN999", msg.getItemIdentifier());
            assertEquals("TERM_PWD", msg.getTerminalPassword());
            assertEquals("PATRON_PWD", msg.getPatronPassword());
            assertEquals("ITEM_PROP", msg.getItemProperties());
            assertEquals("Y", msg.getFeeAcknowledged());
            assertEquals("N", msg.getCancel());
            assertEquals("M", msg.getMagneticMedia());
        }

        @Test
        @DisplayName("解析 09 (Checkin/归还) 消息 - 应包含 returnDate 字段")
        void parseCheckin_shouldExtractReturnDate() {
            String returnDate = "20260705    150000";
            String raw = "09" + TX_DATE + returnDate
                    + "AO" + "LIB001" + "|"
                    + "AB" + "ISBN999" + "|"
                    + "AC" + "TERM_PWD" + "|"
                    + "CH" + "ITEM_PROP" + "|"
                    + "BI" + "N" + "|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("09", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals(returnDate, msg.getReturnDate());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("ISBN999", msg.getItemIdentifier());
            assertEquals("ITEM_PROP", msg.getItemProperties());
        }

        @Test
        @DisplayName("解析 23 (Patron Status Request) 消息")
        void parsePatronStatus_shouldExtractPatronFields() {
            String raw = "23" + TX_DATE
                    + "AO" + "LIB001" + "|"
                    + "AA" + "CARD123" + "|"
                    + "AC" + "TERM_PWD" + "|"
                    + "AD" + "PATRON_PWD" + "|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("23", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("CARD123", msg.getPatronIdentifier());
            assertEquals("TERM_PWD", msg.getTerminalPassword());
            assertEquals("PATRON_PWD", msg.getPatronPassword());
        }

        @Test
        @DisplayName("解析 93 (SC Status) 消息 - 仅含 transactionDate + institutionId")
        void parseScStatus_shouldExtractMinimalFields() {
            String raw = "93" + TX_DATE + "AO" + "LIB001" + "|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("93", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("LIB001", msg.getInstitutionId());
        }

        @Test
        @DisplayName("解析 17 (Item Information) 消息")
        void parseItemInformation_shouldExtractFields() {
            String raw = "17" + TX_DATE
                    + "AO" + "LIB001" + "|"
                    + "AB" + "ISBN999" + "|"
                    + "AC" + "TERM_PWD" + "|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("17", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("ISBN999", msg.getItemIdentifier());
        }

        @Test
        @DisplayName("解析 35 (End Session) 消息")
        void parseEndSession_shouldExtractFields() {
            String raw = "35" + TX_DATE
                    + "AO" + "LIB001" + "|"
                    + "AA" + "CARD123" + "|"
                    + "AC" + "TERM_PWD" + "|"
                    + "AD" + "PATRON_PWD" + "|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("35", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("CARD123", msg.getPatronIdentifier());
        }

        @Test
        @DisplayName("解析未知 code (如 '99') - 不抛异常，仅设置 code 字段")
        void parseUnknownCode_shouldNotThrow() {
            String raw = "99" + TX_DATE;
            Sip2Message msg = assertDoesNotThrow(() -> Sip2Message.parse(raw));
            assertEquals("99", msg.getCode());
        }

        @Test
        @DisplayName("缺少变长字段时 - extractVar 返回空串而非 null（防御性）")
        void parseMissingVariableFields_shouldReturnEmptyString() {
            // 仅包含 code + transactionDate，无任何变长字段
            String raw = "29" + TX_DATE + DUE_DATE;
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("29", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("", msg.getInstitutionId());
            assertEquals("", msg.getPatronIdentifier());
            assertEquals("", msg.getItemIdentifier());
        }

        @Test
        @DisplayName("解析 63 (Patron Information) 消息")
        void parsePatronInformation_shouldExtractPatronFields() {
            String raw = "63" + TX_DATE
                    + "AO" + "LIB001" + "|"
                    + "AA" + "CARD123" + "|"
                    + "AC" + "TERM_PWD" + "|"
                    + "AD" + "PATRON_PWD" + "|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("63", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("CARD123", msg.getPatronIdentifier());
            assertEquals("PATRON_PWD", msg.getPatronPassword());
        }
    }

    // ==================== 字段抽取边界 ====================
    @Nested
    @DisplayName("字段抽取边界条件")
    class ExtractBoundaryTests {

        @Test
        @DisplayName("transactionDate 长度不足 18 字符 - extract 返回空串而非抛异常")
        void shortTransactionDate_shouldReturnEmpty() {
            // 仅 2 字符 code + 5 字符日期 → 不足 18
            Sip2Message msg = Sip2Message.parse("2301234");
            assertEquals("23", msg.getCode());
            assertEquals("", msg.getTransactionDate());
        }

        @Test
        @DisplayName("extractVar 中字段值包含空格 - 不应被截断")
        void extractVar_withSpaces_shouldKeepSpaces() {
            String raw = "93" + TX_DATE + "AO" + "My Library 001" + "|";
            Sip2Message msg = Sip2Message.parse(raw);
            assertEquals("My Library 001", msg.getInstitutionId());
        }

        @Test
        @DisplayName("多个相同 tag 出现时 - extractVar 返回第一个")
        void extractVar_multipleTags_returnsFirst() {
            // 故意重复 AO 字段
            String raw = "93" + TX_DATE + "AO" + "FIRST" + "|" + "AO" + "SECOND" + "|";
            Sip2Message msg = Sip2Message.parse(raw);
            assertEquals("FIRST", msg.getInstitutionId());
        }

        @Test
        @DisplayName("字段值以 \\r 结束（无管道符） - extractVar 应正确截断")
        void extractVar_carriageReturnTerminator() {
            // SIP2 协议允许消息以 \r 结尾，extractVar 在遇到 \r 时截断
            String raw = "93" + TX_DATE + "AO" + "LIB001\r";
            Sip2Message msg = Sip2Message.parse(raw);
            assertEquals("LIB001", msg.getInstitutionId());
        }
    }

    // ==================== 响应构建 ====================
    @Nested
    @DisplayName("响应消息构建")
    class BuildResponseTests {

        @Test
        @DisplayName("buildAcsStatus - 应以 '98' 开头并包含 institutionId")
        void buildAcsStatus_shouldStartWith98AndContainInstitutionId() {
            Sip2Message msg = Sip2Message.builder()
                    .code("98")
                    .institutionId("LIB001")
                    .build();

            String response = msg.buildAcsStatus();

            assertTrue(response.startsWith("98"), "ACS Status 响应应以 '98' 开头");
            assertTrue(response.contains("AOLIB001|"), "应包含 institutionId");
            assertTrue(response.endsWith("\r"), "SIP2 响应应以 \\r 结尾");
        }

        @Test
        @DisplayName("buildAcsStatus - institutionId 为 null 时使用默认值 LIB001")
        void buildAcsStatus_nullInstitutionId_usesDefault() {
            Sip2Message msg = Sip2Message.builder().code("98").build();
            String response = msg.buildAcsStatus();
            assertTrue(response.contains("AOLIB001|"), "null institutionId 时应回退到默认 LIB001");
        }

        @Test
        @DisplayName("buildCheckoutResponse - 成功响应包含 '1' 成功标记和图书信息")
        void buildCheckoutResponse_success_shouldContainSuccessMark() {
            Sip2Message msg = Sip2Message.builder()
                    .code("29")
                    .patronIdentifier("CARD123")
                    .itemIdentifier("ISBN999")
                    .build();

            String response = msg.buildCheckoutResponse(true, "Java Programming", DUE_DATE);

            assertTrue(response.startsWith("29"), "应以 '29' 开头");
            assertTrue(response.contains("11"), "成功响应应包含 '11' (renewOk + ok)");
            assertTrue(response.contains("AACARD123|"), "应包含 patronIdentifier");
            assertTrue(response.contains("ABISBN999|"), "应包含 itemIdentifier");
            assertTrue(response.contains("AJJava Programming|"), "应包含 title");
            assertTrue(response.contains("AH" + DUE_DATE + "|"), "应包含 dueDate");
            assertFalse(response.contains("AF"), "成功响应不应包含错误消息 AF");
        }

        @Test
        @DisplayName("buildCheckoutResponse - 失败响应包含 '0' 失败标记和 AF 错误消息")
        void buildCheckoutResponse_failure_shouldContainFailureMark() {
            Sip2Message msg = Sip2Message.builder()
                    .code("29")
                    .patronIdentifier("CARD123")
                    .itemIdentifier("ISBN999")
                    .build();

            String response = msg.buildCheckoutResponse(false, null, DUE_DATE);

            assertTrue(response.startsWith("29"), "应以 '29' 开头");
            assertTrue(response.contains("00"), "失败响应应包含 '00'");
            assertTrue(response.contains("AF" + "Checkout failed|"), "失败响应应包含 AF 错误消息");
        }

        @Test
        @DisplayName("buildCheckinResponse - 成功响应包含成功标记")
        void buildCheckinResponse_success() {
            Sip2Message msg = Sip2Message.builder()
                    .code("09")
                    .itemIdentifier("ISBN999")
                    .build();

            String response = msg.buildCheckinResponse(true, "Refactoring");

            assertTrue(response.startsWith("09"), "应以 '09' 开头");
            assertTrue(response.contains("1"), "成功响应应包含 '1'");
            assertTrue(response.contains("ABISBN999|"), "应包含 itemIdentifier");
            assertTrue(response.contains("AJRefactoring|"), "应包含 title");
            assertFalse(response.contains("AF"), "成功响应不应包含 AF");
        }

        @Test
        @DisplayName("buildCheckinResponse - 失败响应包含 AF")
        void buildCheckinResponse_failure() {
            Sip2Message msg = Sip2Message.builder()
                    .code("09")
                    .itemIdentifier("ISBN999")
                    .build();

            String response = msg.buildCheckinResponse(false, null);

            assertTrue(response.contains("AF" + "Checkin failed|"), "失败响应应包含 AF");
        }

        @Test
        @DisplayName("buildPatronStatusResponse - 有效读者返回 '000' 状态")
        void buildPatronStatusResponse_validPatron() {
            Sip2Message msg = Sip2Message.builder()
                    .code("24")
                    .patronIdentifier("CARD123")
                    .build();

            String response = msg.buildPatronStatusResponse(true, "张三", 3);

            assertTrue(response.startsWith("24"), "应以 '24' 开头");
            assertTrue(response.contains("000"), "有效读者状态应为 '000'");
            assertTrue(response.contains("AE张三|"), "应包含姓名");
            assertTrue(response.contains("BLY|"), "valid patron 应返回 BL=Y");
            assertTrue(response.contains("CQY|"), "valid patron 应返回 CQ=Y");
        }

        @Test
        @DisplayName("buildPatronStatusResponse - 无效读者返回 'Y00' 状态")
        void buildPatronStatusResponse_invalidPatron() {
            Sip2Message msg = Sip2Message.builder()
                    .code("24")
                    .patronIdentifier("UNKNOWN")
                    .build();

            String response = msg.buildPatronStatusResponse(false, null, 0);

            assertTrue(response.contains("Y00"), "无效读者状态应为 'Y00'");
            assertTrue(response.contains("BLN|"), "invalid patron 应返回 BL=N");
            assertTrue(response.contains("CQN|"), "invalid patron 应返回 CQ=N");
        }

        @Test
        @DisplayName("buildItemInformationResponse - 可用图书返回 '1' 状态")
        void buildItemInformationResponse_available() {
            Sip2Message msg = Sip2Message.builder()
                    .code("18")
                    .itemIdentifier("ISBN999")
                    .build();

            String response = msg.buildItemInformationResponse(true, "Clean Code", "Robert C. Martin");

            assertTrue(response.startsWith("18"), "应以 '18' 开头");
            assertTrue(response.contains("1"), "可用应包含 '1'");
            assertTrue(response.contains("ABISBN999|"), "应包含 itemIdentifier");
            assertTrue(response.contains("AJClean Code|"), "应包含 title");
            assertTrue(response.contains("BDRobert C. Martin|"), "应包含 author");
        }

        @Test
        @DisplayName("buildItemInformationResponse - 不可用图书返回 '0' 状态")
        void buildItemInformationResponse_unavailable() {
            Sip2Message msg = Sip2Message.builder()
                    .code("18")
                    .itemIdentifier("ISBN999")
                    .build();

            String response = msg.buildItemInformationResponse(false, null, null);

            assertTrue(response.startsWith("180"), "不可用应以 '180' 开头");
        }
    }

    // ==================== getTransactionDate 默认值 ====================
    @Nested
    @DisplayName("getTransactionDate - 默认值处理")
    class TransactionDateDefaultTests {

        @Test
        @DisplayName("transactionDate 显式设置 - 应原样返回")
        void transactionDateSet_shouldReturnSetValue() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate("20260101    000000")
                    .build();
            assertEquals("20260101    000000", msg.getTransactionDate());
        }

        @Test
        @DisplayName("transactionDate 为 null - 应使用当前时间填充（18 字符格式）")
        void transactionDateNull_shouldUseCurrentTime() {
            Sip2Message msg = Sip2Message.builder().build();
            String txDate = msg.getTransactionDate();

            assertNotNull(txDate);
            assertEquals(18, txDate.length(), "SIP2 日期格式应为 18 字符 yyyyMMdd    HHmmss");
            // 4 个空格分隔日期和时间
            assertEquals(' ', txDate.charAt(8));
            assertEquals(' ', txDate.charAt(9));
            assertEquals(' ', txDate.charAt(10));
            assertEquals(' ', txDate.charAt(11));
        }
    }
}
