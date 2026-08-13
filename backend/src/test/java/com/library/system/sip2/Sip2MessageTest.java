package com.library.system.sip2;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link Sip2Message} 单元测试。
 * <p>
 * SIP2 是图书馆自助设备（SC）与服务端（ACS）之间的二进制文本协议，{@link Sip2Message#parse(String)}
 * 负责按固定偏移 + 变长字段（{@code AO|AA|AC|...}）解析请求，{@code build*Response} 负责构造响应。
 * 该组件此前无任何直接测试覆盖，属典型的「解析 + 数据验证」复杂逻辑：
 * <ul>
 *   <li>定长子串抽取 {@code extract} 对短输入需安全兜底；</li>
 *   <li>变长字段抽取 {@code extractVar} 依赖 {@code |} / {@code \r} 分隔符与标签定位；</li>
 *   <li>{@code parse} 按两位 code 分派，未知 code 需安全降级；</li>
 *   <li>响应构造需保证字段顺序与分隔符严格符合协议，否则设备无法识别。</li>
 * </ul>
 * 一旦回归将导致自助借还设备通信失败。本测试以「危险/边界输入不崩 + 协议字段正确拼装」为不变量，
 * 覆盖各解析路径与响应构造。
 * </p>
 */
@DisplayName("Sip2Message SIP2 协议解析与响应构造测试")
class Sip2MessageTest extends BaseTest {

    /** SIP2 交易时间戳格式：yyyyMMdd + 4 空格 + HHmmss，共 18 字符。 */
    private static final String TX_DATE = "20260101    120000";
    private static final String NB_DUE_DATE = "20260115    120000";
    private static final String RETURN_DATE = "20260108    120000";
    private static final Pattern SIP_DATE_PATTERN = Pattern.compile("^\\d{8}    \\d{6}$");

    // ==================== parse 分派与字段抽取 ====================

    @Nested
    @DisplayName("parse 按协议码分派解析")
    class ParseDispatchTests {

        @Test
        @DisplayName("Patron Status 请求(23) - 抽取时间戳与 AO/AA/AC/AD 变长字段")
        void parse_patronStatus_extractsFixedAndVariableFields() {
            String raw = "23" + TX_DATE + "AOLIB|AAPAT|ACTERM|ADPWD|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("23", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("LIB", msg.getInstitutionId());
            assertEquals("PAT", msg.getPatronIdentifier());
            assertEquals("TERM", msg.getTerminalPassword());
            assertEquals("PWD", msg.getPatronPassword());
        }

        @Test
        @DisplayName("End Session 请求(35) - 抽取时间戳与归属字段")
        void parse_endSession_extractsFields() {
            String raw = "35" + TX_DATE + "AOLIB|AAPAT|ACTERM|ADPWD|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("35", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("LIB", msg.getInstitutionId());
            assertEquals("PAT", msg.getPatronIdentifier());
            assertEquals("PWD", msg.getPatronPassword());
        }

        @Test
        @DisplayName("Patron Information 请求(63) - 抽取时间戳与归属字段")
        void parse_patronInformation_extractsFields() {
            String raw = "63" + TX_DATE + "AOLIB|AAPAT|ACTERM|ADPWD|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("63", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("PAT", msg.getPatronIdentifier());
        }

        @Test
        @DisplayName("Checkout 请求(29) - 抽取两段定长时间戳与全部变长字段")
        void parse_checkout_extractsBothTimestampsAndVariables() {
            String raw = "29" + TX_DATE + NB_DUE_DATE
                    + "AOLIB|AAPAT|ABBK001|ACTERM|ADPWD|CHPROP|BOY|BIC|BVM|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("29", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals(NB_DUE_DATE, msg.getNbDueDate());
            assertEquals("LIB", msg.getInstitutionId());
            assertEquals("PAT", msg.getPatronIdentifier());
            assertEquals("BK001", msg.getItemIdentifier());
            assertEquals("TERM", msg.getTerminalPassword());
            assertEquals("PWD", msg.getPatronPassword());
            assertEquals("PROP", msg.getItemProperties());
            assertEquals("Y", msg.getFeeAcknowledged());
            assertEquals("C", msg.getCancel());
            assertEquals("M", msg.getMagneticMedia());
        }

        @Test
        @DisplayName("Checkin 请求(09) - 抽取交易时间与归还时间两段定长字段")
        void parse_checkin_extractsBothTimestamps() {
            String raw = "09" + TX_DATE + RETURN_DATE
                    + "AOLIB|ABBK001|ACTERM|CHPROP|BIC|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("09", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals(RETURN_DATE, msg.getReturnDate());
            assertEquals("BK001", msg.getItemIdentifier());
            assertEquals("PROP", msg.getItemProperties());
            assertEquals("C", msg.getCancel());
        }

        @Test
        @DisplayName("Item Information 请求(17) - 抽取时间戳与馆藏标识")
        void parse_itemInformation_extractsFields() {
            String raw = "17" + TX_DATE + "AOLIB|ABBK001|ACTERM|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("17", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("BK001", msg.getItemIdentifier());
            assertEquals("TERM", msg.getTerminalPassword());
        }

        @Test
        @DisplayName("SC Status 请求(93) - 仅抽取时间戳与机构标识")
        void parse_scStatus_extractsFields() {
            String raw = "93" + TX_DATE + "AOLIB|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("93", msg.getCode());
            assertEquals(TX_DATE, msg.getTransactionDate());
            assertEquals("LIB", msg.getInstitutionId());
        }

        @Test
        @DisplayName("未知协议码 - 仅记录 code，不抛异常、不解析其他字段")
        void parse_unknownCode_safeDegradation() {
            Sip2Message msg = Sip2Message.parse("99" + TX_DATE + "AOLIB|");

            assertEquals("99", msg.getCode());
            assertNull(msg.getInstitutionId());
            assertNull(msg.getPatronIdentifier());
        }
    }

    // ==================== 边界条件（extract / extractVar） ====================

    @Nested
    @DisplayName("定长与变长抽取的边界处理")
    class ExtractionBoundaryTests {

        @Test
        @DisplayName("仅含协议码的短输入 - 定长字段安全兜底为空串，不抛越界异常")
        void parse_minimalInput_fixedFieldsEmptyNoException() {
            Sip2Message msg = Sip2Message.parse("23");

            assertEquals("23", msg.getCode());
            // extract(raw, 2, 18) 在长度不足时返回 ""，getTransactionDate 兜底为 now()
            assertEquals("", msg.getTransactionDate());
            assertEquals("", msg.getInstitutionId());
            assertEquals("", msg.getPatronIdentifier());
        }

        @Test
        @DisplayName("变长字段缺失对应标签 - 返回空串而非 null")
        void parse_missingVariableTags_returnsEmptyStrings() {
            String raw = "23" + TX_DATE + "AOLIB|"; // 仅 AO，缺失 AA/AC/AD

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("LIB", msg.getInstitutionId());
            assertEquals("", msg.getPatronIdentifier());
            assertEquals("", msg.getTerminalPassword());
            assertEquals("", msg.getPatronPassword());
        }

        @Test
        @DisplayName("变长字段值后无分隔符直达字符串末尾 - 读取到末尾")
        void parse_variableAtEndNoDelimiter_readsToEnd() {
            String raw = "23" + TX_DATE + "AOLIB|AAPAT";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("PAT", msg.getPatronIdentifier());
        }

        @Test
        @DisplayName("变长字段以 \\r 作为分隔符 - 正确截断（兼容不使用 | 的客户端）")
        void parse_variableDelimitedByCr_truncatesCorrectly() {
            String raw = "23" + TX_DATE + "AOLIB\rAAPAT|";

            Sip2Message msg = Sip2Message.parse(raw);

            assertEquals("LIB", msg.getInstitutionId());
            assertEquals("PAT", msg.getPatronIdentifier());
        }

        @Test
        @DisplayName("输入短于两位协议码 - 抛 StringIndexOutOfBoundsException（刻画当前行为，提示需在上游做长度校验）")
        void parse_inputTooShort_throwsIndexOutOfBounds() {
            assertThrows(StringIndexOutOfBoundsException.class, () -> Sip2Message.parse("2"));
        }
    }

    // ==================== getTransactionDate 兜底 ====================

    @Nested
    @DisplayName("getTransactionDate 兜底逻辑")
    class TransactionDateFallbackTests {

        @Test
        @DisplayName("transactionDate 已显式设置 - 原样返回设置值")
        void getTransactionDate_explicitSet_returnedAsIs() {
            Sip2Message msg = new Sip2Message();
            msg.setTransactionDate(TX_DATE);

            assertEquals(TX_DATE, msg.getTransactionDate());
        }

        @Test
        @DisplayName("transactionDate 为 null - 兜底为当前时间并符合 SIP2 时间戳格式")
        void getTransactionDate_null_fallsBackToNowFormatted() {
            Sip2Message msg = new Sip2Message();

            String date = msg.getTransactionDate();

            assertNotNull(date);
            assertTrue(SIP_DATE_PATTERN.matcher(date).matches(),
                    "兜底时间戳应符合 yyyyMMdd    HHmmss 格式，实际: " + date);
        }
    }

    // ==================== 响应构造 ====================

    @Nested
    @DisplayName("build*Response 协议响应构造")
    class ResponseBuilderTests {

        private Sip2Message newMsg() {
            Sip2Message msg = new Sip2Message();
            // 显式设置时间戳，保证响应体确定性（避免依赖 LocalDateTime.now）
            msg.setTransactionDate(TX_DATE);
            msg.setInstitutionId("LIB");
            msg.setPatronIdentifier("PAT");
            msg.setItemIdentifier("BK001");
            return msg;
        }

        @Test
        @DisplayName("buildAcsStatus - 使用已设机构标识拼装 ACS 状态响应")
        void buildAcsStatus_withInstitutionId() {
            Sip2Message msg = newMsg();

            String resp = msg.buildAcsStatus();

            assertEquals("98" + TX_DATE + "1111111111111"
                    + "AOLIB|" + "AMLibrary System|" + "BXYYYYMMDDHHMMSS|" + "\r", resp);
        }

        @Test
        @DisplayName("buildAcsStatus - 机构标识为 null 时回退默认 LIB001")
        void buildAcsStatus_nullInstitutionId_fallsBackToDefault() {
            Sip2Message msg = new Sip2Message();
            msg.setTransactionDate(TX_DATE);

            String resp = msg.buildAcsStatus();

            assertTrue(resp.contains("AOLIB001|"), "机构标识缺失应回退默认 LIB001");
        }

        @Test
        @DisplayName("buildCheckoutResponse 成功 - 字段顺序与分隔符符合协议")
        void buildCheckoutResponse_success() {
            Sip2Message msg = newMsg();

            String resp = msg.buildCheckoutResponse(true, "Title", NB_DUE_DATE);

            assertEquals("29" + TX_DATE + "11NN" + NB_DUE_DATE
                    + "AAPAT|" + "ABBK001|" + "AJTitle|" + "AH" + NB_DUE_DATE + "|"
                    + "\r", resp);
        }

        @Test
        @DisplayName("buildCheckoutResponse 失败 - 成功位为 0 且附带 AF 失败消息")
        void buildCheckoutResponse_failure() {
            Sip2Message msg = newMsg();

            String resp = msg.buildCheckoutResponse(false, "Title", NB_DUE_DATE);

            assertEquals("29" + TX_DATE + "00NN" + NB_DUE_DATE
                    + "AAPAT|" + "ABBK001|" + "AJTitle|" + "AH" + NB_DUE_DATE + "|"
                    + "AFCheckout failed|"
                    + "\r", resp);
        }

        @Test
        @DisplayName("buildCheckinResponse 成功 - 含两段时间戳与馆藏标识")
        void buildCheckinResponse_success() {
            Sip2Message msg = newMsg();

            String resp = msg.buildCheckinResponse(true, "Title");

            assertEquals("09" + TX_DATE + TX_DATE + "1NN"
                    + "ABBK001|" + "AJTitle|" + "\r", resp);
        }

        @Test
        @DisplayName("buildCheckinResponse 失败 - 附带 AF 失败消息")
        void buildCheckinResponse_failure() {
            Sip2Message msg = newMsg();

            String resp = msg.buildCheckinResponse(false, "Title");

            assertEquals("09" + TX_DATE + TX_DATE + "0NN"
                    + "ABBK001|" + "AJTitle|" + "AFCheckin failed|" + "\r", resp);
        }

        @Test
        @DisplayName("buildPatronStatusResponse 有效读者 - 状态码 000 且 BL/CQ 为 Y")
        void buildPatronStatusResponse_valid() {
            Sip2Message msg = newMsg();

            String resp = msg.buildPatronStatusResponse(true, "Name", 5);

            assertEquals("24" + TX_DATE + "000"
                    + "AEName|" + "AAPAT|" + "BLY|" + "CQY|" + "\r", resp);
        }

        @Test
        @DisplayName("buildPatronStatusResponse 无效读者 - 状态码 Y00 且 BL/CQ 为 N")
        void buildPatronStatusResponse_invalid() {
            Sip2Message msg = newMsg();

            String resp = msg.buildPatronStatusResponse(false, "Name", 5);

            assertEquals("24" + TX_DATE + "Y00"
                    + "AEName|" + "AAPAT|" + "BLN|" + "CQN|" + "\r", resp);
        }

        @Test
        @DisplayName("buildItemInformationResponse 可借 - 状态位 1 且含题名与作者")
        void buildItemInformationResponse_available() {
            Sip2Message msg = newMsg();

            String resp = msg.buildItemInformationResponse(true, "Title", "Author");

            assertEquals("18" + TX_DATE + "101003"
                    + "ABBK001|" + "AJTitle|" + "BDAuthor|" + "\r", resp);
        }

        @Test
        @DisplayName("buildItemInformationResponse 不可借 - 状态位 0")
        void buildItemInformationResponse_unavailable() {
            Sip2Message msg = newMsg();

            String resp = msg.buildItemInformationResponse(false, "Title", "Author");

            assertEquals("18" + TX_DATE + "001003"
                    + "ABBK001|" + "AJTitle|" + "BDAuthor|" + "\r", resp);
        }

        @Test
        @DisplayName("buildCheckoutResponse - 标识字段为 null 时以空串占位，不抛 NPE")
        void buildCheckoutResponse_nullFields_renderedAsEmpty() {
            Sip2Message msg = new Sip2Message();
            msg.setTransactionDate(TX_DATE);

            String resp = msg.buildCheckoutResponse(true, null, NB_DUE_DATE);

            assertEquals("29" + TX_DATE + "11NN" + NB_DUE_DATE
                    + "AA|" + "AB|" + "AJ|" + "AH" + NB_DUE_DATE + "|" + "\r", resp);
        }
    }
}
