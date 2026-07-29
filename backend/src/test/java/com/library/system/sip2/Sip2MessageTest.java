package com.library.system.sip2;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Sip2Message 单元测试
 * <p>
 * SIP2 是图书馆自助设备（ACS/SC）通信协议，{@link Sip2Message#parse(String)} 直接处理
 * 来自外部 TCP 客户端的原始字符串，属于系统信任边界上的解析逻辑。
 * 任何 IndexOutOfBounds 异常都会导致自助借还/读者认证链路整体不可用。
 * 本测试覆盖各解析分支与边界情况，确保对正常/异常输入均行为确定。
 * </p>
 */
@DisplayName("Sip2Message 单元测试")
class Sip2MessageTest extends BaseTest {

    @Nested
    @DisplayName("parse 各分支解析")
    class ParseTests {

        @Test
        @DisplayName("PatronStatus(23)应正确解析交易日期与各字段标识")
        void parse_patronStatus() {
            // code(2) + transactionDate(18) + AO|AA|AC|AD
            String raw = "23" + "20260101    120000"
                    + "AOINST001|AApatron123|ACtermPwd|ADpatronPwd|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("23", msg.getCode());
            assertEquals("20260101    120000", msg.getTransactionDate());
            assertEquals("INST001", msg.getInstitutionId());
            assertEquals("patron123", msg.getPatronIdentifier());
            assertEquals("termPwd", msg.getTerminalPassword());
            assertEquals("patronPwd", msg.getPatronPassword());
        }

        @Test
        @DisplayName("EndSession(35)应正确解析")
        void parse_endSession() {
            String raw = "35" + "20260101    120000"
                    + "AOINST001|AApatron123|ACtermPwd|ADpatronPwd|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("35", msg.getCode());
            assertEquals("INST001", msg.getInstitutionId());
            assertEquals("patron123", msg.getPatronIdentifier());
        }

        @Test
        @DisplayName("PatronInformation(63)应正确解析")
        void parse_patronInformation() {
            String raw = "63" + "20260101    120000"
                    + "AOINST001|AApatron123|ACtermPwd|ADpatronPwd|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("63", msg.getCode());
            assertEquals("patronPwd", msg.getPatronPassword());
        }

        @Test
        @DisplayName("Checkin(09)应正确解析returnDate与itemIdentifier")
        void parse_checkin() {
            // code(2) + transactionDate(18) + returnDate(18) + 字段
            String raw = "09" + "20260101    120000" + "20260101    130000"
                    + "AOINST001|ABitem001|ACtermPwd|CHprops|BIcancel|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("09", msg.getCode());
            assertEquals("20260101    120000", msg.getTransactionDate());
            assertEquals("20260101    130000", msg.getReturnDate());
            assertEquals("INST001", msg.getInstitutionId());
            assertEquals("item001", msg.getItemIdentifier());
            assertEquals("termPwd", msg.getTerminalPassword());
            assertEquals("props", msg.getItemProperties());
            assertEquals("cancel", msg.getCancel());
        }

        @Test
        @DisplayName("Checkout(29)应正确解析nbDueDate与全部字段")
        void parse_checkout() {
            // code(2) + transactionDate(18) + nbDueDate(18) + 字段
            String raw = "29" + "20260101    120000" + "20260201    120000"
                    + "AOINST001|AApatron123|ABitem001|ACtermPwd|ADpatronPwd|"
                    + "CHprops|BOY|BIN|BVM|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("29", msg.getCode());
            assertEquals("20260201    120000", msg.getNbDueDate());
            assertEquals("patron123", msg.getPatronIdentifier());
            assertEquals("item001", msg.getItemIdentifier());
            assertEquals("props", msg.getItemProperties());
            assertEquals("Y", msg.getFeeAcknowledged());
            assertEquals("N", msg.getCancel());
            assertEquals("M", msg.getMagneticMedia());
        }

        @Test
        @DisplayName("ItemInformation(17)应正确解析itemIdentifier")
        void parse_itemInformation() {
            String raw = "17" + "20260101    120000"
                    + "AOINST001|ABitem001|ACtermPwd|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("17", msg.getCode());
            assertEquals("item001", msg.getItemIdentifier());
        }

        @Test
        @DisplayName("ScStatus(93)应正确解析institutionId")
        void parse_scStatus() {
            String raw = "93" + "20260101    120000" + "AOINST001|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("93", msg.getCode());
            assertEquals("INST001", msg.getInstitutionId());
        }

        @Test
        @DisplayName("未知code应进入default分支且仅设置code，不抛异常")
        void parse_unknownCode_doesNotThrow() {
            String raw = "99AOINST001|";
            Sip2Message msg = Sip2Message.parse(raw);
            assertEquals("99", msg.getCode());
            // 其他字段保持默认（null 或空字符串由Lombok生成）
        }
    }

    @Nested
    @DisplayName("parse 边界条件与健壮性")
    class ParseEdgeCases {

        @Test
        @DisplayName("缺少变量的raw应将缺失字段解析为空字符串而非null")
        void parse_missingVars_returnsEmptyStrings() {
            // 仅含code与transactionDate，无任何变量字段
            String raw = "23" + "20260101    120000";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("23", msg.getCode());
            assertEquals("", msg.getInstitutionId());
            assertEquals("", msg.getPatronIdentifier());
            assertEquals("", msg.getTerminalPassword());
            assertEquals("", msg.getPatronPassword());
        }

        @Test
        @DisplayName("长度不足18位的raw应将transactionDate解析为空字符串")
        void parse_shortRaw_transactionDateEmpty() {
            // code(2) + 仅2个字符，远不足18位
            String raw = "23" + "AB";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("23", msg.getCode());
            assertEquals("", msg.getTransactionDate());
        }

        @Test
        @DisplayName("变量值以\\r结尾应正确终止（不包含\\r）")
        void parse_varEndingWithCarriageReturn() {
            // 用\r作为字段分隔，验证extractVar的while条件
            String raw = "23" + "20260101    120000" + "AOINST001\r";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("INST001", msg.getInstitutionId());
        }

        @Test
        @DisplayName("raw长度小于2时应抛出StringIndexOutOfBoundsException（信任边界需上游保护）")
        void parse_rawTooShort_throwsIndexOutOfBounds() {
            // 仅1字符，无法取出code
            assertThrows(StringIndexOutOfBoundsException.class,
                    () -> Sip2Message.parse("2"));
        }

        @Test
        @DisplayName("checkin的returnDate不足18位时应解析为空字符串")
        void parse_checkinShortReturnDate() {
            // raw 总长度需 < 38（即 2+18+18）才能让 extract(raw, 20, 18) 返回空
            // 构造：code(2) + transactionDate(18) + AOI|ABi| (9字符) => 总长度 29 < 38
            String raw = "09" + "20260101    120000" + "AOI|ABi|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("", msg.getReturnDate());
            assertEquals("I", msg.getInstitutionId());
            assertEquals("i", msg.getItemIdentifier());
        }

        @Test
        @DisplayName("checkout的nbDueDate不足18位时应解析为空字符串")
        void parse_checkoutShortNbDueDate() {
            // raw 总长度需 < 38：code(2) + transactionDate(18) + AOI|AAp|ABi| (13字符) => 33 < 38
            String raw = "29" + "20260101    120000" + "AOI|AAp|ABi|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("", msg.getNbDueDate());
            assertEquals("I", msg.getInstitutionId());
            assertEquals("p", msg.getPatronIdentifier());
            assertEquals("i", msg.getItemIdentifier());
        }
    }

    @Nested
    @DisplayName("getTransactionDate 默认值")
    class TransactionDateDefaultTests {

        @Test
        @DisplayName("未设置transactionDate时应返回当前时间格式化字符串（不返回null）")
        void getTransactionDate_whenNull_returnsCurrentTime() {
            Sip2Message msg = new Sip2Message();
            // 未调用setTransactionDate
            String date = msg.getTransactionDate();
            assertNotNull(date);
            assertEquals(18, date.length());
            // 格式: yyyyMMdd    HHmmss (含4个空格)
            assertEquals("    ", date.substring(8, 12));
        }

        @Test
        @DisplayName("已设置transactionDate时应原样返回")
        void getTransactionDate_whenSet_returnsSetValue() {
            Sip2Message msg = new Sip2Message();
            msg.setTransactionDate("20251231    235959");
            assertEquals("20251231    235959", msg.getTransactionDate());
        }
    }

    @Nested
    @DisplayName("build* 响应构建方法")
    class BuildResponseTests {

        /** 固定 transactionDate 以避免 getTransactionDate() 返回当前时间导致断言不确定 */
        private static final String FIXED_TX_DATE = "20260101    120000";

        @Test
        @DisplayName("buildAcsStatus在institutionId为null时应使用默认值LIB001")
        void buildAcsStatus_nullInstitutionId_usesDefault() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(FIXED_TX_DATE)
                    .build();
            String result = msg.buildAcsStatus();

            assertTrue(result.startsWith("98" + FIXED_TX_DATE));
            assertTrue(result.contains("AOLIB001|"));
            assertTrue(result.contains("AMLibrary System|"));
            assertTrue(result.endsWith("\r"));
        }

        @Test
        @DisplayName("buildAcsStatus在指定institutionId时应使用指定值")
        void buildAcsStatus_specificInstitutionId() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(FIXED_TX_DATE)
                    .institutionId("MY_LIB")
                    .build();
            String result = msg.buildAcsStatus();

            assertTrue(result.contains("AOMY_LIB|"));
        }

        @Test
        @DisplayName("buildCheckoutResponse成功时应包含success标志和字段")
        void buildCheckoutResponse_success() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(FIXED_TX_DATE)
                    .patronIdentifier("patron001")
                    .itemIdentifier("item001")
                    .build();
            String result = msg.buildCheckoutResponse(true, "图书标题", "20260201    120000");

            // code(2) + txDate(18) + success(1) + renewOk(1)
            assertTrue(result.startsWith("29" + FIXED_TX_DATE + "11"));
            assertTrue(result.contains("AApatron001|"));
            assertTrue(result.contains("ABitem001|"));
            assertTrue(result.contains("AJ图书标题|"));
            assertTrue(result.contains("AH20260201    120000|"));
            // 成功时不应包含失败消息
            assertTrue(!result.contains("AFCheckout failed|"));
        }

        @Test
        @DisplayName("buildCheckoutResponse失败时应包含失败消息AF")
        void buildCheckoutResponse_failure() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(FIXED_TX_DATE)
                    .patronIdentifier("patron001")
                    .itemIdentifier("item001")
                    .build();
            String result = msg.buildCheckoutResponse(false, "图书标题", "20260201    120000");

            assertTrue(result.startsWith("29" + FIXED_TX_DATE + "00"));
            assertTrue(result.contains("AFCheckout failed|"));
        }

        @Test
        @DisplayName("buildCheckinResponse成功时应包含itemIdentifier与title")
        void buildCheckinResponse_success() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(FIXED_TX_DATE)
                    .itemIdentifier("item001")
                    .build();
            String result = msg.buildCheckinResponse(true, "归还图书");

            assertTrue(result.startsWith("09" + FIXED_TX_DATE));
            assertTrue(result.contains("ABitem001|"));
            assertTrue(result.contains("AJ归还图书|"));
            assertTrue(!result.contains("AFCheckin failed|"));
        }

        @Test
        @DisplayName("buildCheckinResponse失败时应包含失败消息AF")
        void buildCheckinResponse_failure() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(FIXED_TX_DATE)
                    .itemIdentifier("item001")
                    .build();
            String result = msg.buildCheckinResponse(false, "归还图书");

            assertTrue(result.contains("AFCheckin failed|"));
        }

        @Test
        @DisplayName("buildPatronStatusResponse合法读者时应返回000与Y验证标志")
        void buildPatronStatusResponse_valid() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(FIXED_TX_DATE)
                    .patronIdentifier("patron001")
                    .build();
            String result = msg.buildPatronStatusResponse(true, "张三", 3);

            // code(2) + txDate(18) + 状态码(3) => valid="000"
            assertTrue(result.startsWith("24" + FIXED_TX_DATE + "000"));
            assertTrue(result.contains("AE张三|"));
            assertTrue(result.contains("BLY|"));
            assertTrue(result.contains("CQY|"));
        }

        @Test
        @DisplayName("buildPatronStatusResponse非法读者时应返回Y00与N验证标志")
        void buildPatronStatusResponse_invalid() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(FIXED_TX_DATE)
                    .patronIdentifier("patron001")
                    .build();
            String result = msg.buildPatronStatusResponse(false, "", 0);

            assertTrue(result.startsWith("24" + FIXED_TX_DATE + "Y00"));
            assertTrue(result.contains("BLN|"));
            assertTrue(result.contains("CQN|"));
        }

        @Test
        @DisplayName("buildItemInformationResponse可用时应返回1并包含item/title/author")
        void buildItemInformationResponse_available() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(FIXED_TX_DATE)
                    .itemIdentifier("item001")
                    .build();
            String result = msg.buildItemInformationResponse(true, "三体", "刘慈欣");

            // code(2) + txDate(18) + available(1)="1" + "01" + "003"
            assertTrue(result.startsWith("18" + FIXED_TX_DATE + "101003"));
            assertTrue(result.contains("ABitem001|"));
            assertTrue(result.contains("AJ三体|"));
            assertTrue(result.contains("BD刘慈欣|"));
        }

        @Test
        @DisplayName("buildItemInformationResponse不可用时应返回0")
        void buildItemInformationResponse_unavailable() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(FIXED_TX_DATE)
                    .itemIdentifier("item001")
                    .build();
            String result = msg.buildItemInformationResponse(false, "三体", "刘慈欣");

            // available="0"
            assertTrue(result.startsWith("18" + FIXED_TX_DATE + "001003"));
        }

        @Test
        @DisplayName("所有build*方法在patronIdentifier/itemIdentifier为null时应使用空字符串而非\"null\"")
        void buildMethods_nullIdentifiers_useEmptyStrings() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(FIXED_TX_DATE)
                    .build(); // 其余字段为null

            String checkout = msg.buildCheckoutResponse(true, null, "20260201    120000");
            assertTrue(!checkout.contains("null"));

            String checkin = msg.buildCheckinResponse(true, null);
            assertTrue(!checkin.contains("null"));

            String patron = msg.buildPatronStatusResponse(true, null, 0);
            assertTrue(!patron.contains("null"));

            String item = msg.buildItemInformationResponse(true, null, null);
            assertTrue(!item.contains("null"));
        }
    }
}
