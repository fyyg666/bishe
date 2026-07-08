package com.library.system.sip2;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Sip2Message 单元测试
 *
 * <p>Sip2Message 是 SIP2 协议（自助借还终端通信协议）的解析与构建核心，
 * 被 Sip2ServerHandler 用于将外部终端的原始报文解析为结构化消息、
 * 并将系统响应构建回符合协议的报文。协议解析对字段偏移、变长字段终止符、
 * 缺失标签的处理极其敏感，任何回归都可能导致自助借还终端无法工作。
 * 本测试覆盖各消息码的解析、变长字段边界条件与全部响应构建方法。</p>
 */
@DisplayName("Sip2Message 协议解析与构建单元测试")
class Sip2MessageTest extends BaseTest {

    // SIP2 日期格式：yyyyMMdd    HHmmss（4个空格分隔，共18字符）
    private static final String TX_DATE = "20260101    120000";
    private static final String DUE_DATE = "20260201    120000";

    @Nested
    @DisplayName("消息解析")
    class ParseTests {

        @Test
        @DisplayName("解析借出消息(29)应正确提取所有字段")
        void parse_checkout_shouldExtractAllFields() {
            String raw = "29" + TX_DATE + DUE_DATE
                    + "AOInst1|AApatron123|ABitem456|ACtermPwd|ADpatronPwd|"
                    + "CHprops|BOY|BIN|BVN|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("29", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals(DUE_DATE, msg.getNbDueDate());
            assertEquals("Inst1", msg.getInstitutionId());
            assertEquals("patron123", msg.getPatronIdentifier());
            assertEquals("item456", msg.getItemIdentifier());
            assertEquals("termPwd", msg.getTerminalPassword());
            assertEquals("patronPwd", msg.getPatronPassword());
            assertEquals("props", msg.getItemProperties());
            assertEquals("Y", msg.getFeeAcknowledged());
            assertEquals("N", msg.getCancel());
            assertEquals("N", msg.getMagneticMedia());
        }

        @Test
        @DisplayName("解析还书消息(09)应提取returnDate及条目字段")
        void parse_checkin_shouldExtractReturnDateAndItemFields() {
            String raw = "09" + TX_DATE + DUE_DATE
                    + "AOInst1|ABitem456|ACtermPwd|CHprops|BIN|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("09", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals(DUE_DATE, msg.getReturnDate());
            assertEquals("Inst1", msg.getInstitutionId());
            assertEquals("item456", msg.getItemIdentifier());
            assertEquals("termPwd", msg.getTerminalPassword());
            assertEquals("props", msg.getItemProperties());
            assertEquals("N", msg.getCancel());
        }

        @Test
        @DisplayName("解析读者状态消息(23)应提取机构与读者标识")
        void parse_patronStatus_shouldExtractInstitutionAndPatron() {
            String raw = "23" + TX_DATE + "AOInst1|AApatron123|ACtermPwd|ADpatronPwd|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("23", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("Inst1", msg.getInstitutionId());
            assertEquals("patron123", msg.getPatronIdentifier());
            assertEquals("termPwd", msg.getTerminalPassword());
            assertEquals("patronPwd", msg.getPatronPassword());
        }

        @Test
        @DisplayName("解析SC状态消息(93)应提取机构ID")
        void parse_scStatus_shouldExtractInstitutionId() {
            String raw = "93" + TX_DATE + "AOInst1|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("93", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("Inst1", msg.getInstitutionId());
        }

        @Test
        @DisplayName("未识别的消息码不应抛异常，仅设置code字段")
        void parse_unknownCode_shouldNotThrow() {
            Sip2Message msg = assertDoesNotThrow(() -> Sip2Message.parse("99unknownpayload"));
            assertEquals("99", msg.getCode());
            assertNull(msg.getInstitutionId(), "未知码不应触发任何字段解析");
        }

        @Test
        @DisplayName("变长字段以回车符结束时应正确截断")
        void parse_varFieldTerminatedByCr_shouldExtractUntilCr() {
            String raw = "23" + TX_DATE + "AOInst1\rAApatron123|";

            Sip2Message msg = Sip2Message.parse(raw);

            // AO 字段在遇到 \r 时截断，值为 Inst1
            assertEquals("Inst1", msg.getInstitutionId());
        }

        @Test
        @DisplayName("变长字段缺失对应标签时应返回空串而非null")
        void parse_missingTag_shouldReturnEmptyString() {
            String raw = "23" + TX_DATE + "AOInst1|";

            Sip2Message msg = Sip2Message.parse(raw);

            // 未提供 AA 标签
            assertEquals("", msg.getPatronIdentifier());
        }

        @Test
        @DisplayName("变长字段位于消息末尾且无分隔符时应读取到字符串末尾")
        void parse_varFieldAtEndWithoutDelimiter_shouldReadToEnd() {
            String raw = "23" + TX_DATE + "AOInst1";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("Inst1", msg.getInstitutionId());
        }

        @Test
        @DisplayName("原始报文长度不足以容纳固定字段时，固定字段应返回空串")
        void parse_shortRaw_shouldReturnEmptyFixedFields() {
            // 仅2位code，无 transactionDate
            Sip2Message msg = Sip2Message.parse("23");

            assertEquals("23", msg.getCode());
            assertEquals("", msg.getTransactionDate());
        }
    }

    @Nested
    @DisplayName("消息构建")
    class BuildTests {

        private Sip2Message baseMessage() {
            return Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .institutionId("LIB001")
                    .patronIdentifier("patron123")
                    .itemIdentifier("item456")
                    .build();
        }

        @Test
        @DisplayName("构建借出成功响应应包含成功标志、读者、条目与到期日")
        void buildCheckoutResponse_success_shouldContainSuccessFields() {
            String resp = baseMessage().buildCheckoutResponse(true, "Book Title", DUE_DATE);

            assertTrue(resp.startsWith("29" + TX_DATE), "应以29+transactionDate开头: " + resp);
            assertTrue(resp.contains("11NN"), "成功响应应包含11成功标志: " + resp);
            assertTrue(resp.contains("AApatron123|"), "应包含读者标识: " + resp);
            assertTrue(resp.contains("ABitem456|"), "应包含条目标识: " + resp);
            assertTrue(resp.contains("AJBook Title|"), "应包含书名: " + resp);
            assertTrue(resp.contains("AH" + DUE_DATE + "|"), "应包含到期日: " + resp);
            assertFalse(resp.contains("AF"), "成功响应不应包含失败消息AF: " + resp);
            assertTrue(resp.endsWith("\r"), "应以CR结尾: " + resp);
        }

        @Test
        @DisplayName("构建借出失败响应应包含失败标志与失败消息")
        void buildCheckoutResponse_failure_shouldContainFailureMessage() {
            String resp = baseMessage().buildCheckoutResponse(false, "T", "D");

            assertTrue(resp.contains("00NN"), "失败响应应包含00失败标志: " + resp);
            assertTrue(resp.contains("AFCheckout failed|"), "应包含Checkout failed消息: " + resp);
            assertTrue(resp.endsWith("\r"));
        }

        @Test
        @DisplayName("构建还书成功响应应包含条目标识且无失败消息")
        void buildCheckinResponse_success_shouldContainItemWithoutFailure() {
            String resp = baseMessage().buildCheckinResponse(true, "Title");

            assertTrue(resp.startsWith("09" + TX_DATE), "应以09+transactionDate开头: " + resp);
            assertTrue(resp.contains("ABitem456|"), "应包含条目标识: " + resp);
            assertTrue(resp.contains("AJTitle|"), "应包含书名: " + resp);
            assertFalse(resp.contains("AF"), "成功响应不应包含失败消息: " + resp);
            assertTrue(resp.endsWith("\r"));
        }

        @Test
        @DisplayName("构建还书失败响应应包含失败消息")
        void buildCheckinResponse_failure_shouldContainFailureMessage() {
            String resp = baseMessage().buildCheckinResponse(false, "T");

            assertTrue(resp.contains("AFCheckin failed|"), "应包含Checkin failed消息: " + resp);
            assertTrue(resp.endsWith("\r"));
        }

        @Test
        @DisplayName("构建有效的读者状态响应应包含000状态与有效标志")
        void buildPatronStatusResponse_valid_shouldContainValidFlags() {
            String resp = baseMessage().buildPatronStatusResponse(true, "Alice", 2);

            assertTrue(resp.startsWith("24" + TX_DATE), "应以24+transactionDate开头: " + resp);
            assertTrue(resp.contains("000"), "有效响应应包含000状态: " + resp);
            assertTrue(resp.contains("AEAlice|"), "应包含读者姓名: " + resp);
            assertTrue(resp.contains("AApatron123|"), "应包含读者标识: " + resp);
            assertTrue(resp.contains("BLY|"), "应包含BL Y有效标志: " + resp);
            assertTrue(resp.contains("CQY|"), "应包含CQ Y有效标志: " + resp);
            assertTrue(resp.endsWith("\r"));
        }

        @Test
        @DisplayName("构建无效的读者状态响应应包含Y00状态与无效标志")
        void buildPatronStatusResponse_invalid_shouldContainInvalidFlags() {
            String resp = baseMessage().buildPatronStatusResponse(false, "Bob", 0);

            assertTrue(resp.contains("Y00"), "无效响应应包含Y00状态: " + resp);
            assertTrue(resp.contains("AEBob|"), "应包含读者姓名: " + resp);
            assertTrue(resp.contains("BLN|"), "应包含BL N无效标志: " + resp);
            assertTrue(resp.contains("CQN|"), "应包含CQ N无效标志: " + resp);
        }

        @Test
        @DisplayName("构建条目信息响应应包含可用状态与条目/书名/作者")
        void buildItemInformationResponse_available_shouldContainItemAndTitle() {
            String resp = baseMessage().buildItemInformationResponse(true, "Title", "Author");

            assertTrue(resp.startsWith("18" + TX_DATE), "应以18+transactionDate开头: " + resp);
            assertTrue(resp.contains("ABitem456|"), "应包含条目标识: " + resp);
            assertTrue(resp.contains("AJTitle|"), "应包含书名: " + resp);
            assertTrue(resp.contains("BDAuthor|"), "应包含作者: " + resp);
            assertTrue(resp.endsWith("\r"));
        }

        @Test
        @DisplayName("构建不可用的条目信息响应应以0状态开头")
        void buildItemInformationResponse_unavailable_shouldContainZeroStatus() {
            String resp = baseMessage().buildItemInformationResponse(false, "T", "A");

            assertTrue(resp.startsWith("18" + TX_DATE + "0"), "不可用响应应以18+date+0开头: " + resp);
            assertTrue(resp.contains("AJT|"));
            assertTrue(resp.contains("BDA|"));
        }

        @Test
        @DisplayName("buildAcsStatus应使用传入的机构ID并包含AM/BX字段")
        void buildAcsStatus_shouldUseInstitutionId() {
            String resp = baseMessage().buildAcsStatus();

            assertTrue(resp.startsWith("98" + TX_DATE), "应以98+transactionDate开头: " + resp);
            assertTrue(resp.contains("AOLIB001|"), "应使用传入的机构ID: " + resp);
            assertTrue(resp.contains("AMLibrary System|"), "应包含AM字段: " + resp);
            assertTrue(resp.contains("BXYYYYMMDDHHMMSS|"), "应包含BX字段: " + resp);
            assertTrue(resp.endsWith("\r"));
        }

        @Test
        @DisplayName("buildAcsStatus在机构ID为null时应回退到默认LIB001")
        void buildAcsStatus_nullInstitutionId_shouldFallbackToDefault() {
            Sip2Message msg = Sip2Message.builder().transactionDate(TX_DATE).build();
            String resp = msg.buildAcsStatus();

            assertTrue(resp.contains("AOLIB001|"), "机构ID为null时应回退到LIB001: " + resp);
        }
    }

    @Nested
    @DisplayName("transactionDate 默认值")
    class TransactionDateTests {

        @Test
        @DisplayName("transactionDate为null时应返回当前时间格式化字符串，非空且长度为18")
        void getTransactionDate_null_shouldReturnNowFormatted() {
            Sip2Message msg = new Sip2Message();
            String date = msg.getTransactionDate();

            assertNotNull(date);
            assertEquals(18, date.length(), "默认transactionDate应为18字符(yyyyMMdd    HHmmss): " + date);
        }

        @Test
        @DisplayName("transactionDate已设置时应原样返回")
        void getTransactionDate_set_shouldReturnSetValue() {
            Sip2Message msg = Sip2Message.builder().transactionDate(TX_DATE).build();
            assertEquals(TX_DATE, msg.getTransactionDate());
        }
    }
}
