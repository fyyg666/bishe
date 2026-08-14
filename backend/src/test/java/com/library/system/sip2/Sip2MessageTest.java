package com.library.system.sip2;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link Sip2Message} 单元测试。
 * <p>
 * SIP2 是图书馆自助设备（SC）与后端（ACS）通信的协议，{@code Sip2Message.parse} 负责将
 * 原始报文解析为结构化对象，{@code build*} 方法负责生成响应报文。该类被
 * {@link Sip2ServerHandler} 用于处理自助借还/读者状态查询，属业务关键的纯解析逻辑，
 * 涉及定长字段截取、变长字段分隔、按协议码分支调度与多处边界条件，此前零覆盖，回归风险高。
 * </p>
 * <p>
 * 本测试锁定各协议码的解析路径、定长/变长字段提取的边界行为以及响应构造的成功/失败分支，
 * 确保自助借还链路上的报文编解码不会被无意破坏。
 * </p>
 */
@DisplayName("Sip2Message 报文解析与构造测试")
class Sip2MessageTest extends BaseTest {

    // SIP2 交易日期格式：yyyyMMdd    HHmmss（日期与时间间固定4个空格，共18字符）
    private static final String TX_DATE = "20260101    120000";

    // ==================== parse 协议码分发 ====================

    @Nested
    @DisplayName("parse 按协议码分发解析")
    class ParseDispatchTests {

        @Test
        @DisplayName("借出请求(29) - 解析交易日期、应还日期与全部变长字段")
        void parse_checkout_shouldExtractAllFields() {
            // 注意：条码值不能以 I 开头，否则 "AB"+"I..." 会与 "BI" 标签碰撞（见 extractVar 碰撞测试）
            String raw = "29" + TX_DATE + TX_DATE
                    + "AOINST|AAPATRON1|AB0001|ACTERM|ADPWD|CHPROP|BOY|BIN|BVM|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("29", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals(TX_DATE, msg.getNbDueDate());
            assertEquals("INST", msg.getInstitutionId());
            assertEquals("PATRON1", msg.getPatronIdentifier());
            assertEquals("0001", msg.getItemIdentifier());
            assertEquals("TERM", msg.getTerminalPassword());
            assertEquals("PWD", msg.getPatronPassword());
            assertEquals("PROP", msg.getItemProperties());
            assertEquals("Y", msg.getFeeAcknowledged());
            assertEquals("N", msg.getCancel());
            assertEquals("M", msg.getMagneticMedia());
        }

        @Test
        @DisplayName("归还请求(09) - 解析交易日期、归还日期与变长字段")
        void parse_checkin_shouldExtractReturnDateAndFields() {
            String raw = "09" + TX_DATE + TX_DATE
                    + "AOINST|AB0001|ACTERM|CHPROP|BIN|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("09", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals(TX_DATE, msg.getReturnDate());
            assertEquals("INST", msg.getInstitutionId());
            assertEquals("0001", msg.getItemIdentifier());
            assertEquals("TERM", msg.getTerminalPassword());
            assertEquals("PROP", msg.getItemProperties());
            assertEquals("N", msg.getCancel());
        }

        @Test
        @DisplayName("读者状态请求(23) - 解析交易日期与读者相关字段")
        void parse_patronStatus_shouldExtractFields() {
            String raw = "23" + TX_DATE + "AOINST|AAPATRON1|ACTERM|ADPWD|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("23", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("INST", msg.getInstitutionId());
            assertEquals("PATRON1", msg.getPatronIdentifier());
            assertEquals("TERM", msg.getTerminalPassword());
            assertEquals("PWD", msg.getPatronPassword());
        }

        @Test
        @DisplayName("结束会话请求(35) - 解析交易日期与字段")
        void parse_endSession_shouldExtractFields() {
            String raw = "35" + TX_DATE + "AOINST|AAPATRON1|ACTERM|ADPWD|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("35", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("PATRON1", msg.getPatronIdentifier());
        }

        @Test
        @DisplayName("读者信息请求(63) - 解析交易日期与字段")
        void parse_patronInformation_shouldExtractFields() {
            String raw = "63" + TX_DATE + "AOINST|AAPATRON1|ACTERM|ADPWD|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("63", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("PATRON1", msg.getPatronIdentifier());
        }

        @Test
        @DisplayName("馆藏信息请求(17) - 解析交易日期与馆藏字段")
        void parse_itemInformation_shouldExtractFields() {
            String raw = "17" + TX_DATE + "AOINST|AB0001|ACTERM|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("17", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("0001", msg.getItemIdentifier());
            assertEquals("TERM", msg.getTerminalPassword());
        }

        @Test
        @DisplayName("SC状态请求(93) - 仅解析交易日期与机构ID")
        void parse_scStatus_shouldExtractOnlyDateAndInstitution() {
            String raw = "93" + TX_DATE + "AOINST|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("93", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("INST", msg.getInstitutionId());
        }

        @Test
        @DisplayName("未知协议码(99) - 不抛异常，仅设置code，其余字段为空")
        void parse_unknownCode_shouldNotThrow() {
            Sip2Message msg = assertDoesNotThrow(() -> Sip2Message.parse("99" + TX_DATE));

            assertEquals("99", msg.getCode());
            assertNull(msg.getInstitutionId());
            assertNull(msg.getPatronIdentifier());
        }
    }

    // ==================== 定长/变长字段提取边界 ====================

    @Nested
    @DisplayName("字段提取边界条件")
    class FieldExtractionBoundaryTests {

        @Test
        @DisplayName("定长字段：报文长度不足时返回空串而非越界异常")
        void extract_rawShorterThanRequired_returnsEmpty() {
            // 仅2字符协议码，无交易日期区
            Sip2Message msg = Sip2Message.parse("23");

            assertEquals("23", msg.getCode());
            assertEquals("", msg.getTransactionDate());
            assertEquals("", msg.getInstitutionId());
            assertEquals("", msg.getPatronIdentifier());
        }

        @Test
        @DisplayName("变长字段：标签未出现时返回空串")
        void extractVar_tagNotFound_returnsEmpty() {
            String raw = "23" + TX_DATE + "AOINST|";

            Sip2Message msg = Sip2Message.parse(raw);

            // AA / AC / AD 均未出现
            assertEquals("", msg.getPatronIdentifier());
            assertEquals("", msg.getTerminalPassword());
            assertEquals("", msg.getPatronPassword());
            assertEquals("INST", msg.getInstitutionId());
        }

        @Test
        @DisplayName("变长字段：以回车(\\r)作为分隔符时正确截断")
        void extractVar_carriageReturnDelimiter_shouldTruncate() {
            String raw = "23" + TX_DATE + "AOINST\rAAPATRON1\r";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("INST", msg.getInstitutionId());
            assertEquals("PATRON1", msg.getPatronIdentifier());
        }

        @Test
        @DisplayName("变长字段：标签位于报文末尾且无分隔符时读到字符串结尾")
        void extractVar_tagAtEndWithoutDelimiter_readsToEnd() {
            String raw = "23" + TX_DATE + "AOINST";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("INST", msg.getInstitutionId());
        }

        @Test
        @DisplayName("变长字段标签碰撞：条码以 I 开头时 \"AB\"+\"I...\" 会被误判为 \"BI\" 标签（锁定现有 SIP2 分隔符脆弱性）")
        void extractVar_tagCollisionWhenItemStartsWithI_documentedFragility() {
            // extractVar 使用 indexOf 查找标签，"AB"+"ITEM" 在字节流中形成 "...ABITEM..."，
            // 其中 "BI" 子串会被 cancel 字段(BI) 的提取误命中，导致 cancel 取到 "TEM" 而非真实值 "Y"。
            // 这是 SIP2 基于定长标签前缀解析的固有脆弱性，此处锁定当前行为以捕获解析逻辑的回归。
            String raw = "09" + TX_DATE + TX_DATE + "AOX|ABITEM|BIY|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("ITEM", msg.getItemIdentifier());
            // cancel 被误解析为 "TEM"（来自 ABITEM 中 B 之后的子串），而非真实的 "Y"
            assertEquals("TEM", msg.getCancel());
        }
    }

    // ==================== getTransactionDate 默认值 ====================

    @Nested
    @DisplayName("getTransactionDate 默认值")
    class TransactionDateDefaultTests {

        @Test
        @DisplayName("已设置交易日期 - 原样返回，不取当前时间")
        void getTransactionDate_setValue_returnedAsIs() {
            Sip2Message msg = Sip2Message.parse("29" + TX_DATE + TX_DATE + "AOX|");

            assertEquals(TX_DATE, msg.getTransactionDate());
        }

        @Test
        @DisplayName("未设置交易日期 - 返回当前时间格式化的SIP日期（非null，长度18）")
        void getTransactionDate_null_returnsNowFormatted() {
            Sip2Message msg = Sip2Message.parse("99");

            String date = msg.getTransactionDate();
            assertNotNull(date);
            // yyyyMMdd(8) + 4空格 + HHmmss(6) = 18
            assertEquals(18, date.length());
            assertEquals("    ", date.substring(8, 12));
        }
    }

    // ==================== 响应报文构造 ====================

    @Nested
    @DisplayName("build* 响应报文构造")
    class ResponseBuilderTests {

        @Test
        @DisplayName("buildAcsStatus - 未设置机构ID时使用默认 LIB001")
        void buildAcsStatus_defaultInstitution() {
            Sip2Message msg = Sip2Message.builder().transactionDate(TX_DATE).build();

            String resp = msg.buildAcsStatus();

            assertTrue(resp.startsWith("98" + TX_DATE), "应以 98 + 交易日期开头");
            assertTrue(resp.contains("AOLIB001|"), "未设置机构ID时应使用默认 LIB001");
            assertTrue(resp.contains("AMLibrary System|"));
            assertTrue(resp.endsWith("\r"));
        }

        @Test
        @DisplayName("buildAcsStatus - 设置机构ID时使用传入值")
        void buildAcsStatus_customInstitution() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .institutionId("MYLIB")
                    .build();

            String resp = msg.buildAcsStatus();

            assertTrue(resp.contains("AOMYLIB|"));
            assertFalse(resp.contains("AOLIB001"));
        }

        @Test
        @DisplayName("buildCheckoutResponse 成功 - 含成功标志与标题，无失败消息")
        void buildCheckoutResponse_success() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .patronIdentifier("P1")
                    .itemIdentifier("I1")
                    .build();

            String resp = msg.buildCheckoutResponse(true, "BookTitle", TX_DATE);

            assertTrue(resp.startsWith("29" + TX_DATE + "11"), "成功时应有两个 1 标志");
            assertTrue(resp.contains("AAP1|"));
            assertTrue(resp.contains("ABI1|"));
            assertTrue(resp.contains("AJBookTitle|"));
            assertTrue(resp.contains("AH" + TX_DATE + "|"));
            assertFalse(resp.contains("AF"), "成功响应不应包含失败消息 AF");
            assertTrue(resp.endsWith("\r"));
        }

        @Test
        @DisplayName("buildCheckoutResponse 失败 - 含 Checkout failed 消息")
        void buildCheckoutResponse_failure() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .patronIdentifier("P1")
                    .itemIdentifier("I1")
                    .build();

            String resp = msg.buildCheckoutResponse(false, null, "");

            assertTrue(resp.startsWith("29" + TX_DATE + "00"), "失败时应有两个 0 标志");
            assertTrue(resp.contains("AFCheckout failed|"));
            // title 为 null 时 AJ 段值为空
            assertTrue(resp.contains("AJ|"));
        }

        @Test
        @DisplayName("buildCheckinResponse 成功 - 含条码与标题，无失败消息")
        void buildCheckinResponse_success() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .itemIdentifier("I1")
                    .build();

            String resp = msg.buildCheckinResponse(true, "BookTitle");

            assertTrue(resp.startsWith("09" + TX_DATE + TX_DATE + "1"), "成功时应有 1 标志");
            assertTrue(resp.contains("ABI1|"));
            assertTrue(resp.contains("AJBookTitle|"));
            assertFalse(resp.contains("AF"));
            assertTrue(resp.endsWith("\r"));
        }

        @Test
        @DisplayName("buildCheckinResponse 失败 - 含 Checkin failed 消息")
        void buildCheckinResponse_failure() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .itemIdentifier("I1")
                    .build();

            String resp = msg.buildCheckinResponse(false, null);

            assertTrue(resp.contains("AFCheckin failed|"));
            assertTrue(resp.contains("AJ|"));
        }

        @Test
        @DisplayName("buildPatronStatusResponse 有效读者 - 000 标志与 Y 确认")
        void buildPatronStatusResponse_valid() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .patronIdentifier("P1")
                    .build();

            String resp = msg.buildPatronStatusResponse(true, "Alice", 3);

            assertTrue(resp.startsWith("24" + TX_DATE + "000"), "有效读者状态标志为 000");
            assertTrue(resp.contains("AEAlice|"));
            assertTrue(resp.contains("BLY|"));
            assertTrue(resp.contains("CQY|"));
        }

        @Test
        @DisplayName("buildPatronStatusResponse 无效读者 - Y00 标志与 N 确认")
        void buildPatronStatusResponse_invalid() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .patronIdentifier("P1")
                    .build();

            String resp = msg.buildPatronStatusResponse(false, null, 0);

            assertTrue(resp.startsWith("24" + TX_DATE + "Y00"), "无效读者状态标志为 Y00");
            assertTrue(resp.contains("AE|"));
            assertTrue(resp.contains("BLN|"));
            assertTrue(resp.contains("CQN|"));
        }

        @Test
        @DisplayName("buildItemInformationResponse 可借 - 可用标志 1")
        void buildItemInformationResponse_available() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .itemIdentifier("I1")
                    .build();

            String resp = msg.buildItemInformationResponse(true, "Title", "Author");

            assertTrue(resp.startsWith("18" + TX_DATE + "1"), "可用时标志为 1");
            assertTrue(resp.contains("AJTitle|"));
            assertTrue(resp.contains("BDAuthor|"));
        }

        @Test
        @DisplayName("buildItemInformationResponse 不可借 - 可用标志 0")
        void buildItemInformationResponse_unavailable() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .itemIdentifier("I1")
                    .build();

            String resp = msg.buildItemInformationResponse(false, null, null);

            assertTrue(resp.startsWith("18" + TX_DATE + "0"), "不可借时标志为 0");
            assertTrue(resp.contains("AJ|"));
            assertTrue(resp.contains("BD|"));
        }
    }
}
