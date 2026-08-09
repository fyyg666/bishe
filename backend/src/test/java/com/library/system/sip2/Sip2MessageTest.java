package com.library.system.sip2;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SIP2 消息解析/构造单元测试
 *
 * 覆盖风险：Sip2Message 负责解析来自自助设备（SIP2 协议）的报文，
 * 涉及定长字段截取与变长字段（|/\r 分隔）提取，是 Sip2ServerHandler 处理借还/读者查询的前置解析层。
 * 此前无任何覆盖，越界/缺字段/未知命令码等边界一旦回归将导致协议解析错位或越界异常。
 */
@DisplayName("Sip2Message 单元测试")
class Sip2MessageTest extends BaseTest {

    // SIP2 交易日期格式：yyyyMMdd    HHmmss（4空格分隔）
    private static final String TX_DATE = "20260101    120000";

    @Nested
    @DisplayName("命令码分发")
    class ParseDispatchTests {

        @Test
        @DisplayName("Patron Status (23) - 解析机构/读者标识/密码")
        void parse_patronStatus_shouldExtractFields() {
            String raw = "23" + TX_DATE
                    + "AOINST001|AApatron123|ACtermPwd|ADpatronPwd|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("23", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("INST001", msg.getInstitutionId());
            assertEquals("patron123", msg.getPatronIdentifier());
            assertEquals("termPwd", msg.getTerminalPassword());
            assertEquals("patronPwd", msg.getPatronPassword());
        }

        @Test
        @DisplayName("Checkout (29) - 解析到期日期与条目标识")
        void parse_checkout_shouldExtractDueDateAndItem() {
            String raw = "29" + TX_DATE
                    + "20260108    120000"
                    + "AOINST|AApatron|ABitem999|ACterm|ADpwd|CHprops|BON|BIN|BVM|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("29", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("20260108    120000", msg.getNbDueDate());
            assertEquals("item999", msg.getItemIdentifier());
            assertEquals("props", msg.getItemProperties());
            assertEquals("N", msg.getFeeAcknowledged());
            assertEquals("M", msg.getMagneticMedia());
        }

        @Test
        @DisplayName("Checkin (09) - 解析归还日期")
        void parse_checkin_shouldExtractReturnDate() {
            String raw = "09" + TX_DATE
                    + "20260101    130000"
                    + "AOINST|ABitem1|ACterm|CHprops|BIN|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("09", msg.getCode());
            assertEquals("20260101    130000", msg.getReturnDate());
            assertEquals("item1", msg.getItemIdentifier());
            assertEquals("N", msg.getCancel());
        }

        @Test
        @DisplayName("Item Information (17) - 解析条目标识")
        void parse_itemInformation_shouldExtractItem() {
            String raw = "17" + TX_DATE + "AOINST|ABitem7|ACterm|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("17", msg.getCode());
            assertEquals("item7", msg.getItemIdentifier());
        }

        @Test
        @DisplayName("SC Status (93) - 仅解析机构")
        void parse_scStatus_shouldExtractInstitution() {
            String raw = "93" + TX_DATE + "AOINST|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("93", msg.getCode());
            assertEquals("INST", msg.getInstitutionId());
        }

        @Test
        @DisplayName("未知命令码 - 仅设置 code，其余字段保持 null")
        void parse_unknownCode_shouldOnlySetCode() {
            Sip2Message msg = Sip2Message.parse("99" + TX_DATE + "AOINST|");

            assertEquals("99", msg.getCode());
            // 未知命令码走 default 分支，不调用 extractVar，字段保持默认 null
            assertNull(msg.getInstitutionId());
        }
    }

    @Nested
    @DisplayName("定长字段截取边界")
    class FixedFieldExtractionTests {

        @Test
        @DisplayName("报文短于所需长度 - 交易日期应为空串而非越界")
        void parse_shortRaw_shouldReturnEmptyForFixedField() {
            // 仅 2 位命令码 + 5 位日期字符，不足 18 位
            Sip2Message msg = Sip2Message.parse("23 1234");

            assertEquals("23", msg.getCode());
            assertEquals("", msg.getTransactionDate());
        }
    }

    @Nested
    @DisplayName("变长字段提取边界")
    class VarFieldExtractionTests {

        @Test
        @DisplayName("缺失标签 - 返回空串")
        void parse_missingTag_shouldReturnEmpty() {
            Sip2Message msg = Sip2Message.parse("23" + TX_DATE + "AOINST|");

            assertEquals("", msg.getPatronIdentifier());
        }

        @Test
        @DisplayName("标签位于末尾且无分隔符 - 提取到串尾")
        void parse_tagAtEndWithoutDelimiter_shouldExtractToTail() {
            Sip2Message msg = Sip2Message.parse("23" + TX_DATE + "AOINST|AApatronAtEnd");

            assertEquals("patronAtEnd", msg.getPatronIdentifier());
        }

        @Test
        @DisplayName("标签值以回车分隔 - 在 \\r 处终止")
        void parse_carriageReturnDelimiter_shouldTerminateAtCr() {
            Sip2Message msg = Sip2Message.parse("23" + TX_DATE + "AOINST\rAApatron|");

            // AO 值在 \r 处结束
            assertEquals("INST", msg.getInstitutionId());
        }
    }

    @Nested
    @DisplayName("默认交易日期")
    class DefaultTransactionDateTests {

        @Test
        @DisplayName("transactionDate 为 null - 返回当前时间格式化值")
        void getTransactionDate_null_shouldReturnNowFormatted() {
            Sip2Message msg = new Sip2Message();
            msg.setCode("23");
            // 未设置 transactionDate，应回退到当前时间
            String date = msg.getTransactionDate();

            assertNotNull(date);
            // 格式 yyyyMMdd    HHmmss，长度应为 18
            assertEquals(18, date.length());
            assertTrue(date.contains("    "), "应包含4个空格分隔符");
        }
    }

    @Nested
    @DisplayName("响应报文构造")
    class ResponseBuildTests {

        @Test
        @DisplayName("Checkout 成功响应 - 应包含成功标记与标题")
        void buildCheckoutResponse_success_shouldContainSuccessAndTitle() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .patronIdentifier("patron1")
                    .itemIdentifier("item1")
                    .build();

            String resp = msg.buildCheckoutResponse(true, "BookTitle", "20260108    120000");

            assertTrue(resp.startsWith("29"), "应以 29 开头");
            assertTrue(resp.contains("11"), "成功应带 11 标记");
            assertTrue(resp.contains("AApatron1|"));
            assertTrue(resp.contains("ABitem1|"));
            assertTrue(resp.contains("AJBookTitle|"));
            assertTrue(resp.endsWith("\r"));
        }

        @Test
        @DisplayName("Checkout 失败响应 - 应包含失败描述")
        void buildCheckoutResponse_failure_shouldContainFailureMessage() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .patronIdentifier("p")
                    .itemIdentifier("i")
                    .build();

            String resp = msg.buildCheckoutResponse(false, "Title", "20260108    120000");

            assertTrue(resp.contains("00"), "失败应带 00 标记");
            assertTrue(resp.contains("AFCheckout failed|"));
        }

        @Test
        @DisplayName("Checkin 响应 - 应包含条目标识与标题")
        void buildCheckinResponse_shouldContainItemAndTitle() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .itemIdentifier("itemX")
                    .build();

            String resp = msg.buildCheckinResponse(true, "CheckinTitle");

            assertTrue(resp.startsWith("09"));
            assertTrue(resp.contains("ABitemX|"));
            assertTrue(resp.contains("AJCheckinTitle|"));
        }

        @Test
        @DisplayName("Patron Status 响应 - 有效读者应带 000 与 Y 标记")
        void buildPatronStatusResponse_valid_shouldContainValidMarkers() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .patronIdentifier("patron1")
                    .build();

            String resp = msg.buildPatronStatusResponse(true, "张三", 2);

            assertTrue(resp.startsWith("24"));
            assertTrue(resp.contains("000"));
            assertTrue(resp.contains("AE张三|"));
            assertTrue(resp.contains("BLY|"));
            assertTrue(resp.contains("CQY|"));
        }

        @Test
        @DisplayName("Patron Status 响应 - 无效读者应带 Y00 与 N 标记")
        void buildPatronStatusResponse_invalid_shouldContainInvalidMarkers() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .patronIdentifier("p")
                    .build();

            String resp = msg.buildPatronStatusResponse(false, "", 0);

            assertTrue(resp.contains("Y00"));
            assertTrue(resp.contains("BLN|"));
            assertTrue(resp.contains("CQN|"));
        }

        @Test
        @DisplayName("Item Information 响应 - 应包含可用性与作者")
        void buildItemInformationResponse_shouldContainAvailabilityAndAuthor() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .itemIdentifier("itemZ")
                    .build();

            String resp = msg.buildItemInformationResponse(true, "Title", "Author");

            assertTrue(resp.startsWith("18"));
            assertTrue(resp.contains("ABitemZ|"));
            assertTrue(resp.contains("AJTitle|"));
            assertTrue(resp.contains("BDAuthor|"));
        }

        @Test
        @DisplayName("ACS Status 响应 - 应使用默认机构当未配置时")
        void buildAcsStatus_defaultInstitution_shouldUseDefault() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .build();

            String resp = msg.buildAcsStatus();

            assertTrue(resp.startsWith("98"));
            assertTrue(resp.contains("AOLIB001|"));
            assertTrue(resp.contains("AMLibrary System|"));
        }

        @Test
        @DisplayName("ACS Status 响应 - 配置了机构时应使用配置值")
        void buildAcsStatus_configuredInstitution_shouldUseConfigured() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .institutionId("MY_INST")
                    .build();

            String resp = msg.buildAcsStatus();

            assertTrue(resp.contains("AOMY_INST|"));
        }
    }
}
