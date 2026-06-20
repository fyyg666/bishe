package com.library.system.sip2;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SIP2 协议消息解析与构建测试
 * <p>
 * SIP2 是自助设备（SC）与图书馆系统（ACS）之间的二进制文本协议，解析逻辑涉及
 * 固定宽度字段截取与可变长度字段（以 | 或 \r 终止）提取。解析偏移一旦回归将导致
 * 借还书指令错位，直接影响线下自助设备可用性。
 * </p>
 */
@DisplayName("Sip2Message 协议解析测试")
class Sip2MessageTest extends BaseTest {

    /** SIP2 交易日期格式：yyyyMMdd + 4 空格 + HHmmss，共 18 字符 */
    private static final String TX_DATE = "20260620    120000";
    private static final String DUE_DATE = "20260720    120000";

    @Nested
    @DisplayName("Patron Status Request (23) 解析")
    class PatronStatusParseTest {
        @Test
        void shouldParseAllFields() {
            String raw = "23" + TX_DATE + "AOLIB001|AApatron123|ACtermPwd|ADpatronPwd|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("23", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("patron123", msg.getPatronIdentifier());
            assertEquals("termPwd", msg.getTerminalPassword());
            assertEquals("patronPwd", msg.getPatronPassword());
        }

        @Test
        void shouldHandleMissingOptionalFields() {
            String raw = "23" + TX_DATE + "AOLIB001|AApatron123|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("23", msg.getCode());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("patron123", msg.getPatronIdentifier());
            // 未提供字段应为空串而非 null，避免下游 NPE
            assertEquals("", msg.getTerminalPassword());
            assertEquals("", msg.getPatronPassword());
        }
    }

    @Nested
    @DisplayName("Checkout (29) 解析")
    class CheckoutParseTest {
        @Test
        void shouldParseFixedAndVariableFields() {
            String raw = "29" + TX_DATE + DUE_DATE
                    + "AOLIB001|AApatron123|ABitem456|ACtermPwd|ADpatronPwd|"
                    + "CHprops|BOY|BIN|BVY|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("29", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals(DUE_DATE, msg.getNbDueDate());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("patron123", msg.getPatronIdentifier());
            assertEquals("item456", msg.getItemIdentifier());
            assertEquals("termPwd", msg.getTerminalPassword());
            assertEquals("patronPwd", msg.getPatronPassword());
            assertEquals("props", msg.getItemProperties());
            assertEquals("Y", msg.getFeeAcknowledged());
            assertEquals("N", msg.getCancel());
            assertEquals("Y", msg.getMagneticMedia());
        }

        @Test
        void shouldStopVariableAtCarriageReturn() {
            // 字段以 \r 终止（无 |），extractVar 也应在 \r 处停止
            String raw = "29" + TX_DATE + DUE_DATE + "AOLIB001\r";
            Sip2Message msg = Sip2Message.parse(raw);
            assertEquals("LIB001", msg.getInstitutionId());
        }
    }

    @Nested
    @DisplayName("Checkin (09) 解析")
    class CheckinParseTest {
        @Test
        void shouldParseReturnDateAndItemFields() {
            String raw = "09" + TX_DATE + DUE_DATE
                    + "AOLIB001|ABitem456|ACtermPwd|CHprops|BIN|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("09", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals(DUE_DATE, msg.getReturnDate());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("item456", msg.getItemIdentifier());
            assertEquals("props", msg.getItemProperties());
            assertEquals("N", msg.getCancel());
        }
    }

    @Nested
    @DisplayName("Item Information (17) 解析")
    class ItemInformationParseTest {
        @Test
        void shouldParseItemFields() {
            String raw = "17" + TX_DATE + "AOLIB001|ABitem456|ACtermPwd|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("17", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("item456", msg.getItemIdentifier());
            assertEquals("termPwd", msg.getTerminalPassword());
        }
    }

    @Nested
    @DisplayName("SC Status (93) 解析")
    class ScStatusParseTest {
        @Test
        void shouldParseMinimalFields() {
            String raw = "93" + TX_DATE + "AOLIB001|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("93", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("LIB001", msg.getInstitutionId());
        }
    }

    @Nested
    @DisplayName("End Session (35) 解析")
    class EndSessionParseTest {
        @Test
        void shouldParsePatronFields() {
            String raw = "35" + TX_DATE + "AOLIB001|AApatron123|ACtermPwd|ADpatronPwd|";
            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("35", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("LIB001", msg.getInstitutionId());
            assertEquals("patron123", msg.getPatronIdentifier());
            assertEquals("termPwd", msg.getTerminalPassword());
            assertEquals("patronPwd", msg.getPatronPassword());
        }
    }

    @Nested
    @DisplayName("未知/边界 code 处理")
    class UnknownAndBoundaryTest {
        @Test
        void shouldReturnMessageWithCodeOnlyForUnknownCode() {
            // 未知 code 不应抛异常，仅设置 code 后返回
            Sip2Message msg = Sip2Message.parse("98" + TX_DATE + "AOLIB001|");
            assertEquals("98", msg.getCode());
            // 未知 code 不解析其他字段
            assertNull(msg.getInstitutionId());
        }

        @Test
        void shouldReturnEmptyWhenFixedFieldTruncated() {
            // 原始报文长度不足以截取固定字段时返回空串，避免 StringIndexOutOfBounds
            String raw = "23abc";
            Sip2Message msg = Sip2Message.parse(raw);
            assertEquals("23", msg.getCode());
            assertEquals("", msg.getTransactionDate());
        }

        @Test
        void shouldReturnEmptyWhenTagNotFound() {
            String raw = "23" + TX_DATE + "AOLIB001|";
            Sip2Message msg = Sip2Message.parse(raw);
            // 未提供 AA 标签
            assertEquals("", msg.getPatronIdentifier());
        }
    }

    @Nested
    @DisplayName("响应报文构建")
    class ResponseBuildTest {
        @Test
        void buildAcsStatusShouldStartWith98AndContainInstitutionId() {
            Sip2Message msg = Sip2Message.builder()
                    .institutionId("LIB001")
                    .transactionDate(TX_DATE)
                    .build();
            String resp = msg.buildAcsStatus();
            assertTrue(resp.startsWith("98" + TX_DATE), "ACS Status 响应应以 98+交易日期开头");
            assertTrue(resp.contains("AOLIB001|"), "应包含机构标识");
            assertTrue(resp.endsWith("\r"), "SIP2 报文应以 \\r 结尾");
        }

        @Test
        void buildAcsStatusShouldUseDefaultInstitutionWhenNull() {
            Sip2Message msg = Sip2Message.builder().build();
            String resp = msg.buildAcsStatus();
            assertTrue(resp.contains("AOLIB001|"), "未设置机构时应回退到默认 LIB001");
        }

        @Test
        void buildCheckoutResponseShouldEncodeSuccessAndFailure() {
            Sip2Message msg = Sip2Message.builder()
                    .patronIdentifier("patron123")
                    .itemIdentifier("item456")
                    .transactionDate(TX_DATE)
                    .build();
            String success = msg.buildCheckoutResponse(true, "Book Title", DUE_DATE);
            assertTrue(success.startsWith("29" + TX_DATE));
            // 两个标志位位于 "29" + 18 字符日期之后（index 20、21）
            assertEquals('1', success.charAt(20), "成功时第一个标志位应为 1");
            assertEquals('1', success.charAt(21), "成功时第二个标志位应为 1");
            assertTrue(success.contains("AApatron123|"));
            assertTrue(success.contains("ABitem456|"));
            assertTrue(success.contains("AJBook Title|"));
            assertFalse(success.contains("AF"), "成功响应不应包含失败消息 AF");

            String failure = msg.buildCheckoutResponse(false, "Book Title", DUE_DATE);
            assertEquals('0', failure.charAt(20), "失败时第一个标志位应为 0");
            assertEquals('0', failure.charAt(21), "失败时第二个标志位应为 0");
            assertTrue(failure.contains("AFCheckout failed|"), "失败响应应包含 AF 失败消息");
        }

        @Test
        void buildCheckinResponseShouldContainItemAndTitle() {
            Sip2Message msg = Sip2Message.builder()
                    .itemIdentifier("item456")
                    .build();
            String success = msg.buildCheckinResponse(true, "Title");
            assertTrue(success.startsWith("09"));
            assertTrue(success.contains("ABitem456|"));
            assertTrue(success.contains("AJTitle|"));
            assertFalse(success.contains("AF"));

            String failure = msg.buildCheckinResponse(false, "Title");
            assertTrue(failure.contains("AFCheckin failed|"));
        }

        @Test
        void buildPatronStatusResponseShouldDistinguishValidAndInvalid() {
            Sip2Message msg = Sip2Message.builder()
                    .patronIdentifier("patron123")
                    .transactionDate(TX_DATE)
                    .build();
            String valid = msg.buildPatronStatusResponse(true, "Alice", 3);
            assertTrue(valid.startsWith("24" + TX_DATE));
            // 状态码位于 "24" + 18 字符日期之后（index 20-22）
            assertEquals("000", valid.substring(20, 23), "有效用户状态码应为 000");
            assertTrue(valid.contains("AEAlice|"));
            assertTrue(valid.contains("BLY|"), "有效用户 BL 应为 Y");
            assertTrue(valid.contains("CQY|"));

            String invalid = msg.buildPatronStatusResponse(false, "Alice", 0);
            assertEquals("Y00", invalid.substring(20, 23), "无效用户状态码应为 Y00");
            assertTrue(invalid.contains("BLN|"));
            assertTrue(invalid.contains("CQN|"));
        }

        @Test
        void buildItemInformationResponseShouldEncodeAvailability() {
            Sip2Message msg = Sip2Message.builder()
                    .itemIdentifier("item456")
                    .transactionDate(TX_DATE)
                    .build();
            String available = msg.buildItemInformationResponse(true, "Title", "Author");
            assertTrue(available.startsWith("18" + TX_DATE));
            // 可用标志位位于 "18" + 18 字符日期之后（index 20）
            assertEquals('1', available.charAt(20), "可用时标志位应为 1");
            assertTrue(available.contains("ABitem456|"));
            assertTrue(available.contains("AJTitle|"));
            assertTrue(available.contains("BDAuthor|"));

            String unavailable = msg.buildItemInformationResponse(false, "Title", "Author");
            assertEquals('0', unavailable.charAt(20), "不可用时标志位应为 0");
        }
    }

    @Nested
    @DisplayName("getTransactionDate 默认值")
    class TransactionDateDefaultTest {
        @Test
        void shouldReturnNowWhenTransactionDateNull() {
            Sip2Message msg = Sip2Message.builder().build();
            String date = msg.getTransactionDate();
            assertNotNull(date);
            // 默认值应符合 yyyyMMdd    HHmmss 格式（18 字符，含 4 空格）
            assertEquals(18, date.length());
            assertEquals("    ", date.substring(8, 12));
        }

        @Test
        void shouldReturnProvidedValueWhenSet() {
            Sip2Message msg = Sip2Message.builder().transactionDate(TX_DATE).build();
            assertEquals(TX_DATE, msg.getTransactionDate());
        }
    }
}
