package com.library.system.sip2;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SIP2 协议消息解析与响应构建单元测试
 * <p>
 * SIP2 是图书馆自助设备(SC)与后端(ACS)之间的二进制文本协议，
 * {@link Sip2Message#parse(String)} 通过 substring + 标签查找解析字段，
 * 边界条件(标签缺失、定长字段截断、分隔符)易回归。
 * 该模块为 {@code Sip2ServerHandler} 的解析入口，无任何既有测试覆盖。
 */
@DisplayName("Sip2Message 协议解析与构建测试")
class Sip2MessageTest extends BaseTest {

    // SIP 事务日期格式：yyyyMMdd(8) + 4空格(4) + HHmmss(6) = 18 字符
    private static final String TX_DATE = "20260101    120000";
    private static final String DUE_DATE = "20260115    120000";

    // ========================================================================
    // 解析
    // ========================================================================
    @Nested
    @DisplayName("parse 解析")
    class Parse {

        @Test
        @DisplayName("Checkout(29)：正确解析定长日期与各标签字段")
        void shouldParseCheckout() {
            String raw = "29" + TX_DATE + DUE_DATE
                    + "AOINST|AAPATRON|ABITEM001|ACpwd|ADpatronpwd|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("29", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals(DUE_DATE, msg.getNbDueDate());
            assertEquals("INST", msg.getInstitutionId());
            assertEquals("PATRON", msg.getPatronIdentifier());
            assertEquals("ITEM001", msg.getItemIdentifier());
            assertEquals("pwd", msg.getTerminalPassword());
            assertEquals("patronpwd", msg.getPatronPassword());
        }

        @Test
        @DisplayName("Checkin(09)：应解析 returnDate 与 item 标签")
        void shouldParseCheckin() {
            String raw = "09" + TX_DATE + TX_DATE
                    + "AOINST|ABITEM002|ACpwd|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("09", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals(TX_DATE, msg.getReturnDate());
            assertEquals("ITEM002", msg.getItemIdentifier());
            assertEquals("INST", msg.getInstitutionId());
        }

        @Test
        @DisplayName("PatronStatus(23)：解析 patron 与密码标签")
        void shouldParsePatronStatus() {
            String raw = "23" + TX_DATE + "AOINST|AAPATRON|ACpwd|ADpatronpwd|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("23", msg.getCode());
            assertEquals("PATRON", msg.getPatronIdentifier());
            assertEquals("patronpwd", msg.getPatronPassword());
        }

        @Test
        @DisplayName("ScStatus(93)：仅解析 institutionId")
        void shouldParseScStatus() {
            String raw = "93" + TX_DATE + "AOINST001|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("93", msg.getCode());
            assertEquals("INST001", msg.getInstitutionId());
            assertNull(msg.getPatronIdentifier());
        }

        @Test
        @DisplayName("未知 code：默认分支，仅设置 code，不抛异常")
        void shouldHandleUnknownCode() {
            Sip2Message msg = Sip2Message.parse("99XYZ");
            assertEquals("99", msg.getCode());
            // 未触发的解析字段保持默认(null)
            assertNull(msg.getInstitutionId());
        }

        @Test
        @DisplayName("标签缺失时 extractVar 返回空串而非 null")
        void shouldReturnEmptyWhenTagMissing() {
            String raw = "29" + TX_DATE + DUE_DATE + "AOINST|"; // 缺失 AA/AB/AC/AD

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("INST", msg.getInstitutionId());
            assertEquals("", msg.getPatronIdentifier());
            assertEquals("", msg.getItemIdentifier());
            assertEquals("", msg.getTerminalPassword());
            assertEquals("", msg.getPatronPassword());
        }

        @Test
        @DisplayName("标签值以 \\r 结束时正确截断(不依赖 | 分隔符)")
        void shouldTruncateAtCarriageReturn() {
            String raw = "29" + TX_DATE + DUE_DATE + "AOINST\rmore";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("INST", msg.getInstitutionId());
        }

        @Test
        @DisplayName("定长字段不足时 extract 返回空串而非越界")
        void shouldReturnEmptyWhenFixedFieldTooShort() {
            // 仅 code + 5 个字符，不足以截取 18 位事务日期
            Sip2Message msg = Sip2Message.parse("29abcde");
            assertEquals("29", msg.getCode());
            assertEquals("", msg.getTransactionDate());
        }
    }

    // ========================================================================
    // 响应构建
    // ========================================================================
    @Nested
    @DisplayName("build 响应构建")
    class Build {

        private Sip2Message base() {
            return Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .patronIdentifier("PATRON")
                    .itemIdentifier("ITEM001")
                    .institutionId("LIB001")
                    .build();
        }

        @Test
        @DisplayName("buildCheckoutResponse 成功：包含 AA/AB/AJ/AH 标签，无 AF 错误标签")
        void shouldBuildSuccessfulCheckoutResponse() {
            String resp = base().buildCheckoutResponse(true, "Book Title", DUE_DATE);

            assertTrue(resp.startsWith("29" + TX_DATE), "应以 29 + 事务日期开头");
            assertTrue(resp.contains("AAPATRON|"), "应包含 patron 标签");
            assertTrue(resp.contains("ABITEM001|"), "应包含 item 标签");
            assertTrue(resp.contains("AJBook Title|"), "应包含 title 标签");
            assertTrue(resp.contains("AH" + DUE_DATE + "|"), "应包含 dueDate 标签");
            assertFalse(resp.contains("AF"), "成功响应不应包含 AF 错误标签");
            assertTrue(resp.endsWith("\r"), "应以 \\r 结束");
        }

        @Test
        @DisplayName("buildCheckoutResponse 失败：包含 AF Checkout failed 标签")
        void shouldBuildFailedCheckoutResponse() {
            String resp = base().buildCheckoutResponse(false, "Title", DUE_DATE);

            assertTrue(resp.contains("AFCheckout failed|"), "失败响应应包含 AF 错误信息");
        }

        @Test
        @DisplayName("buildCheckinResponse：包含事务日期与 item/title 标签")
        void shouldBuildCheckinResponse() {
            String resp = base().buildCheckinResponse(true, "Returned Book");

            assertTrue(resp.startsWith("09" + TX_DATE), "应以 09 + 事务日期开头");
            assertTrue(resp.contains("ABITEM001|"));
            assertTrue(resp.contains("AJReturned Book|"));
            assertFalse(resp.contains("AF"), "成功响应不应包含 AF");
        }

        @Test
        @DisplayName("buildPatronStatusResponse：根据 valid 设置 BL/CQ 标志")
        void shouldBuildPatronStatusResponse() {
            String valid = base().buildPatronStatusResponse(true, "张三", 2);
            String invalid = base().buildPatronStatusResponse(false, "张三", 0);

            assertTrue(valid.contains("BL Y|"), "valid 时 BL 应为 Y");
            assertTrue(valid.contains("CQ Y|"), "valid 时 CQ 应为 Y");
            assertTrue(valid.contains("AE张三|"), "应包含 patron 姓名");

            assertTrue(invalid.contains("BL N|"), "invalid 时 BL 应为 N");
            assertTrue(invalid.contains("CQ N|"), "invalid 时 CQ 应为 N");
        }

        @Test
        @DisplayName("buildItemInformationResponse：available 决定状态位")
        void shouldBuildItemInformationResponse() {
            String available = base().buildItemInformationResponse(true, "Title", "Author");
            String unavailable = base().buildItemInformationResponse(false, "Title", "Author");

            // "18" + date18 + status(1) + "01" + "003" ...
            assertTrue(available.startsWith("18" + TX_DATE + "1"), "available 时状态位应为 1");
            assertTrue(available.contains("ABITEM001|"));
            assertTrue(available.contains("AJTitle|"));
            assertTrue(available.contains("BDAuthor|"));

            assertTrue(unavailable.startsWith("18" + TX_DATE + "0"), "unavailable 时状态位应为 0");
        }

        @Test
        @DisplayName("buildAcsStatus：以 98 开头并以 \\r 结束")
        void shouldBuildAcsStatus() {
            String resp = base().buildAcsStatus();
            assertTrue(resp.startsWith("98"), "ACS 状态响应应以 98 开头");
            assertTrue(resp.contains("AOLIB001|"), "应使用 institutionId");
            assertTrue(resp.endsWith("\r"), "应以 \\r 结束");
        }

        @Test
        @DisplayName("buildXxx 中 null 字段应以空串占位而非 'null' 文本")
        void shouldRenderNullFieldsAsEmpty() {
            Sip2Message msg = Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .build(); // patron/item/institution 均为 null

            String resp = msg.buildCheckoutResponse(true, null, DUE_DATE);

            assertFalse(resp.contains("null"), "响应中不应出现 'null' 文本");
            assertTrue(resp.contains("AA|"), "null patron 应渲染为空 AA|");
        }
    }

    // ========================================================================
    // getTransactionDate 默认值
    // ========================================================================
    @Test
    @DisplayName("getTransactionDate 未设置时返回当前时间(非空且符合18字符格式)")
    void shouldDefaultTransactionDateWhenUnset() {
        Sip2Message msg = new Sip2Message();
        String date = msg.getTransactionDate();
        assertNotNull(date);
        assertEquals(18, date.length(), "SIP 日期固定 18 字符");
        // yyyyMMdd + 4 空格 + HHmmss
        assertEquals(' ', date.charAt(8));
    }
}
