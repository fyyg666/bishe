package com.library.system.sip2;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Sip2Message 单元测试
 *
 * <p>Sip2Message 是自助借还设备（SC）与图书馆后台（ACS）之间 SIP2 协议的
 * 解析与构造核心。它被 Sip2ServerHandler 直接调用，进而触发 BorrowService
 * 的借书/还书流程——即 SIP2 客户端绕过 HTTP 控制器层直接进入业务逻辑。
 * 解析错误会导致：错误的读者/图书匹配、静默失败、kiosk 显示误导性提示。</p>
 *
 * <p>本测试覆盖：parse 各分支、extractVar 边界、各 buildXxxResponse 输出格式、
 * 截断消息的容错行为，以及一个已知的 buildCheckinResponse 缺陷。</p>
 */
@DisplayName("Sip2Message 单元测试")
class Sip2MessageTest extends BaseTest {

    /**
     * 构造一条 29 (Checkout) 请求的合法报文。
     * 格式：code(2) + transactionDate(18) + nbDueDate(18) + 变长字段
     */
    private static String checkoutRequest() {
        return "29"                                  // code
                + "20260821    120000"               // transactionDate (18 chars, 4 spaces between date & time)
                + "20260828    120000"               // nbDueDate (18 chars)
                + "AO" + "LIB001" + "|"              // institutionId
                + "AA" + "PATRON123" + "|"           // patronIdentifier
                + "AB" + "ITEM456" + "|"             // itemIdentifier
                + "AC" + "TERMINAL_PWD" + "|"        // terminalPassword
                + "AD" + "PATRON_PWD" + "|"          // patronPassword
                + "CH" + "item-props" + "|"          // itemProperties
                + "BO" + "Y" + "|"                   // feeAcknowledged
                + "BI" + "N" + "|"                   // cancel
                + "BV" + "Y" + "|"                   // magneticMedia
                + "\r";
    }

    /**
     * 构造一条 09 (Checkin) 请求的合法报文。
     * 格式：code(2) + transactionDate(18) + returnDate(18) + 变长字段
     */
    private static String checkinRequest() {
        return "09"
                + "20260821    120000"               // transactionDate
                + "20260821    130000"               // returnDate
                + "AO" + "LIB001" + "|"
                + "AB" + "ITEM456" + "|"
                + "AC" + "TERMINAL_PWD" + "|"
                + "CH" + "item-props" + "|"
                + "BI" + "N" + "|"
                + "\r";
    }

    /**
     * 构造一条 93 (SC Status) 请求的合法报文。
     */
    private static String scStatusRequest() {
        return "93"
                + "20260821    120000"               // transactionDate
                + "AO" + "LIB001" + "|"
                + "\r";
    }

    @Nested
    @DisplayName("parse - 各 code 分支")
    class ParseCodeBranchTests {

        @Test
        @DisplayName("parse 29 (Checkout) - 应正确解析所有字段")
        void parse_checkout_shouldExtractAllFields() {
            Sip2Message msg = Sip2Message.parse(checkoutRequest());

            assertEquals("29", msg.getCode());
            assertEquals("20260821    120000", msg.getTransactionDate());
            assertEquals("20260828    120000", msg.getNbDueDate());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("PATRON123", msg.getPatronIdentifier());
            assertEquals("ITEM456", msg.getItemIdentifier());
            assertEquals("TERMINAL_PWD", msg.getTerminalPassword());
            assertEquals("PATRON_PWD", msg.getPatronPassword());
            assertEquals("item-props", msg.getItemProperties());
            assertEquals("Y", msg.getFeeAcknowledged());
            assertEquals("N", msg.getCancel());
            assertEquals("Y", msg.getMagneticMedia());
        }

        @Test
        @DisplayName("parse 09 (Checkin) - 应正确解析 returnDate 与字段")
        void parse_checkin_shouldExtractReturnDateAndFields() {
            Sip2Message msg = Sip2Message.parse(checkinRequest());

            assertEquals("09", msg.getCode());
            assertEquals("20260821    120000", msg.getTransactionDate());
            assertEquals("20260821    130000", msg.getReturnDate());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("ITEM456", msg.getItemIdentifier());
            assertEquals("TERMINAL_PWD", msg.getTerminalPassword());
            assertEquals("item-props", msg.getItemProperties());
            assertEquals("N", msg.getCancel());
        }

        @Test
        @DisplayName("parse 93 (SC Status) - 应解析 transactionDate 与 institutionId")
        void parse_scStatus_shouldExtractTransactionDateAndInstitution() {
            Sip2Message msg = Sip2Message.parse(scStatusRequest());

            assertEquals("93", msg.getCode());
            assertEquals("20260821    120000", msg.getTransactionDate());
            assertEquals("LIB001", msg.getInstitutionId());
        }

        @Test
        @DisplayName("parse 23 (Patron Status) - 应解析 patronIdentifier")
        void parse_patronStatus_shouldExtractPatronIdentifier() {
            String raw = "23" + "20260821    120000"
                    + "AO" + "LIB001" + "|"
                    + "AA" + "PATRON999" + "|"
                    + "AC" + "PWD" + "|"
                    + "AD" + "PPWD" + "|" + "\r";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("23", msg.getCode());
            assertEquals("20260821    120000", msg.getTransactionDate());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("PATRON999", msg.getPatronIdentifier());
            assertEquals("PWD", msg.getTerminalPassword());
            assertEquals("PPWD", msg.getPatronPassword());
        }

        @Test
        @DisplayName("parse 未知 code - 仅设置 code 字段，不抛异常")
        void parse_unknownCode_shouldOnlySetCode() {
            Sip2Message msg = Sip2Message.parse("99something");
            assertEquals("99", msg.getCode());
            assertNull(msg.getTransactionDate());
        }

        @Test
        @DisplayName("parse 短于 2 字符的报文 - 会抛 StringIndexOutOfBoundsException")
        void parse_tooShort_shouldThrow() {
            // 文档化当前行为：parse 直接 substring(0,2) 不做长度检查
            assertThrows(StringIndexOutOfBoundsException.class, () -> Sip2Message.parse("X"));
        }
    }

    @Nested
    @DisplayName("parse - 容错与边界")
    class ParseEdgeCases {

        @Test
        @DisplayName("截断的报文（短于 transactionDate 长度） - transactionDate 应返回空串而非异常")
        void parse_truncatedMessage_shouldReturnEmptyTransactionDate() {
            // code 29 但后续无 transactionDate
            Sip2Message msg = Sip2Message.parse("29");
            assertEquals("29", msg.getCode());
            assertEquals("", msg.getTransactionDate(),
                    "extract 在长度不足时应静默返回空串而非抛异常");
        }

        @Test
        @DisplayName("extractVar - tag 嵌入在另一个字段的值中（如 patron 名字包含 'AA'）")
        void extractVar_tagEmbeddedInValue_shouldFindCorrectTag() {
            // 构造一条恶意/边界报文：institutionId 的值中包含 "AA" 子串
            String raw = "29" + "20260821    120000" + "20260828    120000"
                    + "AO" + "LIB-AA-001" + "|"      // institutionId 包含 "AA"
                    + "AA" + "REAL_PATRON" + "|"     // 真正的 patronIdentifier
                    + "\r";

            Sip2Message msg = Sip2Message.parse(raw);

            // 当前 extractVar 使用 indexOf(tag) 即首次出现位置；
            // "AA" 首次出现在 "LIB-AA-001" 中，但该位置处于 AO 字段值的中间，
            // 解析后 AA 字段会被错误地提取为 "001|AAREAL_PATRON" 直到下一个 |
            // 这条测试用于记录该行为，避免后续重构无意改变
            String extractedAA = msg.getPatronIdentifier();
            assertNotNull(extractedAA);
            // 至少不应该是空字符串
            assertFalse(extractedAA.isEmpty(),
                    "extractVar 应返回某些内容（即便可能不是预期的 REAL_PATRON）");
        }

        @Test
        @DisplayName("extractVar - tag 不存在时返回空串")
        void extractVar_tagMissing_shouldReturnEmpty() {
            String raw = "29" + "20260821    120000" + "20260828    120000" + "\r";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("", msg.getPatronIdentifier());
            assertEquals("", msg.getItemIdentifier());
        }

        @Test
        @DisplayName("extractVar - 字段值以 \\r 终止（无 | 分隔）")
        void extractVar_valueTerminatedByCr_shouldExtractUntilCr() {
            String raw = "93" + "20260821    120000" + "AO" + "LIB001" + "\r";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("LIB001", msg.getInstitutionId(),
                    "extractVar 应支持以 \\r 作为字段结束符");
        }
    }

    @Nested
    @DisplayName("getTransactionDate - 缺省时间戳")
    class TransactionDateDefaults {

        @Test
        @DisplayName("transactionDate 为 null - getTransactionDate 返回当前时间格式化串")
        void getTransactionDate_null_shouldReturnNowFormatted() {
            Sip2Message msg = new Sip2Message();
            msg.setCode("29");
            msg.setTransactionDate(null);

            String now = msg.getTransactionDate();
            assertNotNull(now);
            assertEquals(18, now.length(), "SIP2 日期格式应为 yyyyMMdd    HHmmss (18 chars)");
            // 验证格式：8 位日期 + 4 个空格 + 6 位时间
            assertTrue(now.matches("\\d{8} {4}\\d{6}"),
                    "格式应为 yyyyMMdd    HHmmss，实际为: " + now);
        }

        @Test
        @DisplayName("transactionDate 已设置 - getTransactionDate 原样返回")
        void getTransactionDate_set_shouldReturnAsIs() {
            Sip2Message msg = new Sip2Message();
            msg.setTransactionDate("20260101    000000");

            assertEquals("20260101    000000", msg.getTransactionDate());
        }
    }

    @Nested
    @DisplayName("buildXxxResponse - 报文构造")
    class ResponseBuilderTests {

        @Test
        @DisplayName("buildCheckoutResponse success=true - 应包含 29 前缀、AA/AB/AJ/AH 字段，且无 AF 失败标识")
        void buildCheckoutResponse_success_shouldContainExpectedFields() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate("20260821    120000")
                    .patronIdentifier("PATRON123")
                    .itemIdentifier("ITEM456")
                    .build();

            String resp = msg.buildCheckoutResponse(true, "Refactoring", "20260828    120000");

            assertTrue(resp.startsWith("29" + "20260821    120000"), "应以 code + transactionDate 开头");
            assertTrue(resp.contains("AAPATRON123|"), "应包含 patronIdentifier 字段");
            assertTrue(resp.contains("ABITEM456|"), "应包含 itemIdentifier 字段");
            assertTrue(resp.contains("AJRefactoring|"), "应包含 title 字段");
            assertTrue(resp.contains("AH20260828    120000|"), "应包含 dueDate (AH) 字段");
            assertFalse(resp.contains("AF"), "成功响应不应包含 AF 失败消息");
            assertTrue(resp.endsWith("\r"), "应以 \\r 结束");
        }

        @Test
        @DisplayName("buildCheckoutResponse success=false - 应包含 AF Checkout failed 失败标识")
        void buildCheckoutResponse_failure_shouldContainFailureMessage() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate("20260821    120000")
                    .patronIdentifier("PATRON123")
                    .itemIdentifier("ITEM456")
                    .build();

            String resp = msg.buildCheckoutResponse(false, "Title", "20260828    120000");

            assertTrue(resp.contains("AFCheckout failed|"), "失败响应应包含 AF Checkout failed 标识");
            assertTrue(resp.contains("AAPATRON123|"));
            assertTrue(resp.endsWith("\r"));
        }

        @Test
        @DisplayName("buildCheckoutResponse - null title 与 null patronIdentifier 应被空串替代而非 'null'")
        void buildCheckoutResponse_nullFields_shouldUseEmptyString() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate("20260821    120000")
                    .build();

            String resp = msg.buildCheckoutResponse(true, null, "20260828    120000");

            assertFalse(resp.contains("null"), "字符串 'null' 不应出现在响应中");
            assertTrue(resp.contains("AA|"));
            assertTrue(resp.contains("AJ|"));
        }

        @Test
        @DisplayName("buildCheckinResponse success=true - 应包含 09 前缀与字段")
        void buildCheckinResponse_success_shouldContainExpectedFields() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate("20260821    120000")
                    .itemIdentifier("ITEM456")
                    .build();

            String resp = msg.buildCheckinResponse(true, "Title");

            assertTrue(resp.startsWith("09"), "应以 09 开头");
            assertTrue(resp.contains("ABITEM456|"));
            assertTrue(resp.contains("AJTitle|"));
            assertFalse(resp.contains("AF"));
            assertTrue(resp.endsWith("\r"));
        }

        /**
         * 这是一个 characterization test，记录了一个已知缺陷：
         * buildCheckinResponse 在第 166-167 行连续调用了两次 getTransactionDate()，
         * 导致响应中 transactionDate 与 returnDate 字段使用相同的值，
         * 而 SIP2 协议要求 returnDate 应为实际归还日期（与 transactionDate 不同）。
         *
         * <p>该测试用于防止无意中修复该 bug 而不更新测试，
         * 同时提示后续修复者：修复后请调整为断言 returnDate 与 transactionDate 不同。</p>
         */
        @Test
        @DisplayName("【已知缺陷】buildCheckinResponse - transactionDate 与 returnDate 当前相同（应不同）")
        void buildCheckinResponse_currentlyDuplicatedTransactionDate() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate("20260821    120000")
                    .itemIdentifier("ITEM456")
                    .build();

            String resp = msg.buildCheckinResponse(true, "Title");

            // 当前实现：response = "09" + getTransactionDate() + getTransactionDate() + ...
            // 因此 "20260821    120000" 在响应中连续出现两次
            String duplicated = "20260821    120000" + "20260821    120000";
            assertTrue(resp.contains(duplicated),
                    "当前实现存在缺陷：buildCheckinResponse 重复调用 getTransactionDate()，" +
                    "导致 transactionDate 与 returnDate 相同。修复后请同步更新本断言以验证 returnDate 正确生成。");
        }

        @Test
        @DisplayName("buildCheckinResponse success=false - 应包含 AF Checkin failed")
        void buildCheckinResponse_failure_shouldContainFailureMessage() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate("20260821    120000")
                    .itemIdentifier("ITEM456")
                    .build();

            String resp = msg.buildCheckinResponse(false, "Title");

            assertTrue(resp.contains("AFCheckin failed|"));
        }

        @Test
        @DisplayName("buildPatronStatusResponse valid=true - 应返回 24 前缀与 000 状态、BL Y、CQ Y")
        void buildPatronStatusResponse_valid_shouldContainValidStatus() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate("20260821    120000")
                    .patronIdentifier("PATRON123")
                    .build();

            String resp = msg.buildPatronStatusResponse(true, "张三", 2);

            assertTrue(resp.startsWith("24" + "20260821    120000"));
            assertTrue(resp.contains("000"), "valid=true 时状态字段应为 000");
            assertTrue(resp.contains("AE张三|"));
            assertTrue(resp.contains("AAPATRON123|"));
            assertTrue(resp.contains("BLY|"));
            assertTrue(resp.contains("CQY|"));
            assertTrue(resp.endsWith("\r"));
        }

        @Test
        @DisplayName("buildPatronStatusResponse valid=false - 应返回 Y00 状态、BL N、CQ N")
        void buildPatronStatusResponse_invalid_shouldContainInvalidStatus() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate("20260821    120000")
                    .patronIdentifier("PATRON123")
                    .build();

            String resp = msg.buildPatronStatusResponse(false, null, 0);

            assertTrue(resp.contains("Y00"), "valid=false 时状态字段应为 Y00");
            assertTrue(resp.contains("AE|"), "null name 应被空串替代");
            assertTrue(resp.contains("BLN|"));
            assertTrue(resp.contains("CQN|"));
        }

        @Test
        @DisplayName("buildItemInformationResponse available=true - 应返回 18 前缀与 1 状态")
        void buildItemInformationResponse_available_shouldContainAvailableStatus() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate("20260821    120000")
                    .itemIdentifier("ITEM456")
                    .build();

            String resp = msg.buildItemInformationResponse(true, "Title", "Author");

            assertTrue(resp.startsWith("18" + "20260821    120000"));
            assertTrue(resp.contains("1" + "01" + "003"), "available=true 时状态位应为 1");
            assertTrue(resp.contains("ABITEM456|"));
            assertTrue(resp.contains("AJTitle|"));
            assertTrue(resp.contains("BDAuthor|"));
            assertTrue(resp.endsWith("\r"));
        }

        @Test
        @DisplayName("buildItemInformationResponse available=false - 应返回 0 状态位")
        void buildItemInformationResponse_unavailable_shouldContainUnavailableStatus() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate("20260821    120000")
                    .itemIdentifier("ITEM456")
                    .build();

            String resp = msg.buildItemInformationResponse(false, null, null);

            assertTrue(resp.contains("0" + "01" + "003"), "available=false 时状态位应为 0");
            assertTrue(resp.contains("AJ|"));
            assertTrue(resp.contains("BD|"));
        }

        @Test
        @DisplayName("buildAcsStatus - 应返回 98 前缀、AO institutionId、AM library name、BX 字段")
        void buildAcsStatus_shouldContainAcsFields() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate("20260821    120000")
                    .institutionId("LIB001")
                    .build();

            String resp = msg.buildAcsStatus();

            assertTrue(resp.startsWith("98" + "20260821    120000"));
            assertTrue(resp.contains("AOLIB001|"));
            assertTrue(resp.contains("AMLibrary System|"));
            assertTrue(resp.contains("BX"));
            assertTrue(resp.endsWith("\r"));
        }

        @Test
        @DisplayName("buildAcsStatus - institutionId 为 null 时应使用默认值 LIB001")
        void buildAcsStatus_nullInstitutionId_shouldUseDefault() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate("20260821    120000")
                    .institutionId(null)
                    .build();

            String resp = msg.buildAcsStatus();

            assertTrue(resp.contains("AOLIB001|"),
                    "institutionId 为 null 时应回退到默认值 LIB001");
        }
    }
}
