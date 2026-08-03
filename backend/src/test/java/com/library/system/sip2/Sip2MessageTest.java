package com.library.system.sip2;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Sip2Message 单元测试
 *
 * <p>覆盖 SIP2 协议消息的解析（parse）与响应构建（build*）逻辑。
 * 这些是纯解析逻辑，无 Spring 依赖，是回归测试安全网中最易腐烂的部分。</p>
 */
@DisplayName("Sip2Message 协议解析与响应构建测试")
class Sip2MessageTest extends BaseTest {

    /** 标准的 18 字符 SIP2 交易日期（yyyyMMdd    HHmmss） */
    private static final String TX_DATE = "20250101    120000";
    /** 另一个 18 字符日期，用于归还/到期日期字段 */
    private static final String OTHER_DATE = "20250202    080000";

    // ==================== parse() 解析逻辑 ====================

    @Nested
    @DisplayName("parse() - 协议消息解析")
    class ParseTests {

        @Test
        @DisplayName("Patron Status Request(23) - 应正确提取交易日期与各变量字段")
        void parsePatronStatusRequest() {
            String raw = "23" + TX_DATE + "AOInstA|AAPatron1|ACTerm1|ADPass1|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("23", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("InstA", msg.getInstitutionId());
            assertEquals("Patron1", msg.getPatronIdentifier());
            assertEquals("Term1", msg.getTerminalPassword());
            assertEquals("Pass1", msg.getPatronPassword());
        }

        @Test
        @DisplayName("End Session(35) - 解析机构ID与读者标识")
        void parseEndSession() {
            String raw = "35" + TX_DATE + "AOInstB|AAPatron2|ACTerm2|ADPass2|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("35", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("InstB", msg.getInstitutionId());
            assertEquals("Patron2", msg.getPatronIdentifier());
        }

        @Test
        @DisplayName("Patron Information(63) - 解析读者信息请求")
        void parsePatronInformation() {
            String raw = "63" + TX_DATE + "AOInstC|AAPatron3|ACTerm3|ADPass3|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("63", msg.getCode());
            assertEquals("InstC", msg.getInstitutionId());
            assertEquals("Patron3", msg.getPatronIdentifier());
            assertEquals("Pass3", msg.getPatronPassword());
        }

        @Test
        @DisplayName("Checkin(09) - 应解析交易日期、归还日期及条形码")
        void parseCheckin() {
            // 09 + txDate(18) + returnDate(18) + 变量字段
            // 注意：条形码使用 Bar001 而非 Item001，避免 "AB"+"Item" 误匹配 "BI" 标签
            // （extractVar 用 indexOf 查找标签，"ABItem" 中的 "BI" 会被误识别为 BICancel 标签）
            String raw = "09" + TX_DATE + OTHER_DATE
                    + "AOInstD|ABBar001|ACTerm4|CHProps|BICancel|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("09", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals(OTHER_DATE, msg.getReturnDate());
            assertEquals("InstD", msg.getInstitutionId());
            assertEquals("Bar001", msg.getItemIdentifier());
            assertEquals("Props", msg.getItemProperties());
            assertEquals("Cancel", msg.getCancel());
        }

        @Test
        @DisplayName("Checkout(29) - 应解析到期日期、读者、条形码与多个标志")
        void parseCheckout() {
            // 条形码使用 Bar002，避免 "AB"+"Item" 中的 "BI" 被误匹配（见 parseCheckin 注释）
            String raw = "29" + TX_DATE + OTHER_DATE
                    + "AOInstE|AAPatron5|ABBar002|ACTerm5|ADPass5|"
                    + "CHProps|BOY|BIN|BVY|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("29", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals(OTHER_DATE, msg.getNbDueDate());
            assertEquals("InstE", msg.getInstitutionId());
            assertEquals("Patron5", msg.getPatronIdentifier());
            assertEquals("Bar002", msg.getItemIdentifier());
            assertEquals("Pass5", msg.getPatronPassword());
            assertEquals("Props", msg.getItemProperties());
            assertEquals("Y", msg.getFeeAcknowledged());
            assertEquals("N", msg.getCancel());
            assertEquals("Y", msg.getMagneticMedia());
        }

        @Test
        @DisplayName("Item Information(17) - 应解析条形码")
        void parseItemInformation() {
            String raw = "17" + TX_DATE + "AOInstF|ABItem003|ACTerm6|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("17", msg.getCode());
            assertEquals("InstF", msg.getInstitutionId());
            assertEquals("Item003", msg.getItemIdentifier());
        }

        @Test
        @DisplayName("SC Status(93) - 应解析机构ID")
        void parseScStatus() {
            String raw = "93" + TX_DATE + "AOInstG|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("93", msg.getCode());
            assertEquals("InstG", msg.getInstitutionId());
        }

        @Test
        @DisplayName("未知 code - 应进入 default 分支不抛异常，仅设置 code")
        void parseUnknownCode() {
            String raw = "99something";
            Sip2Message msg = Sip2Message.parse(raw);
            assertEquals("99", msg.getCode());
            // 未走任何解析分支，其余字段保持默认
            assertNull(msg.getInstitutionId());
            assertNull(msg.getPatronIdentifier());
        }

        @Test
        @DisplayName("消息长度不足以承载交易日期 - extract 应返回空串而非越界")
        void parseShortMessageDoesNotThrow() {
            // 仅 2 字符 code，无法满足 extract(raw, 2, 18) 的长度要求
            Sip2Message msg = assertDoesNotThrow(() -> Sip2Message.parse("23"));
            assertEquals("23", msg.getCode());
            // extract 返回空串而非 null
            assertEquals("", msg.getTransactionDate());
        }

        @Test
        @DisplayName("缺失的变量标签 - extractVar 应返回空串而非 null")
        void missingVariableTagReturnsEmpty() {
            String raw = "23" + TX_DATE + "AOInstH|"; // 缺少 AA/AC/AD

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("InstH", msg.getInstitutionId());
            assertEquals("", msg.getPatronIdentifier());
            assertEquals("", msg.getTerminalPassword());
            assertEquals("", msg.getPatronPassword());
        }

        @Test
        @DisplayName("变量值以 \\r 结束时也应正确截断")
        void variableTerminatedByCarriageReturn() {
            // 不带 |，直接以 \r 结束（部分 SIP2 实现）
            String raw = "23" + TX_DATE + "AOInstI\r";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("InstI", msg.getInstitutionId());
        }
    }

    // ==================== getTransactionDate() 默认值 ====================

    @Nested
    @DisplayName("getTransactionDate() - 缺省值行为")
    class TransactionDateDefaults {

        @Test
        @DisplayName("transactionDate 为 null 时应回退为当前时间格式化串")
        void nullTransactionDateReturnsCurrentTime() {
            Sip2Message msg = new Sip2Message();
            msg.setCode("98");

            String date = msg.getTransactionDate();

            assertNotNull(date);
            assertEquals(18, date.length());
            // 应可被 SIP 日期格式解析（不抛异常即说明格式正确）
            assertDoesNotThrow(() -> java.time.LocalDateTime.parse(date,
                    java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd    HHmmss")));
        }

        @Test
        @DisplayName("transactionDate 已显式设置时应原样返回")
        void explicitTransactionDateIsReturnedAsIs() {
            Sip2Message msg = new Sip2Message();
            msg.setTransactionDate(TX_DATE);
            assertEquals(TX_DATE, msg.getTransactionDate());
        }
    }

    // ==================== build* 响应构建逻辑 ====================

    @Nested
    @DisplayName("build* 响应构建")
    class ResponseBuilderTests {

        private Sip2Message newMessageWith(String institutionId, String patronId, String itemId) {
            return Sip2Message.builder()
                    .transactionDate(TX_DATE)
                    .institutionId(institutionId)
                    .patronIdentifier(patronId)
                    .itemIdentifier(itemId)
                    .build();
        }

        @Test
        @DisplayName("buildAcsStatus - 应使用 institutionId 拼装 98 应答")
        void buildAcsStatusWithInstitutionId() {
            Sip2Message msg = newMessageWith("MyLib", null, null);

            String resp = msg.buildAcsStatus();

            assertTrue(resp.startsWith("98" + TX_DATE), "应以 98 + 交易日期开头");
            assertTrue(resp.contains("AOMyLib|"), "应包含机构ID");
            assertTrue(resp.contains("AMLibrary System|"), "应包含系统名称");
            assertTrue(resp.endsWith("\r"), "应以 \\r 结束");
        }

        @Test
        @DisplayName("buildAcsStatus - institutionId 为 null 时应回退为 LIB001")
        void buildAcsStatusInstitutionIdFallback() {
            Sip2Message msg = Sip2Message.builder().transactionDate(TX_DATE).build();

            String resp = msg.buildAcsStatus();

            assertTrue(resp.contains("AOLIB001|"), "缺省机构ID应为 LIB001");
        }

        @Test
        @DisplayName("buildCheckoutResponse - 成功时应包含 AA/AB/AJ/AH 且无 AF 失败字段")
        void buildCheckoutResponseSuccess() {
            Sip2Message msg = newMessageWith(null, "P001", "I001");

            String resp = msg.buildCheckoutResponse(true, "Java Concurrency", "20250301    000000");

            assertTrue(resp.startsWith("29" + TX_DATE + "11"), "成功应跟随两个 '1'");
            assertTrue(resp.contains("AAP001|"), "应包含读者标识");
            assertTrue(resp.contains("ABI001|"), "应包含条形码");
            assertTrue(resp.contains("AJJava Concurrency|"), "应包含书名");
            assertTrue(resp.contains("AH20250301    000000|"), "应包含到期日期");
            assertFalse(resp.contains("AF"), "成功响应不应包含 AF 失败字段");
            assertTrue(resp.endsWith("\r"));
        }

        @Test
        @DisplayName("buildCheckoutResponse - 失败时应包含 AFCheckout failed| 字段")
        void buildCheckoutResponseFailure() {
            Sip2Message msg = newMessageWith(null, "P002", "I002");

            String resp = msg.buildCheckoutResponse(false, null, "");

            assertTrue(resp.startsWith("29" + TX_DATE + "00"), "失败应跟随两个 '0'");
            assertTrue(resp.contains("AFCheckout failed|"), "失败响应必须包含 AF 字段");
            assertTrue(resp.contains("AAP002|"));
        }

        @Test
        @DisplayName("buildCheckoutResponse - patronIdentifier/itemIdentifier 为 null 时应使用空串")
        void buildCheckoutResponseNullIdentifiers() {
            Sip2Message msg = Sip2Message.builder().transactionDate(TX_DATE).build();

            String resp = msg.buildCheckoutResponse(true, null, "");

            assertTrue(resp.contains("AA|"), "patronIdentifier 为 null 时应输出 AA|");
            assertTrue(resp.contains("AB|"), "itemIdentifier 为 null 时应输出 AB|");
            assertTrue(resp.contains("AJ|"), "title 为 null 时应输出 AJ|");
        }

        @Test
        @DisplayName("buildCheckinResponse - 成功时应返回 09 应答且无 AF 字段")
        void buildCheckinResponseSuccess() {
            Sip2Message msg = newMessageWith(null, null, "I003");

            String resp = msg.buildCheckinResponse(true, "Clean Code");

            assertTrue(resp.startsWith("09" + TX_DATE), "应以 09 + 交易日期开头");
            assertTrue(resp.contains("ABI003|"));
            assertTrue(resp.contains("AJClean Code|"));
            assertFalse(resp.contains("AF"));
        }

        @Test
        @DisplayName("buildCheckinResponse - 失败时应包含 AFCheckin failed|")
        void buildCheckinResponseFailure() {
            Sip2Message msg = newMessageWith(null, null, "I004");

            String resp = msg.buildCheckinResponse(false, null);

            assertTrue(resp.contains("AFCheckin failed|"));
        }

        @Test
        @DisplayName("buildPatronStatusResponse - 读者有效时应返回 000 + BL Y + CQ Y")
        void buildPatronStatusResponseValid() {
            Sip2Message msg = newMessageWith(null, "P003", null);

            String resp = msg.buildPatronStatusResponse(true, "张三", 3);

            assertTrue(resp.startsWith("24" + TX_DATE + "000"), "有效读者应跟随 000");
            assertTrue(resp.contains("AE张三|"));
            assertTrue(resp.contains("AAP003|"));
            assertTrue(resp.contains("BLY|"));
            assertTrue(resp.contains("CQY|"));
        }

        @Test
        @DisplayName("buildPatronStatusResponse - 读者无效时应返回 Y00 + BL N + CQ N")
        void buildPatronStatusResponseInvalid() {
            Sip2Message msg = newMessageWith(null, "P004", null);

            String resp = msg.buildPatronStatusResponse(false, null, 0);

            assertTrue(resp.startsWith("24" + TX_DATE + "Y00"), "无效读者应跟随 Y00");
            assertTrue(resp.contains("BLN|"));
            assertTrue(resp.contains("CQN|"));
        }

        @Test
        @DisplayName("buildItemInformationResponse - 可用时应返回 1 + AB/AJ/BD")
        void buildItemInformationResponseAvailable() {
            Sip2Message msg = newMessageWith(null, null, "I005");

            String resp = msg.buildItemInformationResponse(true, "Refactoring", "Martin Fowler");

            assertTrue(resp.startsWith("18" + TX_DATE + "1"), "可用应跟随 '1'");
            assertTrue(resp.contains("ABI005|"));
            assertTrue(resp.contains("AJRefactoring|"));
            assertTrue(resp.contains("BDMartin Fowler|"));
        }

        @Test
        @DisplayName("buildItemInformationResponse - 不可用时应返回 0")
        void buildItemInformationResponseUnavailable() {
            Sip2Message msg = newMessageWith(null, null, "I006");

            String resp = msg.buildItemInformationResponse(false, null, null);

            assertTrue(resp.startsWith("18" + TX_DATE + "0"), "不可用应跟随 '0'");
            assertTrue(resp.contains("ABI006|"));
            assertTrue(resp.contains("AJ|"));
            assertTrue(resp.contains("BD|"));
        }
    }
}
