package com.library.system.sip2;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Sip2Message 单元测试
 * <p>
 * Sip2Message.parse 是 SIP2 协议（3M 自助设备协议）的入站解析入口，
 * 通过 7 路 switch 分发，并用 extract/extractVar 做定长与变长字段切分。
 * 它驱动一个未认证的 TCP 入口（sip2.port=6001），任何解析或 null 处理缺陷
 * 都可被远程触发。此前零覆盖，且日期格式 "yyyyMMdd    HHmmss"（4 个空格）
 * 极易在重构中被误改。本测试覆盖各 code 的解析、变长字段终止符、短输入兜底
 * 以及响应构建器。
 * <p>
 * 注意：extractVar 使用 String.indexOf(tag) 取首个匹配，因此测试用例中的
 * 字段值需避免包含其它 tag 子串（例如值 "ITEM01" 会与 tag "BI" 冲突），
 * 故使用简短的非冲突值（如 X1）。
 */
@DisplayName("Sip2Message 单元测试")
class Sip2MessageTest extends BaseTest {

    // 与源码一致的日期格式：yyyyMMdd + 4 个空格 + HHmmss，共 18 字符
    private static final String TX_DATE = "20260101    120000";
    private static final String DUE_DATE = "20260201    120000";

    @Nested
    @DisplayName("parse 各 code 分发")
    class ParseDispatchTests {

        @Test
        @DisplayName("code=23 PatronStatus 应解析交易日期与各变长字段")
        void patronStatus_shouldParseFields() {
            String raw = "23" + TX_DATE + "AOINST001|AAR001|ACTERM|ADPASS|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("23", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("INST001", msg.getInstitutionId());
            assertEquals("R001", msg.getPatronIdentifier());
            assertEquals("TERM", msg.getTerminalPassword());
            assertEquals("PASS", msg.getPatronPassword());
        }

        @Test
        @DisplayName("code=29 Checkout 应解析 dueDate 与全部字段")
        void checkout_shouldParseDueDateAndAllFields() {
            // 使用 X1 等值避免与 tag 子串冲突（详见类注释）
            String raw = "29" + TX_DATE + DUE_DATE
                    + "AOINST|AAP001|ABX1|ACTERM|ADPASS|CHPROP|BOY|BIN|BVMAG|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("29", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals(DUE_DATE, msg.getNbDueDate());
            assertEquals("P001", msg.getPatronIdentifier());
            assertEquals("X1", msg.getItemIdentifier());
            assertEquals("PROP", msg.getItemProperties());
            assertEquals("Y", msg.getFeeAcknowledged());
            assertEquals("N", msg.getCancel());
            assertEquals("MAG", msg.getMagneticMedia());
        }

        @Test
        @DisplayName("code=09 Checkin 应解析 returnDate")
        void checkin_shouldParseReturnDate() {
            String raw = "09" + TX_DATE + DUE_DATE + "AOINST|ABX1|ACTERM|CHPROP|BIN|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("09", msg.getCode());
            assertEquals(DUE_DATE, msg.getReturnDate());
            assertEquals("X1", msg.getItemIdentifier());
            assertEquals("PROP", msg.getItemProperties());
        }

        @Test
        @DisplayName("code=17 ItemInformation 应解析 itemIdentifier")
        void itemInformation_shouldParseItem() {
            String raw = "17" + TX_DATE + "AOINST|ABX1|ACTERM|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("17", msg.getCode());
            assertEquals("X1", msg.getItemIdentifier());
        }

        @Test
        @DisplayName("code=93 ScStatus 应仅解析 institutionId")
        void scStatus_shouldParseInstitutionOnly() {
            String raw = "93" + TX_DATE + "AOINST|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("93", msg.getCode());
            assertEquals("INST", msg.getInstitutionId());
        }

        @Test
        @DisplayName("code=35 EndSession 与 code=63 PatronInformation 应解析基础字段")
        void endSessionAndPatronInformation_shouldParse() {
            String raw35 = "35" + TX_DATE + "AOI|AAP|ACT|ADP|";
            Sip2Message m35 = Sip2Message.parse(raw35);
            assertEquals("35", m35.getCode());
            assertEquals("P", m35.getPatronIdentifier());

            String raw63 = "63" + TX_DATE + "AOI|AAP2|ACT|ADP|";
            Sip2Message m63 = Sip2Message.parse(raw63);
            assertEquals("63", m63.getCode());
            assertEquals("P2", m63.getPatronIdentifier());
        }

        @Test
        @DisplayName("未知 code 应进入 default 分支，仅设置 code 不抛异常")
        void unknownCode_shouldNotThrow() {
            Sip2Message msg = Sip2Message.parse("99something");
            assertEquals("99", msg.getCode());
            assertNull(msg.getInstitutionId());
        }
    }

    @Nested
    @DisplayName("extract / extractVar 边界")
    class ExtractBoundaryTests {

        @Test
        @DisplayName("extract 在输入短于所需长度时应返回空串而非抛异常")
        void extract_shortInput_shouldReturnEmpty() {
            // code=23 需要 raw[2:20]，但输入仅 4 字符
            Sip2Message msg = Sip2Message.parse("23ab");
            assertEquals("", msg.getTransactionDate());
        }

        @Test
        @DisplayName("extractVar 找不到 tag 应返回空串")
        void extractVar_tagNotFound_shouldReturnEmpty() {
            Sip2Message msg = Sip2Message.parse("23" + TX_DATE + "AOINST|");
            assertEquals("", msg.getPatronIdentifier(), "缺少 AA tag 时应为空");
        }

        @Test
        @DisplayName("extractVar 应在遇到回车 \\r 时终止")
        void extractVar_shouldTerminateOnCr() {
            String raw = "23" + TX_DATE + "AOINST\rAANOPE";
            Sip2Message msg = Sip2Message.parse(raw);
            assertEquals("INST", msg.getInstitutionId(), "\\r 应作为变长字段终止符");
        }
    }

    @Nested
    @DisplayName("getTransactionDate 默认值")
    class TransactionDateFallbackTests {

        @Test
        @DisplayName("transactionDate 为 null 时应回退为当前时间且符合 18 字符格式")
        void nullTransactionDate_shouldFallbackToNow() {
            Sip2Message msg = new Sip2Message();
            String date = msg.getTransactionDate();
            assertNotNull(date);
            assertEquals(18, date.length(), "yyyyMMdd    HHmmss 应为 18 字符");
        }
    }

    @Nested
    @DisplayName("响应构建器")
    class ResponseBuilderTests {

        @Test
        @DisplayName("buildAcsStatus 应以 98 开头、含 AO 机构标识、以 \\r 结尾")
        void buildAcsStatus_shouldHaveExpectedShape() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE).institutionId("LIB999").build();
            String resp = msg.buildAcsStatus();
            assertTrue(resp.startsWith("98"), "ACS 状态响应应以 98 开头");
            assertTrue(resp.contains("AOLIB999|"), "应包含机构标识");
            assertTrue(resp.endsWith("\r"), "应以 \\r 结尾");
        }

        @Test
        @DisplayName("buildAcsStatus 在 institutionId 为 null 时应使用默认 LIB001")
        void buildAcsStatus_nullInstitution_shouldUseDefault() {
            Sip2Message msg = Sip2Message.builder().transactionDate(TX_DATE).build();
            String resp = msg.buildAcsStatus();
            assertTrue(resp.contains("AOLIB001|"));
        }

        @Test
        @DisplayName("buildCheckoutResponse 成功时应含成功标记且不含失败消息")
        void checkoutResponse_success_shouldNotContainFailure() {
            Sip2Message msg = Sip2Message.builder().transactionDate(TX_DATE)
                    .patronIdentifier("P1").itemIdentifier("I1").build();
            String resp = msg.buildCheckoutResponse(true, "Title", DUE_DATE);
            assertTrue(resp.startsWith("29"));
            assertTrue(resp.contains("AJTitle|"), "应包含书名");
            assertFalse(resp.contains("AF"), "成功响应不应含失败消息 AF");
        }

        @Test
        @DisplayName("buildCheckoutResponse 失败时应含 AF Checkout failed")
        void checkoutResponse_failure_shouldContainFailureMessage() {
            Sip2Message msg = Sip2Message.builder().transactionDate(TX_DATE).build();
            String resp = msg.buildCheckoutResponse(false, "Title", DUE_DATE);
            assertTrue(resp.contains("AFCheckout failed|"));
        }

        @Test
        @DisplayName("buildPatronStatusResponse valid=true 时 BL 应为 Y")
        void patronStatusResponse_valid_shouldReturnY() {
            Sip2Message msg = Sip2Message.builder().transactionDate(TX_DATE)
                    .patronIdentifier("P1").build();
            String resp = msg.buildPatronStatusResponse(true, "Alice", 2);
            assertTrue(resp.startsWith("24"));
            assertTrue(resp.contains("AEAlice|"));
            assertTrue(resp.contains("BLY|"), "有效读者 BL 应为 Y");
            assertTrue(resp.contains("CQY|"));
        }

        @Test
        @DisplayName("buildPatronStatusResponse valid=false 时 BL 应为 N 且状态为 Y00")
        void patronStatusResponse_invalid_shouldReturnN() {
            Sip2Message msg = Sip2Message.builder().transactionDate(TX_DATE).build();
            String resp = msg.buildPatronStatusResponse(false, null, 0);
            assertTrue(resp.contains("Y00"), "无效读者状态应为 Y00");
            assertTrue(resp.contains("BLN|"));
            assertTrue(resp.contains("CQN|"));
        }

        @Test
        @DisplayName("buildItemInformationResponse available 标记应位于固定偏移 (index 20)")
        void itemInformationResponse_shouldReflectAvailability() {
            Sip2Message msg = Sip2Message.builder().transactionDate(TX_DATE)
                    .itemIdentifier("I1").build();
            // "18"(2) + 18 字符日期 = 20，第 21 位（index 20）为 available 标记
            String available = msg.buildItemInformationResponse(true, "Title", "Author");
            assertEquals('1', available.charAt(20), "available=true 标记应为 '1'");
            assertTrue(available.contains("BDAuthor|"));

            String unavailable = msg.buildItemInformationResponse(false, "T", "A");
            assertEquals('0', unavailable.charAt(20), "available=false 标记应为 '0'");
        }
    }
}
