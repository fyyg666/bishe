package com.library.system.sip2;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SIP2 协议消息解析与构建测试
 * <p>
 * Sip2Message.parse 直接对自研设备（SC/ACS）上报的原始字符串做定长截取与
 * 变长字段提取，属于典型解析逻辑：定长 extract 在长度不足时返回空串、
 * extractVar 依赖 '|' 或 '\r' 作为分隔符。此前 parse 与各 buildXxx 方法
 * 均无测试，任何越界或分隔符处理回归都会直接影响自助设备借还书。本测试
 * 覆盖全部 7 个已知消息码、未知码兜底、定长不足与变长缺分隔符边界。
 * </p>
 */
@DisplayName("Sip2Message 协议解析与构建测试")
class Sip2MessageTest {

    /** SIP2 日期格式: yyyyMMdd + 4 空格 + HHmmss = 18 字符 */
    private static final String TX_DATE = "20260101    120000";
    private static final String DUE_DATE = "20260110    120000";
    private static final String RETURN_DATE = "20260102    120000";

    // ============================== parse 各消息码 ==============================
    @Nested
    @DisplayName("parse 按消息码路由解析")
    class ParseByCodeTests {

        @Test
        @DisplayName("23 Patron Status Request")
        void parsePatronStatus() {
            String raw = "23" + TX_DATE + "AOINST001|AAR001|ACterm|ADpwd|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("23", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("INST001", msg.getInstitutionId());
            assertEquals("R001", msg.getPatronIdentifier());
            assertEquals("term", msg.getTerminalPassword());
            assertEquals("pwd", msg.getPatronPassword());
        }

        @Test
        @DisplayName("35 End Session")
        void parseEndSession() {
            String raw = "35" + TX_DATE + "AOINST|Aapatron|ACterm|ADpwd|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("35", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("INST", msg.getInstitutionId());
            assertEquals("patron", msg.getPatronIdentifier());
            assertEquals("pwd", msg.getPatronPassword());
        }

        @Test
        @DisplayName("63 Patron Information")
        void parsePatronInformation() {
            String raw = "63" + TX_DATE + "AOINST|Aapatron|ACterm|ADpwd|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("63", msg.getCode());
            assertEquals("patron", msg.getPatronIdentifier());
            assertEquals("pwd", msg.getPatronPassword());
        }

        @Test
        @DisplayName("09 Checkin 解析 returnDate 与 item 字段")
        void parseCheckin() {
            String raw = "09" + TX_DATE + RETURN_DATE
                    + "AOINST|ABitem|ACterm|CHprop|BIcancel|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("09", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals(RETURN_DATE, msg.getReturnDate());
            assertEquals("item", msg.getItemIdentifier());
            assertEquals("prop", msg.getItemProperties());
            assertEquals("cancel", msg.getCancel());
        }

        @Test
        @DisplayName("29 Checkout 解析 nbDueDate 与全部变长字段")
        void parseCheckout() {
            String raw = "29" + TX_DATE + DUE_DATE
                    + "AOINST|Aapatron|ABitem|ACterm|ADpwd|CHprop|BOfee|BIcancel|BVmag|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("29", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals(DUE_DATE, msg.getNbDueDate());
            assertEquals("patron", msg.getPatronIdentifier());
            assertEquals("item", msg.getItemIdentifier());
            assertEquals("pwd", msg.getPatronPassword());
            assertEquals("prop", msg.getItemProperties());
            assertEquals("fee", msg.getFeeAcknowledged());
            assertEquals("cancel", msg.getCancel());
            assertEquals("mag", msg.getMagneticMedia());
        }

        @Test
        @DisplayName("17 Item Information")
        void parseItemInformation() {
            String raw = "17" + TX_DATE + "AOINST|ABitem|ACterm|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("17", msg.getCode());
            assertEquals("item", msg.getItemIdentifier());
            assertEquals("INST", msg.getInstitutionId());
        }

        @Test
        @DisplayName("93 SC Status")
        void parseScStatus() {
            String raw = "93" + TX_DATE + "AOINST|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("93", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("INST", msg.getInstitutionId());
        }

        @Test
        @DisplayName("未知消息码不抛异常，仅设置 code")
        void parseUnknownCodeDoesNotCrash() {
            Sip2Message msg = Sip2Message.parse("99someunknownpayload");
            assertEquals("99", msg.getCode());
        }
    }

    // ============================== 边界条件 ==============================
    @Nested
    @DisplayName("定长/变长提取的边界处理")
    class BoundaryTests {

        @Test
        @DisplayName("定长字段长度不足时返回空串而非越界")
        void fixedLengthExtractionShortInput() {
            // raw 仅 "23" + 5 字符，远不足 2+18 的定长要求
            Sip2Message msg = Sip2Message.parse("23short");
            assertEquals("23", msg.getCode());
            assertEquals("", msg.getTransactionDate());
            assertEquals("", msg.getInstitutionId());
        }

        @Test
        @DisplayName("变长字段缺失分隔符时读取至字符串末尾")
        void varFieldWithoutTerminatorReadsToEnd() {
            // AO 字段位于末尾且无 '|' 终止
            Sip2Message msg = Sip2Message.parse("93" + TX_DATE + "AOINST");
            assertEquals("INST", msg.getInstitutionId());
        }

        @Test
        @DisplayName("变长字段值为空(紧跟分隔符)返回空串")
        void varFieldEmptyValue() {
            Sip2Message msg = Sip2Message.parse("93" + TX_DATE + "AO|");
            assertEquals("", msg.getInstitutionId());
        }

        @Test
        @DisplayName("变长字段以 \\r 作为分隔符终止")
        void varFieldTerminatedByCr() {
            Sip2Message msg = Sip2Message.parse("93" + TX_DATE + "AOINST\rtrailing");
            assertEquals("INST", msg.getInstitutionId());
        }

        @Test
        @DisplayName("未出现的字段标签返回空串")
        void missingTagReturnsEmpty() {
            Sip2Message msg = Sip2Message.parse("29" + TX_DATE + DUE_DATE + "AOINST|");
            assertEquals("", msg.getPatronIdentifier());
            assertEquals("", msg.getItemIdentifier());
        }
    }

    // ============================== 响应消息构建 ==============================
    @Nested
    @DisplayName("buildXxx 响应消息构建")
    class BuilderTests {

        private Sip2Message baseMessage() {
            return Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .institutionId("LIB001")
                    .patronIdentifier("R001")
                    .itemIdentifier("ITEM1")
                    .build();
        }

        @Test
        @DisplayName("buildAcsStatus 生成完整 ACS 状态报文")
        void buildAcsStatus() {
            String result = baseMessage().buildAcsStatus();
            String expected = "98" + TX_DATE
                    + "11111111111111"
                    + "AOLIB001|AMLibrary System|BXYYYYMMDDHHMMSS|\r";
            assertEquals(expected, result);
        }

        @Test
        @DisplayName("buildAcsStatus 在 institutionId 为空时回退默认 LIB001")
        void buildAcsStatusDefaultInstitution() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .build();
            String result = msg.buildAcsStatus();
            assertTrue(result.contains("AOLIB001|"), "应回退到默认机构 LIB001");
        }

        @Test
        @DisplayName("buildCheckoutResponse 成功包含成功位与到期日")
        void buildCheckoutResponseSuccess() {
            String result = baseMessage().buildCheckoutResponse(true, "Java Book", DUE_DATE);
            String expected = "29" + TX_DATE + "11" + "NN" + DUE_DATE
                    + "AAR001|ABITEM1|AJJava Book|AH" + DUE_DATE + "|\r";
            assertEquals(expected, result);
        }

        @Test
        @DisplayName("buildCheckoutResponse 失败包含失败位与 AF 错误段")
        void buildCheckoutResponseFailure() {
            String result = baseMessage().buildCheckoutResponse(false, "Java Book", DUE_DATE);
            String expected = "29" + TX_DATE + "00" + "NN" + DUE_DATE
                    + "AAR001|ABITEM1|AJJava Book|AH" + DUE_DATE + "|"
                    + "AFCheckout failed|\r";
            assertEquals(expected, result);
        }

        @Test
        @DisplayName("buildCheckinResponse 成功包含两次 transactionDate")
        void buildCheckinResponseSuccess() {
            String result = baseMessage().buildCheckinResponse(true, "Java Book");
            String expected = "09" + TX_DATE + TX_DATE + "1" + "NN"
                    + "ABITEM1|AJJava Book|\r";
            assertEquals(expected, result);
        }

        @Test
        @DisplayName("buildCheckinResponse 失败包含 AF 错误段")
        void buildCheckinResponseFailure() {
            String result = baseMessage().buildCheckinResponse(false, "Java Book");
            String expected = "09" + TX_DATE + TX_DATE + "0" + "NN"
                    + "ABITEM1|AJJava Book|AFCheckin failed|\r";
            assertEquals(expected, result);
        }

        @Test
        @DisplayName("buildPatronStatusResponse 合法读者返回 000 与 Y 校验位")
        void buildPatronStatusResponseValid() {
            String result = baseMessage().buildPatronStatusResponse(true, "Alice", 3);
            String expected = "24" + TX_DATE + "000"
                    + "AEAlice|AAR001|BLY|CQY|\r";
            assertEquals(expected, result);
        }

        @Test
        @DisplayName("buildPatronStatusResponse 非法读者返回 Y00 与 N 校验位")
        void buildPatronStatusResponseInvalid() {
            String result = baseMessage().buildPatronStatusResponse(false, "Alice", 0);
            String expected = "24" + TX_DATE + "Y00"
                    + "AEAlice|AAR001|BLN|CQN|\r";
            assertEquals(expected, result);
        }

        @Test
        @DisplayName("buildItemInformationResponse 可用与不可用状态")
        void buildItemInformationResponse() {
            String available = baseMessage().buildItemInformationResponse(true, "Java Book", "Author");
            assertEquals("18" + TX_DATE + "1" + "01" + "003"
                    + "ABITEM1|AJJava Book|BDAuthor|\r", available);

            String unavailable = baseMessage().buildItemInformationResponse(false, "Java Book", "Author");
            assertEquals("18" + TX_DATE + "0" + "01" + "003"
                    + "ABITEM1|AJJava Book|BDAuthor|\r", unavailable);
        }
    }

    // ============================== getTransactionDate 默认值 ==============================
    @Nested
    @DisplayName("getTransactionDate 默认行为")
    class TransactionDateDefaultTests {

        @Test
        @DisplayName("未设置 transactionDate 时返回当前时间的 18 字符格式串")
        void defaultTransactionDateIsFormattedNow() {
            Sip2Message msg = new Sip2Message();
            String date = msg.getTransactionDate();
            assertNotNull(date);
            // yyyyMMdd(8) + 4 空格 + HHmmss(6) = 18
            assertEquals(18, date.length());
            assertTrue(date.contains("    "), "应包含 4 个空格分隔符");
        }

        @Test
        @DisplayName("已设置 transactionDate 时原样返回")
        void setTransactionDateReturnedAsIs() {
            Sip2Message msg = Sip2Message.builder().transactionDate(TX_DATE).build();
            assertEquals(TX_DATE, msg.getTransactionDate());
        }
    }
}
