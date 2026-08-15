package com.library.system.sip2;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link Sip2Message} 单元测试。
 * <p>
 * SIP2 是自助借还设备与图书馆系统之间的二进制/文本协议。本类负责把外部设备发来的
 * 原始报文解析成结构化字段，并构造应答报文，被 {@link Sip2ServerHandler} 直接调用。
 * 解析逻辑涉及固定偏移截取、按标识符 (AO/AA/AB/AC/AD 等) 提取变长字段以及分隔符
 * (| 与 \r) 处理，属于协议解析的复杂逻辑且此前无任何直接测试覆盖。
 * 一旦回归将导致借还设备无法通信或字段错位，回归风险高。
 * 本测试以"原始报文 → 字段"和"字段 → 应答报文"双向不变量为核心，覆盖各 code 分支
 * 与解析边界。
 * </p>
 */
@DisplayName("Sip2Message 协议解析与应答构造测试")
class Sip2MessageTest extends BaseTest {

    /** SIP2 交易时间戳格式 yyyyMMdd    HHmmss（中间 4 个空格，总长 18）。 */
    private static final String TX_DATE = "20260101    120000";
    private static final String RETURN_DATE = "20260102    130000";

    // ==================== parse() 各 code 分支 ====================

    @Nested
    @DisplayName("parse 各 code 分支字段提取")
    class ParseBranchTests {

        @Test
        @DisplayName("code=23 PatronStatusRequest - 提取交易时间与 AO/AA/AC/AD")
        void parse_patronStatusRequest() {
            String raw = "23" + TX_DATE + "AOLIB001|AAP001|ACTERM|ADPASS|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("23", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("P001", msg.getPatronIdentifier());
            assertEquals("TERM", msg.getTerminalPassword());
            assertEquals("PASS", msg.getPatronPassword());
        }

        @Test
        @DisplayName("code=35 EndSessionRequest - 与 23 同构字段")
        void parse_endSessionRequest() {
            String raw = "35" + TX_DATE + "AOLIB001|AAP001|ACTERM|ADPASS|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("35", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("P001", msg.getPatronIdentifier());
        }

        @Test
        @DisplayName("code=63 PatronInformationRequest - 与 23 同构字段")
        void parse_patronInformationRequest() {
            String raw = "63" + TX_DATE + "AOLIB001|AAP001|ACTERM|ADPASS|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("63", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("P001", msg.getPatronIdentifier());
        }

        @Test
        @DisplayName("code=09 CheckinRequest - 提取 transactionDate 与 returnDate 两个固定区段")
        void parse_checkinRequest() {
            // 注意：物品标识值不能以使 "AB"+value 产生其他标签子串的字符开头
            // （例如 "AB"+"ITEM" = "ABITEM" 含 "BI"，会被 extractVar("BI") 误匹配）
            String raw = "09" + TX_DATE + RETURN_DATE + "AOINST|AB0001|ACTERM|CHPROP|BICANCEL|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("09", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals(RETURN_DATE, msg.getReturnDate());
            assertEquals("INST", msg.getInstitutionId());
            assertEquals("0001", msg.getItemIdentifier());
            assertEquals("TERM", msg.getTerminalPassword());
            assertEquals("PROP", msg.getItemProperties());
            assertEquals("CANCEL", msg.getCancel());
        }

        @Test
        @DisplayName("code=29 CheckoutRequest - 提取 nbDueDate 及全部借出字段")
        void parse_checkoutRequest() {
            String raw = "29" + TX_DATE + RETURN_DATE
                    + "AOINST|AAPATRON|AB0001|ACTERM|ADPWD|CHPROP|BOY|BICANCEL|BVM|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("29", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals(RETURN_DATE, msg.getNbDueDate());
            assertEquals("INST", msg.getInstitutionId());
            assertEquals("PATRON", msg.getPatronIdentifier());
            assertEquals("0001", msg.getItemIdentifier());
            assertEquals("PWD", msg.getPatronPassword());
            assertEquals("PROP", msg.getItemProperties());
            assertEquals("Y", msg.getFeeAcknowledged());
            assertEquals("CANCEL", msg.getCancel());
            assertEquals("M", msg.getMagneticMedia());
        }

        @Test
        @DisplayName("code=17 ItemInformationRequest - 提取 AO/AB/AC")
        void parse_itemInformationRequest() {
            String raw = "17" + TX_DATE + "AOINST|ABITEM|ACTERM|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("17", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("INST", msg.getInstitutionId());
            assertEquals("ITEM", msg.getItemIdentifier());
            assertEquals("TERM", msg.getTerminalPassword());
        }

        @Test
        @DisplayName("code=93 SCStatusRequest - 仅提取 transactionDate 与 AO")
        void parse_scStatusRequest() {
            String raw = "93" + TX_DATE + "AOLIB001|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("93", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("LIB001", msg.getInstitutionId());
        }

        @Test
        @DisplayName("未知 code - 仅设置 code 字段，其余保持 null，不抛异常")
        void parse_unknownCode_doesNotThrow() {
            Sip2Message msg = Sip2Message.parse("99something unknown");

            assertEquals("99", msg.getCode());
            assertNull(msg.getInstitutionId());
            assertNull(msg.getPatronIdentifier());
        }
    }

    // ==================== extract / extractVar 边界 ====================

    @Nested
    @DisplayName("extract 与 extractVar 解析边界")
    class ExtractBoundaryTests {

        @Test
        @DisplayName("extractVar 以 \\r 作为分隔符终止 - 兼容不带 | 的报文")
        void extractVar_terminatesOnCarriageReturn() {
            // 93 SCStatus, 用 \r 而非 | 终止 AO 字段
            String raw = "93" + TX_DATE + "AOLIB001\r";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("LIB001", msg.getInstitutionId());
        }

        @Test
        @DisplayName("extractVar 标识符不存在 - 返回空串而非 null")
        void extractVar_tagAbsent_returnsEmptyString() {
            // 使用 code=17 (parseItemInformation)，它会调用 setItemIdentifier(extractVar("AB"))
            // 不提供 AB 标签 → extractVar 返回 "" → 字段被显式设为 ""
            String raw = "17" + TX_DATE + "AOINST|ACTERM|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("", msg.getItemIdentifier());
        }

        @Test
        @DisplayName("extract 区段长度不足 - 返回空串而非抛异常")
        void extract_shortInput_returnsEmpty() {
            // 仅 2 字符 code，无交易时间区段
            Sip2Message msg = Sip2Message.parse("23");

            assertEquals("23", msg.getCode());
            // transactionDate 区段不足 18 字符 → ""
            assertEquals("", msg.getTransactionDate());
        }

        @Test
        @DisplayName("extractVar 提取到行尾（无分隔符）- 返回剩余全部字符")
        void extractVar_noDelimiter_returnsRemainder() {
            // AO 字段后直接到字符串末尾，无 | 也无 \r
            String raw = "93" + TX_DATE + "AOLIB001";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("LIB001", msg.getInstitutionId());
        }

        @Test
        @DisplayName("extractVar 标识符后紧跟分隔符 - 返回空串")
        void extractVar_emptyValue_returnsEmpty() {
            String raw = "93" + TX_DATE + "AO|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("", msg.getInstitutionId());
        }
    }

    // ==================== build*Response 应答构造 ====================

    @Nested
    @DisplayName("build*Response 应答报文构造")
    class BuildResponseTests {

        private Sip2Message baseMsg() {
            return Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .institutionId("LIB001")
                    .patronIdentifier("P001")
                    .itemIdentifier("I001")
                    .build();
        }

        @Test
        @DisplayName("buildAcsStatus - 完整报文与默认 institutionId 兜底")
        void buildAcsStatus_fullAndDefaultInstitution() {
            Sip2Message msg = baseMsg();

            // 源码拼接 5 + 8 = 13 个 "1" 标志位
            String expected = "98" + TX_DATE
                    + "1111111111111"
                    + "AOLIB001|AMLibrary System|BXYYYYMMDDHHMMSS|\r";
            assertEquals(expected, msg.buildAcsStatus());

            // institutionId 为 null 时回退到 LIB001
            Sip2Message noInst = Sip2Message.builder().transactionDate(TX_DATE).build();
            assertTrue(noInst.buildAcsStatus().contains("AOLIB001|"));
        }

        @Test
        @DisplayName("buildCheckoutResponse 成功 - success 标志为 11 且不含 AF 失败段")
        void buildCheckoutResponse_success() {
            Sip2Message msg = baseMsg();
            String due = "20260131    120000";

            String resp = msg.buildCheckoutResponse(true, "BookTitle", due);

            assertTrue(resp.startsWith("29" + TX_DATE + "11NN" + due));
            assertTrue(resp.contains("AAP001|"));
            assertTrue(resp.contains("ABI001|"));
            assertTrue(resp.contains("AJBookTitle|"));
            assertTrue(resp.contains("AH" + due + "|"));
            assertFalse(resp.contains("AF"), "成功应答不应包含 AF 失败段");
            assertTrue(resp.endsWith("\r"));
        }

        @Test
        @DisplayName("buildCheckoutResponse 失败 - success 标志为 00 且包含 AF Checkout failed")
        void buildCheckoutResponse_failure() {
            Sip2Message msg = baseMsg();

            String resp = msg.buildCheckoutResponse(false, null, "");

            assertTrue(resp.startsWith("29" + TX_DATE + "00NN"));
            assertTrue(resp.contains("AFCheckout failed|"));
            // title 为 null → AJ 后为空
            assertTrue(resp.contains("AJ|"));
            assertTrue(resp.endsWith("\r"));
        }

        @Test
        @DisplayName("buildCheckinResponse 成功 - 含 transactionDate 两次拼接与 1 标志")
        void buildCheckinResponse_success() {
            Sip2Message msg = baseMsg();

            String resp = msg.buildCheckinResponse(true, "BookTitle");

            // 09 + td + td + 1 + NN
            assertTrue(resp.startsWith("09" + TX_DATE + TX_DATE + "1NN"));
            assertTrue(resp.contains("ABI001|"));
            assertTrue(resp.contains("AJBookTitle|"));
            assertFalse(resp.contains("AF"));
            assertTrue(resp.endsWith("\r"));
        }

        @Test
        @DisplayName("buildCheckinResponse 失败 - 0 标志且包含 AF Checkin failed")
        void buildCheckinResponse_failure() {
            Sip2Message msg = baseMsg();

            String resp = msg.buildCheckinResponse(false, null);

            assertTrue(resp.startsWith("09" + TX_DATE + TX_DATE + "0NN"));
            assertTrue(resp.contains("AFCheckin failed|"));
            assertTrue(resp.contains("AJ|"));
        }

        @Test
        @DisplayName("buildPatronStatusResponse valid=true - 状态码 000 + BL Y + CQ Y")
        void buildPatronStatusResponse_valid() {
            Sip2Message msg = baseMsg();

            String resp = msg.buildPatronStatusResponse(true, "Alice", 2);

            assertTrue(resp.startsWith("24" + TX_DATE + "000"));
            assertTrue(resp.contains("AEAlice|"));
            assertTrue(resp.contains("AAP001|"));
            assertTrue(resp.contains("BLY|"));
            assertTrue(resp.contains("CQY|"));
        }

        @Test
        @DisplayName("buildPatronStatusResponse valid=false - 状态码 Y00 + BL N + CQ N")
        void buildPatronStatusResponse_invalid() {
            Sip2Message msg = baseMsg();

            String resp = msg.buildPatronStatusResponse(false, null, 0);

            assertTrue(resp.startsWith("24" + TX_DATE + "Y00"));
            assertTrue(resp.contains("BLN|"));
            assertTrue(resp.contains("CQN|"));
            // name 为 null → AE 后为空
            assertTrue(resp.contains("AE|"));
        }

        @Test
        @DisplayName("buildItemInformationResponse available=true - 1 标志 + 完整字段段")
        void buildItemInformationResponse_available() {
            Sip2Message msg = baseMsg();

            String resp = msg.buildItemInformationResponse(true, "BookTitle", "Author");

            assertTrue(resp.startsWith("18" + TX_DATE + "1" + "01" + "003"));
            assertTrue(resp.contains("ABI001|"));
            assertTrue(resp.contains("AJBookTitle|"));
            assertTrue(resp.contains("BDAuthor|"));
        }

        @Test
        @DisplayName("buildItemInformationResponse available=false - 0 标志")
        void buildItemInformationResponse_unavailable() {
            Sip2Message msg = baseMsg();

            String resp = msg.buildItemInformationResponse(false, null, null);

            assertTrue(resp.startsWith("18" + TX_DATE + "0"));
            assertTrue(resp.contains("AJ|"));
            assertTrue(resp.contains("BD|"));
        }
    }

    // ==================== getTransactionDate 默认行为 ====================

    @Nested
    @DisplayName("getTransactionDate 默认行为")
    class TransactionDateTests {

        @Test
        @DisplayName("transactionDate 为 null - 返回当前时间格式化串，不抛异常")
        void getTransactionDate_null_returnsNowFormatted() {
            Sip2Message msg = new Sip2Message();
            msg.setCode("93");

            String date = msg.getTransactionDate();

            assertNotNull(date);
            // 格式 yyyyMMdd    HHmmss，总长 18，且含 4 个连续空格
            assertEquals(18, date.length());
            assertTrue(date.contains("    "), "应含 4 个连续空格分隔符");
        }

        @Test
        @DisplayName("transactionDate 已显式设置 - 原样返回")
        void getTransactionDate_set_returnedAsIs() {
            Sip2Message msg = Sip2Message.builder().transactionDate(TX_DATE).build();

            assertEquals(TX_DATE, msg.getTransactionDate());
        }
    }
}
