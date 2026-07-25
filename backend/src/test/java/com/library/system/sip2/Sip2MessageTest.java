package com.library.system.sip2;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SIP2 协议消息解析与构建测试
 * <p>
 * {@link Sip2Message#parse(String)} 使用裸 substring/indexOf 解析网络协议报文，
 * 没有任何输入长度校验。任何解析回归都会导致自助借还设备通信失败。
 * 锁定各消息码的字段抽取与短包降级行为，并验证响应构建器的协议格式。
 * </p>
 */
@DisplayName("Sip2Message 单元测试")
class Sip2MessageTest extends BaseTest {

    private static final String TX_DATE = "20260101    120000";

    @Nested
    @DisplayName("parse - 各消息码字段抽取")
    class ParseTests {

        @Test
        void parse_checkout_shouldExtractAllFields() {
            // 29 + 18位交易日期 + 18位应还日期 + 变长字段
            String raw = "29" + TX_DATE + TX_DATE
                    + "AOLIB001|AApatron001|ABitem001|ACterm-pwd|ADpatron-pwd|"
                    + "CHprops|BOY|BIN|BVMAG|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("29", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals(TX_DATE, msg.getNbDueDate());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("patron001", msg.getPatronIdentifier());
            assertEquals("item001", msg.getItemIdentifier());
            assertEquals("term-pwd", msg.getTerminalPassword());
            assertEquals("patron-pwd", msg.getPatronPassword());
            assertEquals("props", msg.getItemProperties());
            assertEquals("Y", msg.getFeeAcknowledged());
            assertEquals("N", msg.getCancel());
            assertEquals("MAG", msg.getMagneticMedia());
        }

        @Test
        void parse_checkin_shouldExtractReturnDateAndItem() {
            // 09 + 18位交易日期 + 18位归还日期 + 变长字段
            String raw = "09" + TX_DATE + TX_DATE
                    + "AOLIB001|ABitem002|ACterm-pwd|CHprops|BIN|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("09", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals(TX_DATE, msg.getReturnDate());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("item002", msg.getItemIdentifier());
            assertEquals("term-pwd", msg.getTerminalPassword());
            assertEquals("props", msg.getItemProperties());
            assertEquals("N", msg.getCancel());
        }

        @Test
        void parse_patronStatus_shouldExtractPatronIdentifier() {
            String raw = "23" + TX_DATE + "AOLIB001|AApatron999|ACpwd|ADpatron-pwd|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("23", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("patron999", msg.getPatronIdentifier());
        }

        @Test
        void parse_itemInformation_shouldExtractItemIdentifier() {
            String raw = "17" + TX_DATE + "AOLIB001|ABitem555|ACpwd|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("17", msg.getCode());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("item555", msg.getItemIdentifier());
        }

        @Test
        void parse_scStatus_shouldExtractInstitutionId() {
            String raw = "93" + TX_DATE + "AOLIB001|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("93", msg.getCode());
            assertEquals("LIB001", msg.getInstitutionId());
        }

        @Test
        void parse_unknownCode_shouldReturnMessageWithCodeOnly() {
            Sip2Message msg = Sip2Message.parse("99XYZ");
            assertEquals("99", msg.getCode());
            assertNull(msg.getInstitutionId());
        }

        @Test
        void parse_codeOnlyMessage_shouldNotThrowAndFieldsEmpty() {
            // 仅含2位消息码，extract 应返回空串而非抛出越界异常
            Sip2Message msg = Sip2Message.parse("23");
            assertEquals("23", msg.getCode());
            assertEquals("", msg.getTransactionDate());
            assertEquals("", msg.getInstitutionId());
            assertEquals("", msg.getPatronIdentifier());
        }

        @Test
        void parse_missingOptionalField_shouldReturnEmptyForThatField() {
            // 缺少 AC 终端密码
            String raw = "29" + TX_DATE + TX_DATE + "AOLIB001|AApatron001|ABitem001|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("", msg.getTerminalPassword());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("patron001", msg.getPatronIdentifier());
        }

        @Test
        void parse_varFieldTerminatedByCarriageReturn_shouldExtractCorrectly() {
            // extractVar 同时识别 | 和 \r 作为终止符
            String raw = "23" + TX_DATE + "AOLIB001\rAApatron001\r";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("patron001", msg.getPatronIdentifier());
        }
    }

    @Nested
    @DisplayName("getTransactionDate - 缺省值降级")
    class TransactionDateTests {
        @Test
        void getTransactionDate_whenNull_shouldReturnCurrentTimeFormatted() {
            Sip2Message msg = new Sip2Message();
            // 不应抛异常，且应符合 yyyyMMdd    HHmmss 格式（18字符）
            String date = msg.getTransactionDate();
            assertNotNull(date);
            assertEquals(18, date.length());
        }

        @Test
        void getTransactionDate_whenSet_shouldReturnValue() {
            Sip2Message msg = Sip2Message.builder().transactionDate(TX_DATE).build();
            assertEquals(TX_DATE, msg.getTransactionDate());
        }
    }

    @Nested
    @DisplayName("响应构建器 - 协议格式")
    class BuilderTests {

        @Test
        void buildAcsStatus_shouldStartWithCode98AndContainInstitutionId() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .institutionId("LIB001")
                    .build();

            String response = msg.buildAcsStatus();

            assertTrue(response.startsWith("98" + TX_DATE), "应以98+交易日期开头");
            assertTrue(response.contains("AOLIB001|"), "应包含机构ID");
            assertTrue(response.contains("AMLibrary System|"), "应包含系统名称");
            assertTrue(response.endsWith("\r"), "应以\\r结尾");
        }

        @Test
        void buildAcsStatus_whenInstitutionIdNull_shouldUseDefault() {
            Sip2Message msg = Sip2Message.builder().transactionDate(TX_DATE).build();
            String response = msg.buildAcsStatus();
            assertTrue(response.contains("AOLIB001|"), "缺省机构ID应为LIB001");
        }

        @Test
        void buildCheckoutResponse_success_shouldContainSuccessMarkersAndTitle() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .patronIdentifier("patron001")
                    .itemIdentifier("item001")
                    .build();

            String response = msg.buildCheckoutResponse(true, "Book Title", "20260201    120000");

            assertTrue(response.startsWith("29" + TX_DATE), "应以29+交易日期开头");
            assertTrue(response.contains("11"), "成功时应包含11标记");
            assertTrue(response.contains("AApatron001|"), "应包含读者标识");
            assertTrue(response.contains("ABitem001|"), "应包含馆藏标识");
            assertTrue(response.contains("AJBook Title|"), "应包含书名");
            assertFalse(response.contains("AF"), "成功时不应包含AF失败消息");
        }

        @Test
        void buildCheckoutResponse_failure_shouldContainFailureMessage() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .patronIdentifier("patron001")
                    .itemIdentifier("item001")
                    .build();

            String response = msg.buildCheckoutResponse(false, "Book Title", "20260201    120000");

            assertTrue(response.contains("00"), "失败时应包含00标记");
            assertTrue(response.contains("AFCheckout failed|"), "应包含AF失败消息");
        }

        @Test
        void buildCheckinResponse_shouldStartWithCode09AndContainItem() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .itemIdentifier("item002")
                    .build();

            String response = msg.buildCheckinResponse(true, "Returned Book");

            assertTrue(response.startsWith("09" + TX_DATE), "应以09+交易日期开头");
            assertTrue(response.contains("ABitem002|"), "应包含馆藏标识");
            assertTrue(response.contains("AJReturned Book|"), "应包含书名");
            assertFalse(response.contains("AF"), "成功时不应包含AF");
        }

        @Test
        void buildCheckinResponse_failure_shouldContainCheckinFailed() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .itemIdentifier("item002")
                    .build();

            String response = msg.buildCheckinResponse(false, "Returned Book");
            assertTrue(response.contains("AFCheckin failed|"));
        }

        @Test
        void buildPatronStatusResponse_valid_shouldContain000AndYesFlags() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .patronIdentifier("patron001")
                    .build();

            String response = msg.buildPatronStatusResponse(true, "张三", 3);

            assertTrue(response.startsWith("24" + TX_DATE), "应以24+交易日期开头");
            assertTrue(response.contains("000"), "有效时应包含000状态");
            assertTrue(response.contains("AE张三|"), "应包含读者姓名");
            assertTrue(response.contains("BLY|"), "应包含BLY");
            assertTrue(response.contains("CQY|"), "应包含CQY");
        }

        @Test
        void buildPatronStatusResponse_invalid_shouldContainY00AndNoFlags() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .patronIdentifier("patron001")
                    .build();

            String response = msg.buildPatronStatusResponse(false, "张三", 0);

            assertTrue(response.contains("Y00"), "无效时应包含Y00状态");
            assertTrue(response.contains("BLN|"), "应包含BLN");
            assertTrue(response.contains("CQN|"), "应包含CQN");
        }

        @Test
        void buildItemInformationResponse_available_shouldContain1() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .itemIdentifier("item003")
                    .build();

            String response = msg.buildItemInformationResponse(true, "Title", "Author");

            assertTrue(response.startsWith("18" + TX_DATE), "应以18+交易日期开头");
            assertTrue(response.contains("1"), "可用时应包含1");
            assertTrue(response.contains("ABitem003|"), "应包含馆藏标识");
            assertTrue(response.contains("AJTitle|"), "应包含书名");
            assertTrue(response.contains("BDAuthor|"), "应包含作者");
        }

        @Test
        void buildItemInformationResponse_unavailable_shouldContain0() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .itemIdentifier("item003")
                    .build();

            String response = msg.buildItemInformationResponse(false, "Title", "Author");
            // 不可用时第二位为0
            assertTrue(response.startsWith("18" + TX_DATE + "0"));
        }
    }
}
