package com.library.system.util;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * DataMaskingUtil 单元测试
 *
 * <p>该工具类被 {@code User} 实体的 Jackson 序列化（手机号/邮箱字段）以及
 * AuthServiceImpl、ReaderServiceImpl 在响应构建时直接调用，属于安全敏感的共享工具，
 * 任何脱敏规则回退都会直接造成 PII 泄露。本测试覆盖各脱敏方法的边界条件，
 * 锁定当前脱敏契约。</p>
 */
@DisplayName("DataMaskingUtil 数据脱敏单元测试")
class DataMaskingUtilTest extends BaseTest {

    @Nested
    @DisplayName("手机号脱敏")
    class PhoneMaskTests {

        @Test
        @DisplayName("标准11位手机号应保留前3后4，中间替换为****")
        void maskPhone_standard11Digits_shouldMaskMiddle() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        @DisplayName("null应原样返回")
        void maskPhone_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        @DisplayName("长度小于7应原样返回，避免脱敏破坏过短号码")
        void maskPhone_shorterThan7_shouldReturnAsIs() {
            assertEquals("123456", DataMaskingUtil.maskPhone("123456"));
        }

        @Test
        @DisplayName("长度恰好为7应能脱敏（边界值）")
        void maskPhone_exactly7_shouldMask() {
            assertEquals("123****4567", DataMaskingUtil.maskPhone("1234567"));
        }
    }

    @Nested
    @DisplayName("邮箱脱敏")
    class EmailMaskTests {

        @Test
        @DisplayName("标准邮箱应保留用户名首尾字符并用***填充")
        void maskEmail_standard_shouldMaskUsername() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        @DisplayName("单字符用户名应保留并追加***@")
        void maskEmail_singleCharUsername_shouldKeepAndAppendStars() {
            assertEquals("a***@example.com", DataMaskingUtil.maskEmail("a@example.com"));
        }

        @Test
        @DisplayName("null应原样返回")
        void maskEmail_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        @DisplayName("缺少@符号应原样返回")
        void maskEmail_noAtSymbol_shouldReturnAsIs() {
            assertEquals("notanemail", DataMaskingUtil.maskEmail("notanemail"));
        }

        @Test
        @DisplayName("空用户名应原样返回，避免生成无效邮箱")
        void maskEmail_emptyUsername_shouldReturnAsIs() {
            assertEquals("@example.com", DataMaskingUtil.maskEmail("@example.com"));
        }

        @Test
        @DisplayName("缺少域名部分应原样返回")
        void maskEmail_noDomain_shouldReturnAsIs() {
            assertEquals("test@", DataMaskingUtil.maskEmail("test@"));
        }
    }

    @Nested
    @DisplayName("身份证号脱敏")
    class IdCardMaskTests {

        @Test
        @DisplayName("18位身份证应保留前3后4，中间替换为11个*")
        void maskIdCard_standard18_shouldMaskMiddle() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        @DisplayName("null应原样返回")
        void maskIdCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }

        @Test
        @DisplayName("长度小于10应原样返回，避免破坏短ID")
        void maskIdCard_shorterThan10_shouldReturnAsIs() {
            assertEquals("123456789", DataMaskingUtil.maskIdCard("123456789"));
        }

        @Test
        @DisplayName("长度恰好为10应能脱敏（边界值）")
        void maskIdCard_exactly10_shouldMask() {
            assertEquals("123***********7890", DataMaskingUtil.maskIdCard("1234567890"));
        }
    }

    @Nested
    @DisplayName("密码脱敏")
    class PasswordMaskTests {

        @Test
        @DisplayName("任意密码应统一替换为******")
        void maskPassword_anyPassword_shouldReturnFixedMask() {
            assertEquals("******", DataMaskingUtil.maskPassword("superSecretPwd!"));
        }

        @Test
        @DisplayName("null应原样返回")
        void maskPassword_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }

        @Test
        @DisplayName("空密码也应替换为******")
        void maskPassword_empty_shouldReturnMask() {
            assertEquals("******", DataMaskingUtil.maskPassword(""));
        }
    }

    @Nested
    @DisplayName("姓名脱敏")
    class NameMaskTests {

        @Test
        @DisplayName("两字姓名应保留首字，末字替换为*")
        void maskName_twoChars_shouldKeepFirst() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("多字姓名应保留首尾，中间替换为*")
        void maskName_multiChars_shouldKeepFirstAndLast() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
        }

        @Test
        @DisplayName("单字姓名应原样返回")
        void maskName_singleChar_shouldReturnAsIs() {
            assertEquals("张", DataMaskingUtil.maskName("张"));
        }

        @Test
        @DisplayName("null与空串应原样返回")
        void maskName_nullAndEmpty_shouldReturnAsIs() {
            assertNull(DataMaskingUtil.maskName(null));
            assertEquals("", DataMaskingUtil.maskName(""));
        }
    }

    @Nested
    @DisplayName("银行卡号脱敏")
    class BankCardMaskTests {

        @Test
        @DisplayName("19位卡号应保留前4后4，中间替换为10个*")
        void maskBankCard_standard19_shouldMaskMiddle() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        @DisplayName("null应原样返回")
        void maskBankCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }

        @Test
        @DisplayName("长度小于10应原样返回")
        void maskBankCard_shorterThan10_shouldReturnAsIs() {
            assertEquals("123456789", DataMaskingUtil.maskBankCard("123456789"));
        }
    }

    @Nested
    @DisplayName("地址脱敏")
    class AddressMaskTests {

        @Test
        @DisplayName("含区的地址应截断到区后一位并追加***")
        void maskAddress_containsDistrict_shouldTruncateAfterDistrict() {
            String masked = DataMaskingUtil.maskAddress("上海市浦东新区张江路123号");
            assertTrue(masked.startsWith("上海市浦东新区"), "脱敏后应保留到区: " + masked);
            assertTrue(masked.endsWith("***"), "脱敏后应以***结尾: " + masked);
        }

        @Test
        @DisplayName("含县的地址应截断到县后一位并追加***")
        void maskAddress_containsCounty_shouldTruncateAfterCounty() {
            assertEquals("北京市密云县某***", DataMaskingUtil.maskAddress("北京市密云县某村"));
        }

        @Test
        @DisplayName("含市且无区县的地址应截断到市后一位并追加***")
        void maskAddress_containsCityOnly_shouldTruncateAfterCity() {
            assertEquals("上海市人***", DataMaskingUtil.maskAddress("上海市人民广场"));
        }

        @Test
        @DisplayName("不含分隔符的长地址应只保留前6位并追加***")
        void maskAddress_noSeparatorLong_shouldKeepFirst6() {
            assertEquals("abcdef***", DataMaskingUtil.maskAddress("abcdefg"));
        }

        @Test
        @DisplayName("不含分隔符的短地址应原样返回")
        void maskAddress_noSeparatorShort_shouldReturnAsIs() {
            assertEquals("abc", DataMaskingUtil.maskAddress("abc"));
        }

        @Test
        @DisplayName("null与空串应原样返回")
        void maskAddress_nullAndEmpty_shouldReturnAsIs() {
            assertNull(DataMaskingUtil.maskAddress(null));
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }
    }

    @Nested
    @DisplayName("Jackson 序列化器集成")
    class SerializerTests {

        @Test
        @DisplayName("PhoneSerializer在JSON序列化时应自动脱敏手机号")
        void phoneSerializer_shouldMaskDuringSerialization() throws Exception {
            ObjectMapper mapper = new ObjectMapper();
            Holder holder = new Holder();
            holder.phone = "13812345678";

            String json = mapper.writeValueAsString(holder);

            assertTrue(json.contains("138****5678"), "JSON中应包含脱敏手机号: " + json);
            assertFalse(json.contains("13812345678"), "JSON中不应暴露原始手机号: " + json);
        }

        @Test
        @DisplayName("PhoneSerializer对null字段应输出null而非抛异常")
        void phoneSerializer_nullField_shouldSerializeAsNull() throws Exception {
            ObjectMapper mapper = new ObjectMapper();
            Holder holder = new Holder();
            holder.phone = null;

            String json = mapper.writeValueAsString(holder);

            assertTrue(json.contains("\"phone\":null"), "null字段应序列化为null: " + json);
        }

        static class Holder {
            @JsonSerialize(using = DataMaskingUtil.PhoneSerializer.class)
            public String phone;
        }
    }
}
