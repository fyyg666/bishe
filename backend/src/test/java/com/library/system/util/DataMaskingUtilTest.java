package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * DataMaskingUtil 单元测试
 *
 * 覆盖风险点：
 * - PII（手机号/邮箱/身份证/银行卡/姓名/地址）脱敏边界条件
 * - Jackson 序列化器在 API 响应中自动调用，错误脱敏会导致隐私泄露
 * - 各方法的 null / 空串 / 边界长度 / 多分隔符分支此前均无任何测试覆盖
 */
@DisplayName("DataMaskingUtil 数据脱敏工具测试")
class DataMaskingUtilTest extends BaseTest {

    // ========================================================================
    // 手机号脱敏
    // ========================================================================
    @Nested
    @DisplayName("maskPhone 手机号脱敏")
    class MaskPhoneTests {

        @Test
        @DisplayName("标准11位手机号：保留前3后4中间4个*")
        void maskPhone_standard11Digits() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        @DisplayName("null 应返回 null")
        void maskPhone_null() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        @DisplayName("长度小于7应原样返回（不脱敏）")
        void maskPhone_lengthLessThan7() {
            assertEquals("123456", DataMaskingUtil.maskPhone("123456"));
        }

        @Test
        @DisplayName("正好7位为脱敏边界：应进行脱敏")
        void maskPhone_exactly7() {
            // length=7 不满足 <7，应脱敏：substring(0,3) + **** + substring(3)
            assertEquals("123****4567", DataMaskingUtil.maskPhone("1234567"));
        }

        @Test
        @DisplayName("带国际区号的长号码：仍保留前3后4")
        void maskPhone_longerWithCountryCode() {
            String result = DataMaskingUtil.maskPhone("8613812345678");
            assertEquals("861****5678", result);
        }
    }

    // ========================================================================
    // 邮箱脱敏
    // ========================================================================
    @Nested
    @DisplayName("maskEmail 邮箱脱敏")
    class MaskEmailTests {

        @Test
        @DisplayName("标准邮箱：保留首尾字符中间用***替代")
        void maskEmail_standard() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        @DisplayName("null 应返回 null")
        void maskEmail_null() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        @DisplayName("不含@的字符串应原样返回")
        void maskEmail_noAtSign() {
            assertEquals("notanemail", DataMaskingUtil.maskEmail("notanemail"));
        }

        @Test
        @DisplayName("用户名为空（@开头）应原样返回")
        void maskEmail_emptyUsername() {
            assertEquals("@example.com", DataMaskingUtil.maskEmail("@example.com"));
        }

        @Test
        @DisplayName("用户名仅1位：直接保留并追加***")
        void maskEmail_singleCharUsername() {
            assertEquals("a***@b.com", DataMaskingUtil.maskEmail("a@b.com"));
        }

        @Test
        @DisplayName("用户名2位：保留首尾各1位")
        void maskEmail_twoCharUsername() {
            assertEquals("a***b@b.com", DataMaskingUtil.maskEmail("ab@b.com"));
        }

        @Test
        @DisplayName("多个@符号：split后parts.length!=2应原样返回")
        void maskEmail_multipleAtSigns() {
            assertEquals("a@b@c.com", DataMaskingUtil.maskEmail("a@b@c.com"));
        }
    }

    // ========================================================================
    // 身份证脱敏
    // ========================================================================
    @Nested
    @DisplayName("maskIdCard 身份证号脱敏")
    class MaskIdCardTests {

        @Test
        @DisplayName("标准18位身份证：保留前3后4")
        void maskIdCard_standard18() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        @DisplayName("null 应返回 null")
        void maskIdCard_null() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }

        @Test
        @DisplayName("长度小于10应原样返回")
        void maskIdCard_short() {
            assertEquals("123456789", DataMaskingUtil.maskIdCard("123456789"));
        }

        @Test
        @DisplayName("正好10位为脱敏边界：应进行脱敏")
        void maskIdCard_exactly10() {
            assertEquals("123***********7890", DataMaskingUtil.maskIdCard("1234567890"));
        }
    }

    // ========================================================================
    // 密码脱敏
    // ========================================================================
    @Nested
    @DisplayName("maskPassword 密码脱敏")
    class MaskPasswordTests {

        @Test
        @DisplayName("任意密码统一替换为******")
        void maskPassword_normal() {
            assertEquals("******", DataMaskingUtil.maskPassword("MySecret123!"));
        }

        @Test
        @DisplayName("null 应返回 null")
        void maskPassword_null() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }

        @Test
        @DisplayName("空字符串也应脱敏为******")
        void maskPassword_empty() {
            assertEquals("******", DataMaskingUtil.maskPassword(""));
        }
    }

    // ========================================================================
    // 姓名脱敏
    // ========================================================================
    @Nested
    @DisplayName("maskName 姓名脱敏")
    class MaskNameTests {

        @Test
        @DisplayName("null 应返回 null")
        void maskName_null() {
            assertNull(DataMaskingUtil.maskName(null));
        }

        @Test
        @DisplayName("空字符串应返回空字符串")
        void maskName_empty() {
            assertEquals("", DataMaskingUtil.maskName(""));
        }

        @Test
        @DisplayName("单字姓名应原样返回")
        void maskName_singleChar() {
            assertEquals("张", DataMaskingUtil.maskName("张"));
        }

        @Test
        @DisplayName("两字姓名保留首字尾*")
        void maskName_twoChars() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("三字姓名保留首尾")
        void maskName_threeChars() {
            assertEquals("诸*亮", DataMaskingUtil.maskName("诸葛亮"));
        }

        @Test
        @DisplayName("四字以上姓名保留首尾")
        void maskName_fourChars() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
        }
    }

    // ========================================================================
    // 银行卡号脱敏
    // ========================================================================
    @Nested
    @DisplayName("maskBankCard 银行卡号脱敏")
    class MaskBankCardTests {

        @Test
        @DisplayName("标准19位银行卡：保留前4后4")
        void maskBankCard_standard19() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        @DisplayName("null 应返回 null")
        void maskBankCard_null() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }

        @Test
        @DisplayName("长度小于10应原样返回")
        void maskBankCard_short() {
            assertEquals("123456789", DataMaskingUtil.maskBankCard("123456789"));
        }

        @Test
        @DisplayName("正好10位为脱敏边界")
        void maskBankCard_exactly10() {
            assertEquals("1234**********7890", DataMaskingUtil.maskBankCard("1234567890"));
        }
    }

    // ========================================================================
    // 地址脱敏
    // ========================================================================
    @Nested
    @DisplayName("maskAddress 地址脱敏")
    class MaskAddressTests {

        @Test
        @DisplayName("null 应返回 null")
        void maskAddress_null() {
            assertNull(DataMaskingUtil.maskAddress(null));
        }

        @Test
        @DisplayName("空字符串应返回空字符串")
        void maskAddress_empty() {
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }

        @Test
        @DisplayName("含区的地址：保留到区后一位")
        void maskAddress_withDistrict() {
            // "上海市浦东新区张江路123号" 中 "区" 在 index=6
            // keepIndex = min(8, 14) = 8 → "上海市浦东新区张***"
            assertEquals("上海市浦东新区张***",
                    DataMaskingUtil.maskAddress("上海市浦东新区张江路123号"));
        }

        @Test
        @DisplayName("含县的地址：保留到县后一位")
        void maskAddress_withCounty() {
            // "某某县长街" 中 "县" 在 index=2
            // keepIndex = min(4, 5) = 4 → "某某县长***"
            assertEquals("某某县长***",
                    DataMaskingUtil.maskAddress("某某县长街"));
        }

        @Test
        @DisplayName("含区的地址：按首个匹配分隔符切割且不回退到市级")
        void maskAddress_withDistrict_firstSeparatorWins() {
            // "北京市海淀区中关村" 中 "区" 在 index=5, index+1=6 < 8
            // keepIndex = min(5+2, 8) = 7 → "北京市海淀区中***"
            // 注意：代码遇到第一个分隔符即返回，不会回退到 "市"
            assertEquals("北京市海淀区中***",
                    DataMaskingUtil.maskAddress("北京市海淀区中关村"));
        }

        @Test
        @DisplayName("无分隔符且长度>6：只保留前6个字符")
        void maskAddress_noSeparator_long() {
            assertEquals("abcdef***", DataMaskingUtil.maskAddress("abcdefghijk"));
        }

        @Test
        @DisplayName("无分隔符且长度<=6：原样返回")
        void maskAddress_noSeparator_short() {
            assertEquals("短地址", DataMaskingUtil.maskAddress("短地址"));
        }
    }

    // ========================================================================
    // Jackson 序列化器 — 通过 ObjectMapper 验证端到端脱敏行为
    // ========================================================================
    @Nested
    @DisplayName("Jackson 序列化器集成")
    class SerializerTests {

        @Test
        @DisplayName("PhoneSerializer 序列化手机号应输出脱敏值")
        void phoneSerializer_masksOnSerialize() throws Exception {
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            String json = mapper.writeValueAsString(new PhoneHolder("13812345678"));
            // JSON 中应包含脱敏后的 138****5678，不应出现原始手机号
            assertTrue(json.contains("138****5678"), "序列化后应包含脱敏手机号: " + json);
            assertFalse(json.contains("13812345678"), "序列化后不应包含原始手机号: " + json);
        }

        @Test
        @DisplayName("EmailSerializer 序列化邮箱应输出脱敏值")
        void emailSerializer_masksOnSerialize() throws Exception {
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            String json = mapper.writeValueAsString(new EmailHolder("test@example.com"));
            assertTrue(json.contains("t***t@example.com"), "序列化后应包含脱敏邮箱: " + json);
            assertFalse(json.contains("test@example.com"), "序列化后不应包含原始邮箱: " + json);
        }

        @Test
        @DisplayName("PasswordSerializer 序列化密码应输出******")
        void passwordSerializer_masksOnSerialize() throws Exception {
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            String json = mapper.writeValueAsString(new PasswordHolder("MySecret123!"));
            assertTrue(json.contains("******"), "序列化后应包含******: " + json);
            assertFalse(json.contains("MySecret123!"), "序列化后不应包含原始密码: " + json);
        }

        // 带 @JsonSerialize 注解的内部持有类，用于验证序列化器行为
        // 注：不使用 Lombok 注解以避免 Java 25 + 测试 classpath 下注解处理器失效
        static class PhoneHolder {
            @com.fasterxml.jackson.databind.annotation.JsonSerialize(using = DataMaskingUtil.PhoneSerializer.class)
            private String phone;

            PhoneHolder(String phone) {
                this.phone = phone;
            }

            public String getPhone() {
                return phone;
            }
        }

        static class EmailHolder {
            @com.fasterxml.jackson.databind.annotation.JsonSerialize(using = DataMaskingUtil.EmailSerializer.class)
            private String email;

            EmailHolder(String email) {
                this.email = email;
            }

            public String getEmail() {
                return email;
            }
        }

        static class PasswordHolder {
            @com.fasterxml.jackson.databind.annotation.JsonSerialize(using = DataMaskingUtil.PasswordSerializer.class)
            private String password;

            PasswordHolder(String password) {
                this.password = password;
            }

            public String getPassword() {
                return password;
            }
        }
    }
}
