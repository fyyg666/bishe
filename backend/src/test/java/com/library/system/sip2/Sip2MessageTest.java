package com.library.system.sip2;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link Sip2Message} 单元测试。
 * <p>
 * 该类承担 SIP2 协议报文的解析与构造，是自助借还设备（SC）与图书馆系统（ACS）之间
 * 通信的协议边界。解析逻辑涉及固定偏移截取、变长字段标识符（AO/AA/AB 等）定位、
 * 字段分隔符（| / \r）处理以及短串越界兜底，属典型的"解析复杂逻辑"，此前完全无测试覆盖。
 * 协议解析一旦回归将导致借还设备无法识别读者/图书或返回错误响应，影响业务关键流程。
 * 本测试覆盖所有支持的报文类型解析、构造响应的格式不变量及边界条件。
 * </p>
 */
@DisplayName("Sip2Message 协议解析与构造测试")
class Sip2MessageTest extends BaseTest {

    // ==================== parse 各报文类型 ====================

    @Nested
    @DisplayName("parse 报文解析")
    class ParseTests {

        @Test
        @DisplayName("parse Patron Status Request (23) - 解析交易时间与各变长字段")
        void parsePatronStatus_extractsAllFields() {
            // 23 + 18位交易时间 + AO机构|AA读者|AC终端密码|AD读者密码|
            String raw = "23" + "20260101    120000" + "AOLIB001|AA12345|ACterm|ADpass|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("23", msg.getCode());
            assertEquals("20260101    120000", msg.getTransactionDate());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("12345", msg.getPatronIdentifier());
            assertEquals("term", msg.getTerminalPassword());
            assertEquals("pass", msg.getPatronPassword());
        }

        @Test
        @DisplayName("parse End Session (35) - 解析字段与 23 一致")
        void parseEndSession_extractsFields() {
            String raw = "35" + "20260101    120000" + "AOLIB|AAreader1|ACterm|ADpwd|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("35", msg.getCode());
            assertEquals("LIB", msg.getInstitutionId());
            assertEquals("reader1", msg.getPatronIdentifier());
            assertEquals("term", msg.getTerminalPassword());
            assertEquals("pwd", msg.getPatronPassword());
        }

        @Test
        @DisplayName("parse Patron Information (63) - 解析字段")
        void parsePatronInformation_extractsFields() {
            String raw = "63" + "20260101    120000" + "AOLIB|AAreader1|ACterm|ADpwd|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("63", msg.getCode());
            assertEquals("reader1", msg.getPatronIdentifier());
            assertEquals("LIB", msg.getInstitutionId());
        }

        @Test
        @DisplayName("parse Checkin (09) - 解析交易时间与归还时间及物品字段")
        void parseCheckin_extractsReturnDateAndItemFields() {
            // 09 + 18位交易时间 + 18位归还时间 + AO|AB物品|AC|CH属性|BI取消|
            String raw = "09"
                    + "20260101    120000"
                    + "20260102    130000"
                    + "AOLIB|ABITEM001|ACterm|CHprops|BIY|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("09", msg.getCode());
            assertEquals("20260101    120000", msg.getTransactionDate());
            assertEquals("20260102    130000", msg.getReturnDate());
            assertEquals("ITEM001", msg.getItemIdentifier());
            assertEquals("props", msg.getItemProperties());
            assertEquals("Y", msg.getCancel());
        }

        @Test
        @DisplayName("parse Checkout (29) - 解析到期时间与所有借出字段")
        void parseCheckout_extractsAllFields() {
            // 29 + 18位交易时间 + 18位到期时间 + 变长字段
            String raw = "29"
                    + "20260101    120000"
                    + "20260201    120000"
                    + "AOLIB|AAreader1|ABitem1|ACterm|ADpwd|CHprops|BOY|BIN|BVM|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("29", msg.getCode());
            assertEquals("20260201    120000", msg.getNbDueDate());
            assertEquals("reader1", msg.getPatronIdentifier());
            assertEquals("item1", msg.getItemIdentifier());
            assertEquals("Y", msg.getFeeAcknowledged());
            assertEquals("N", msg.getCancel());
            assertEquals("M", msg.getMagneticMedia());
        }

        @Test
        @DisplayName("parse Item Information (17) - 解析物品标识")
        void parseItemInformation_extractsFields() {
            String raw = "17" + "20260101    120000" + "AOLIB|ABitem1|ACterm|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("17", msg.getCode());
            assertEquals("item1", msg.getItemIdentifier());
            assertEquals("LIB", msg.getInstitutionId());
        }

        @Test
        @DisplayName("parse SC Status (93) - 解析交易时间与机构")
        void parseScStatus_extractsFields() {
            String raw = "93" + "20260101    120000" + "AOLIB|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("93", msg.getCode());
            assertEquals("LIB", msg.getInstitutionId());
        }

        @Test
        @DisplayName("parse 未识别的报文 code - 不抛异常，仅设置 code")
        void parseUnknownCode_setsCodeOnlyNoException() {
            String raw = "99something";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("99", msg.getCode());
            // 其他字段保持默认（null）
            assertNull(msg.getInstitutionId());
            assertNull(msg.getPatronIdentifier());
        }

        @Test
        @DisplayName("parse 缺失变长字段 - extractVar 返回空串而非 null")
        void parseMissingVarFields_returnsEmptyString() {
            // 仅包含 code 与交易时间，无任何变长字段
            String raw = "23" + "20260101    120000";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("23", msg.getCode());
            assertEquals("", msg.getInstitutionId());
            assertEquals("", msg.getPatronIdentifier());
            assertEquals("", msg.getTerminalPassword());
            assertEquals("", msg.getPatronPassword());
        }

        @Test
        @DisplayName("parse 短于固定字段长度的报文 - extract 返回空串兜底，不抛越界异常")
        void parseShortMessage_doesNotThrow() {
            // 仅 2 字节 code，无交易时间
            String raw = "23";

            assertDoesNotThrow(() -> Sip2Message.parse(raw));
            Sip2Message msg = Sip2Message.parse(raw);
            assertEquals("23", msg.getCode());
            assertEquals("", msg.getTransactionDate());
        }

        @Test
        @DisplayName("extractVar 字段以 \\r 分隔时正确截断")
        void extractVar_carriageReturnDelimiter() {
            // 使用 \r 作为分隔符而非 |
            String raw = "23" + "20260101    120000" + "AOLIB\rAAX\r";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("LIB", msg.getInstitutionId());
            assertEquals("X", msg.getPatronIdentifier());
        }

        @Test
        @DisplayName("extractVar 字段为最后一个且无分隔符 - 截取到字符串末尾")
        void extractVar_noTrailingDelimiter() {
            String raw = "23" + "20260101    120000" + "AOLIB";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("LIB", msg.getInstitutionId());
        }
    }

    // ==================== getTransactionDate 默认值 ====================

    @Nested
    @DisplayName("getTransactionDate 默认时间生成")
    class TransactionDateTests {

        @Test
        @DisplayName("transactionDate 为 null - 自动生成符合 yyyyMMdd    HHmmss 格式的当前时间")
        void nullTransactionDate_generatesNow() {
            Sip2Message msg = Sip2Message.builder().build();

            String date = msg.getTransactionDate();

            assertNotNull(date);
            // 格式：8位日期 + 4个空格 + 6位时间 = 18 字符
            assertEquals(18, date.length());
            // 前 8 位应为数字（日期）
            assertTrue(date.substring(0, 8).matches("\\d{8}"),
                    "前8位应为 yyyyMMdd 数字日期");
            // 第 9-12 位应为 4 个空格
            assertEquals("    ", date.substring(8, 12),
                    "日期与时间之间应为 4 个空格");
            // 后 6 位应为数字（时间）
            assertTrue(date.substring(12).matches("\\d{6}"),
                    "后6位应为 HHmmss 数字时间");
        }

        @Test
        @DisplayName("transactionDate 已设置 - 原样返回不重新生成")
        void presetTransactionDate_returnedAsIs() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate("20251231    235959")
                    .build();

            assertEquals("20251231    235959", msg.getTransactionDate());
        }
    }

    // ==================== build 响应构造 ====================

    @Nested
    @DisplayName("build* 响应报文构造")
    class BuildResponseTests {

        @Test
        @DisplayName("buildAcsStatus - 以 98 开头，包含机构ID与 AM/BX 字段，以 \\r 结尾")
        void buildAcsStatus_formatCorrect() {
            Sip2Message msg = Sip2Message.builder()
                    .institutionId("LIB001")
                    .build();

            String resp = msg.buildAcsStatus();

            assertNotNull(resp);
            assertTrue(resp.startsWith("98"), "ACS Status 响应应以 98 开头");
            assertTrue(resp.contains("AOLIB001|"), "应包含机构ID字段");
            assertTrue(resp.contains("AMLibrary System|"), "应包含 AM 字段");
            assertTrue(resp.contains("BX"), "应包含 BX 字段");
            assertTrue(resp.endsWith("\r"), "应以 \\r 结尾");
        }

        @Test
        @DisplayName("buildAcsStatus - institutionId 为 null 时使用默认 LIB001")
        void buildAcsStatus_nullInstitution_usesDefault() {
            Sip2Message msg = Sip2Message.builder().build();

            String resp = msg.buildAcsStatus();

            assertTrue(resp.contains("AOLIB001|"));
        }

        @Test
        @DisplayName("buildCheckoutResponse 成功 - 包含成功标识 11 与到期时间")
        void buildCheckoutResponse_success() {
            Sip2Message msg = Sip2Message.builder()
                    .patronIdentifier("reader1")
                    .itemIdentifier("item1")
                    .build();

            String resp = msg.buildCheckoutResponse(true, "Book Title", "20260201    120000");

            assertTrue(resp.startsWith("29"));
            // success=true → 两个 '1' 标识位
            assertTrue(resp.contains("11NN"));
            assertTrue(resp.contains("AAreader1|"));
            assertTrue(resp.contains("ABitem1|"));
            assertTrue(resp.contains("AJBook Title|"));
            assertTrue(resp.contains("AH20260201    120000|"));
            // 成功时不应包含 AF 失败字段
            assertFalse(resp.contains("AF"));
            assertTrue(resp.endsWith("\r"));
        }

        @Test
        @DisplayName("buildCheckoutResponse 失败 - 包含失败标识 00 与 AF 失败消息")
        void buildCheckoutResponse_failure() {
            Sip2Message msg = Sip2Message.builder()
                    .patronIdentifier("reader1")
                    .itemIdentifier("item1")
                    .build();

            String resp = msg.buildCheckoutResponse(false, "Title", "20260201    120000");

            // success=false → 两个 '0' 标识位
            assertTrue(resp.contains("00NN"));
            assertTrue(resp.contains("AFCheckout failed|"));
        }

        @Test
        @DisplayName("buildCheckinResponse 成功 - 包含物品ID与标题")
        void buildCheckinResponse_success() {
            Sip2Message msg = Sip2Message.builder()
                    .itemIdentifier("item1")
                    .build();

            String resp = msg.buildCheckinResponse(true, "Returned Book");

            assertTrue(resp.startsWith("09"));
            assertTrue(resp.contains("ABitem1|"));
            assertTrue(resp.contains("AJReturned Book|"));
            assertFalse(resp.contains("AF"));
            assertTrue(resp.endsWith("\r"));
        }

        @Test
        @DisplayName("buildCheckinResponse 失败 - 包含 AF Checkin failed")
        void buildCheckinResponse_failure() {
            Sip2Message msg = Sip2Message.builder()
                    .itemIdentifier("item1")
                    .build();

            String resp = msg.buildCheckinResponse(false, "Title");

            assertTrue(resp.contains("AFCheckin failed|"));
        }

        @Test
        @DisplayName("buildPatronStatusResponse 合法 - 000 状态码与 Y 校验通过")
        void buildPatronStatusResponse_valid() {
            Sip2Message msg = Sip2Message.builder()
                    .patronIdentifier("reader1")
                    .build();

            String resp = msg.buildPatronStatusResponse(true, "Alice", 3);

            assertTrue(resp.startsWith("24"));
            assertTrue(resp.contains("000"), "合法时状态码应为 000");
            assertTrue(resp.contains("AEAlice|"));
            assertTrue(resp.contains("AAreader1|"));
            assertTrue(resp.contains("BLY|"));
            assertTrue(resp.contains("CQY|"));
        }

        @Test
        @DisplayName("buildPatronStatusResponse 无效 - Y00 状态码与 N 校验")
        void buildPatronStatusResponse_invalid() {
            Sip2Message msg = Sip2Message.builder()
                    .patronIdentifier("reader1")
                    .build();

            String resp = msg.buildPatronStatusResponse(false, "Unknown", 0);

            assertTrue(resp.contains("Y00"), "无效时状态码应为 Y00");
            assertTrue(resp.contains("BLN|"));
            assertTrue(resp.contains("CQN|"));
        }

        @Test
        @DisplayName("buildItemInformationResponse 可用 - 状态 1 与物品信息")
        void buildItemInformationResponse_available() {
            Sip2Message msg = Sip2Message.builder()
                    .itemIdentifier("item1")
                    .build();

            String resp = msg.buildItemInformationResponse(true, "Title", "Author");

            assertTrue(resp.startsWith("18"));
            assertTrue(resp.contains("1"), "available=true → 状态位 1");
            assertTrue(resp.contains("ABitem1|"));
            assertTrue(resp.contains("AJTitle|"));
            assertTrue(resp.contains("BDAuthor|"));
        }

        @Test
        @DisplayName("buildItemInformationResponse 不可用 - 状态 0")
        void buildItemInformationResponse_unavailable() {
            Sip2Message msg = Sip2Message.builder()
                    .itemIdentifier("item1")
                    .build();

            String resp = msg.buildItemInformationResponse(false, "Title", "Author");

            assertTrue(resp.startsWith("180"), "available=false → 状态位 0");
        }

        @Test
        @DisplayName("build 响应中 null 字段使用空串兜底，不产生 'null' 字面量")
        void buildResponse_nullFieldsUseEmptyString() {
            Sip2Message msg = Sip2Message.builder().build();

            String checkout = msg.buildCheckoutResponse(true, null, "20260201    120000");
            assertFalse(checkout.contains("null"), "不应出现 'null' 字面量");

            String checkin = msg.buildCheckinResponse(true, null);
            assertFalse(checkin.contains("null"));

            String patron = msg.buildPatronStatusResponse(true, null, 0);
            assertFalse(patron.contains("null"));

            String item = msg.buildItemInformationResponse(true, null, null);
            assertFalse(item.contains("null"));
        }
    }
}
