package com.library.system.util;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.library.system.base.BaseTest;
import lombok.Getter;
import lombok.Setter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 数据脱敏工具类单元测试
 * <p>
 * 覆盖范围：手机号/邮箱/身份证/密码/姓名/银行卡/地址的脱敏边界条件，
 * 以及 Jackson 序列化器在 JSON 序列化时是否真正触发脱敏。
 * 该工具被多处 PII 字段通过 {@code @JsonSerialize(using = ...)} 引用，
 * 一旦边界逻辑退化将直接导致敏感信息泄露，属于高回归风险区域。
 */
@DisplayName("DataMaskingUtil 脱敏工具单元测试")
class DataMaskingUtilTest extends BaseTest {

    // ========================================================================
    // 手机号脱敏
    // ========================================================================
    @Nested
    @DisplayName("maskPhone 手机号脱敏")
    class MaskPhone {

        @Test
        @DisplayName("标准11位手机号：保留前3后4")
        void shouldMaskStandardPhone() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        @DisplayName("短于7位：原样返回不脱敏")
        void shouldReturnAsIsWhenTooShort() {
            assertEquals("123456", DataMaskingUtil.maskPhone("123456"));
        }

        @Test
        @DisplayName("刚好7位：应执行脱敏")
        void shouldMaskWhenExactlySeven() {
            String result = DataMaskingUtil.maskPhone("1234567");
            assertEquals("123****4567", result);
            // 脱敏后长度 = 3 + 4 + 4 = 11
            assertEquals(11, result.length());
        }

        @Test
        @DisplayName("null 入参：原样返回")
        void shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }
    }

    // ========================================================================
    // 邮箱脱敏
    // ========================================================================
    @Nested
    @DisplayName("maskEmail 邮箱脱敏")
    class MaskEmail {

        @Test
        @DisplayName("标准邮箱：用户名保留首尾，中间用***替代")
        void shouldMaskStandardEmail() {
            // username="test" -> 't' + "***" + 't'
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        @DisplayName("单字符用户名：直接保留并追加***")
        void shouldMaskSingleCharUsername() {
            assertEquals("a***@b.com", DataMaskingUtil.maskEmail("a@b.com"));
        }

        @Test
        @DisplayName("不含@：原样返回")
        void shouldReturnAsIsWhenNoAtSign() {
            assertEquals("notanemail", DataMaskingUtil.maskEmail("notanemail"));
        }

        @Test
        @DisplayName("空用户名(@ 开头)：原样返回")
        void shouldReturnAsIsWhenUsernameEmpty() {
            assertEquals("@b.com", DataMaskingUtil.maskEmail("@b.com"));
        }

        @Test
        @DisplayName("多@号：split 后段数不等于2，原样返回")
        void shouldReturnAsIsWhenMultipleAtSigns() {
            assertEquals("a@b@c.com", DataMaskingUtil.maskEmail("a@b@c.com"));
        }

        @Test
        @DisplayName("null 入参：原样返回")
        void shouldReturnNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }
    }

    // ========================================================================
    // 身份证脱敏
    // ========================================================================
    @Nested
    @DisplayName("maskIdCard 身份证脱敏")
    class MaskIdCard {

        @Test
        @DisplayName("18位身份证：保留前3后4")
        void shouldMaskIdCard() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        @DisplayName("短于10位：原样返回")
        void shouldReturnAsIsWhenTooShort() {
            assertEquals("123456789", DataMaskingUtil.maskIdCard("123456789"));
        }

        @Test
        @DisplayName("null 入参：原样返回")
        void shouldReturnNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }
    }

    // ========================================================================
    // 密码脱敏
    // ========================================================================
    @Nested
    @DisplayName("maskPassword 密码脱敏")
    class MaskPassword {

        @Test
        @DisplayName("任意非空密码：统一替换为******")
        void shouldMaskAnyPassword() {
            assertEquals("******", DataMaskingUtil.maskPassword("anypassword"));
            assertEquals("******", DataMaskingUtil.maskPassword("1"));
        }

        @Test
        @DisplayName("null 入参：原样返回")
        void shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }
    }

    // ========================================================================
    // 姓名脱敏
    // ========================================================================
    @Nested
    @DisplayName("maskName 姓名脱敏")
    class MaskName {

        @Test
        @DisplayName("单字姓名：原样返回")
        void shouldKeepSingleCharName() {
            assertEquals("张", DataMaskingUtil.maskName("张"));
        }

        @Test
        @DisplayName("两字姓名：保留首字符")
        void shouldMaskTwoCharName() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("多字姓名：保留首尾字符")
        void shouldMaskLongName() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
        }

        @Test
        @DisplayName("空字符串与null：原样返回")
        void shouldHandleEmptyAndNull() {
            assertEquals("", DataMaskingUtil.maskName(""));
            assertNull(DataMaskingUtil.maskName(null));
        }
    }

    // ========================================================================
    // 银行卡号脱敏
    // ========================================================================
    @Nested
    @DisplayName("maskBankCard 银行卡号脱敏")
    class MaskBankCard {

        @Test
        @DisplayName("19位银行卡：保留前4后4")
        void shouldMaskBankCard() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        @DisplayName("短于10位：原样返回")
        void shouldReturnAsIsWhenTooShort() {
            assertEquals("123456789", DataMaskingUtil.maskBankCard("123456789"));
        }

        @Test
        @DisplayName("null 入参：原样返回")
        void shouldReturnNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }
    }

    // ========================================================================
    // 地址脱敏
    // ========================================================================
    @Nested
    @DisplayName("maskAddress 地址脱敏")
    class MaskAddress {

        @Test
        @DisplayName("含区的地址：按区分隔符截断并追加***")
        void shouldMaskByDistrictSeparator() {
            String result = DataMaskingUtil.maskAddress("上海市浦东新区张江路123号");
            // 必须截断到分隔符附近，且不再泄漏完整地址
            assertTrue(result.startsWith("上海市浦东新区"), "应保留省/市/区前缀");
            assertTrue(result.endsWith("***"), "应以***结尾");
            assertFalse(result.contains("张江路123号"), "完整地址不应泄漏");
        }

        @Test
        @DisplayName("超长无分隔符地址：仅保留前6位")
        void shouldTruncateWhenNoSeparator() {
            assertEquals("abcdef***", DataMaskingUtil.maskAddress("abcdefghij"));
        }

        @Test
        @DisplayName("短地址(<=6)无分隔符：原样返回")
        void shouldReturnShortAddressAsIs() {
            assertEquals("abc", DataMaskingUtil.maskAddress("abc"));
        }

        @Test
        @DisplayName("空字符串与null：原样返回")
        void shouldHandleEmptyAndNull() {
            assertEquals("", DataMaskingUtil.maskAddress(""));
            assertNull(DataMaskingUtil.maskAddress(null));
        }
    }

    // ========================================================================
    // Jackson 序列化器集成
    // ========================================================================
    @Nested
    @DisplayName("Jackson 序列化器集成")
    class SerializerIntegration {

        private final ObjectMapper mapper = new ObjectMapper();

        @Getter
        @Setter
        static class PiiDto {
            @JsonSerialize(using = DataMaskingUtil.PhoneSerializer.class)
            private String phone;

            @JsonSerialize(using = DataMaskingUtil.EmailSerializer.class)
            private String email;

            @JsonSerialize(using = DataMaskingUtil.PasswordSerializer.class)
            private String password;
        }

        @Test
        @DisplayName("序列化时通过 @JsonSerialize 自动触发脱敏")
        void shouldApplyMaskingDuringSerialization() throws Exception {
            PiiDto dto = new PiiDto();
            dto.setPhone("13812345678");
            dto.setEmail("test@example.com");
            dto.setPassword("s3cret");

            String json = mapper.writeValueAsString(dto);

            assertTrue(json.contains("138****5678"), "手机号应被脱敏");
            assertTrue(json.contains("t***t@example.com"), "邮箱应被脱敏");
            assertTrue(json.contains("\"******\""), "密码应被脱敏");
            assertFalse(json.contains("s3cret"), "原始密码不应出现在JSON中");
            assertFalse(json.contains("13812345678"), "原始手机号不应出现在JSON中");
        }
    }
}
