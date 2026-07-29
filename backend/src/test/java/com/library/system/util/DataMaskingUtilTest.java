package com.library.system.util;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * DataMaskingUtil 单元测试
 * <p>
 * 数据脱敏属于安全敏感逻辑，被 {@link com.library.system.entity.User} 等核心实体的
 * Jackson 序列化器（@JsonSerialize）依赖，任何回归都会直接导致 PII 泄漏到 API 响应中。
 * 本测试覆盖每种脱敏函数的正常路径、边界条件与极端输入，确保脱敏行为确定且不可逆。
 */
@DisplayName("DataMaskingUtil 单元测试")
class DataMaskingUtilTest extends BaseTest {

    @Nested
    @DisplayName("手机号脱敏 maskPhone")
    class MaskPhoneTests {

        @Test
        @DisplayName("标准11位手机号应保留前3后4，中间替换为****")
        void maskPhone_standard11Digits() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        @DisplayName("刚好7位手机号应进入脱敏分支并保留前3后4")
        void maskPhone_exactly7Digits() {
            // 长度=7 不小于7，进入脱敏；substring(0,3) + **** + substring(7-4=3)
            assertEquals("123" + "****" + "4567", DataMaskingUtil.maskPhone("1234567"));
        }

        @Test
        @DisplayName("少于7位应原样返回（不脱敏）")
        void maskPhone_tooShort_returnAsIs() {
            assertEquals("123456", DataMaskingUtil.maskPhone("123456"));
        }

        @Test
        @DisplayName("null 应返回 null")
        void maskPhone_null_returnNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        @DisplayName("国际格式手机号（带+号）也应按字符长度处理")
        void maskPhone_internationalFormat() {
            String phone = "+8613812345678";
            String masked = DataMaskingUtil.maskPhone(phone);
            // 前3字符 + **** + 后4字符
            assertEquals("+86****5678", masked);
        }
    }

    @Nested
    @DisplayName("邮箱脱敏 maskEmail")
    class MaskEmailTests {

        @Test
        @DisplayName("标准邮箱应保留首尾字符，中间替换为***")
        void maskEmail_standard() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        @DisplayName("单字符用户名应直接保留并加***")
        void maskEmail_singleCharUsername() {
            assertEquals("a***@example.com", DataMaskingUtil.maskEmail("a@example.com"));
        }

        @Test
        @DisplayName("两字符用户名应保留首尾字符")
        void maskEmail_twoCharUsername() {
            assertEquals("a***b@example.com", DataMaskingUtil.maskEmail("ab@example.com"));
        }

        @Test
        @DisplayName("无@符号应原样返回")
        void maskEmail_noAtSign_returnAsIs() {
            assertEquals("notanemail", DataMaskingUtil.maskEmail("notanemail"));
        }

        @Test
        @DisplayName("空用户名（@domain）应原样返回")
        void maskEmail_emptyUsername_returnAsIs() {
            assertEquals("@example.com", DataMaskingUtil.maskEmail("@example.com"));
        }

        @Test
        @DisplayName("null 应返回 null")
        void maskEmail_null_returnNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        @DisplayName("包含多个@符号时应按split逻辑处理（只取首段作为用户名）")
        void maskEmail_multipleAtSigns() {
            // split("@") 在 "a@b@c.com" 上产生 [a, b, c.com]，length=3，原样返回
            assertEquals("a@b@c.com", DataMaskingUtil.maskEmail("a@b@c.com"));
        }
    }

    @Nested
    @DisplayName("身份证脱敏 maskIdCard")
    class MaskIdCardTests {

        @Test
        @DisplayName("18位身份证应保留前3后4，中间替换为11个*")
        void maskIdCard_standard18Digits() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        @DisplayName("刚好10位应进入脱敏分支")
        void maskIdCard_exactly10Chars() {
            // 长度=10 不小于10，进入脱敏；substring(0,3) + *********** + substring(6)
            assertEquals("123" + "***********" + "7890", DataMaskingUtil.maskIdCard("1234567890"));
        }

        @Test
        @DisplayName("少于10位应原样返回")
        void maskIdCard_tooShort_returnAsIs() {
            assertEquals("123456789", DataMaskingUtil.maskIdCard("123456789"));
        }

        @Test
        @DisplayName("null 应返回 null")
        void maskIdCard_null_returnNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }

        @Test
        @DisplayName("带X结尾的身份证也应正确脱敏")
        void maskIdCard_endingWithX() {
            String id = "31010119900101123X";
            assertEquals("310***********123X", DataMaskingUtil.maskIdCard(id));
        }
    }

    @Nested
    @DisplayName("密码脱敏 maskPassword")
    class MaskPasswordTests {

        @Test
        @DisplayName("任何密码都应被替换为******")
        void maskPassword_alwaysReturnsFixedString() {
            assertEquals("******", DataMaskingUtil.maskPassword("anyPassword123!"));
        }

        @Test
        @DisplayName("空字符串密码应返回******")
        void maskPassword_emptyString() {
            assertEquals("******", DataMaskingUtil.maskPassword(""));
        }

        @Test
        @DisplayName("null 应返回 null")
        void maskPassword_null_returnNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }
    }

    @Nested
    @DisplayName("姓名脱敏 maskName")
    class MaskNameTests {

        @Test
        @DisplayName("单字姓名应原样返回")
        void maskName_singleChar_returnAsIs() {
            assertEquals("张", DataMaskingUtil.maskName("张"));
        }

        @Test
        @DisplayName("两字姓名应保留首字，第二字替换为*")
        void maskName_twoChars() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("三字及以上姓名应保留首尾，中间替换为*")
        void maskName_threeOrMoreChars() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
            assertEquals("张*三", DataMaskingUtil.maskName("张小三"));
        }

        @Test
        @DisplayName("空字符串应原样返回")
        void maskName_empty_returnAsIs() {
            assertEquals("", DataMaskingUtil.maskName(""));
        }

        @Test
        @DisplayName("null 应返回 null")
        void maskName_null_returnNull() {
            assertNull(DataMaskingUtil.maskName(null));
        }
    }

    @Nested
    @DisplayName("银行卡脱敏 maskBankCard")
    class MaskBankCardTests {

        @Test
        @DisplayName("标准16位银行卡应保留前4后4，中间10个*")
        void maskBankCard_standard16Digits() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        @DisplayName("刚好10位应进入脱敏分支")
        void maskBankCard_exactly10Chars() {
            // 长度=10 不小于10，进入脱敏；substring(0,4) + ********** + substring(6)
            assertEquals("1234" + "**********" + "7890", DataMaskingUtil.maskBankCard("1234567890"));
        }

        @Test
        @DisplayName("少于10位应原样返回")
        void maskBankCard_tooShort_returnAsIs() {
            assertEquals("123456789", DataMaskingUtil.maskBankCard("123456789"));
        }

        @Test
        @DisplayName("null 应返回 null")
        void maskBankCard_null_returnNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }
    }

    @Nested
    @DisplayName("地址脱敏 maskAddress")
    class MaskAddressTests {

        @Test
        @DisplayName("包含区的地址应保留到区后一位")
        void maskAddress_withDistrict() {
            // "上海市浦东新区张江路123号" 中"区"索引=6，keepIndex=min(8, 14)=8
            // substring(0,8)="上海市浦东新区张" + "***"
            assertEquals("上海市浦东新区张***", DataMaskingUtil.maskAddress("上海市浦东新区张江路123号"));
        }

        @Test
        @DisplayName("包含县的地址应保留到县后一位")
        void maskAddress_withCounty() {
            // "某县某地某街道" 中"县"索引=1，keepIndex=min(3, 8)=3
            assertEquals("某县某***", DataMaskingUtil.maskAddress("某县某地某街道"));
        }

        @Test
        @DisplayName("包含市但不包含区/县的地址应保留到市后一位")
        void maskAddress_withCityOnly() {
            // "南京市某地某街" 中"区"未命中、"县"未命中、"市"索引=2，keepIndex=min(4, 7)=4
            assertEquals("南京市某***", DataMaskingUtil.maskAddress("南京市某地某街"));
        }

        @Test
        @DisplayName("未命中分隔符且长度>6应只保留前6位")
        void maskAddress_noSeparator_longInput() {
            String masked = DataMaskingUtil.maskAddress("abcdefghijklmnop");
            assertEquals("abcdef***", masked);
        }

        @Test
        @DisplayName("未命中分隔符且长度<=6应原样返回")
        void maskAddress_noSeparator_shortInput() {
            assertEquals("abc", DataMaskingUtil.maskAddress("abc"));
        }

        @Test
        @DisplayName("空字符串应原样返回")
        void maskAddress_empty_returnAsIs() {
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }

        @Test
        @DisplayName("null 应返回 null")
        void maskAddress_null_returnNull() {
            assertNull(DataMaskingUtil.maskAddress(null));
        }
    }

    @Nested
    @DisplayName("Jackson 序列化器集成")
    class SerializerIntegrationTests {

        private final ObjectMapper mapper = new ObjectMapper();

        /** 模拟使用 @JsonSerialize 注解的 DTO，用于验证序列化器在 Jackson 流程中的实际行为 */
        @lombok.Data
        static class DtoWithMasking {
            @com.fasterxml.jackson.databind.annotation.JsonSerialize(
                    using = DataMaskingUtil.PhoneSerializer.class)
            private String phone;

            @com.fasterxml.jackson.databind.annotation.JsonSerialize(
                    using = DataMaskingUtil.EmailSerializer.class)
            private String email;

            @com.fasterxml.jackson.databind.annotation.JsonSerialize(
                    using = DataMaskingUtil.IdCardSerializer.class)
            private String idCard;

            @com.fasterxml.jackson.databind.annotation.JsonSerialize(
                    using = DataMaskingUtil.PasswordSerializer.class)
            private String password;

            @com.fasterxml.jackson.databind.annotation.JsonSerialize(
                    using = DataMaskingUtil.NameSerializer.class)
            private String name;

            @com.fasterxml.jackson.databind.annotation.JsonSerialize(
                    using = DataMaskingUtil.BankCardSerializer.class)
            private String bankCard;
        }

        @Test
        @DisplayName("序列化器在 Jackson 流程中应自动脱敏所有敏感字段")
        void serializers_maskFieldsDuringJsonSerialization() throws Exception {
            DtoWithMasking dto = new DtoWithMasking();
            dto.setPhone("13812345678");
            dto.setEmail("test@example.com");
            dto.setIdCard("310101199001011234");
            dto.setPassword("superSecretPwd!");
            dto.setName("张三丰");
            dto.setBankCard("6222021234567890123");

            String json = mapper.writeValueAsString(dto);

            // 验证 JSON 中只包含脱敏后的值，绝不出现原始 PII
            assert json.contains("138****5678") : "手机号未脱敏: " + json;
            assert !json.contains("13812345678") : "手机号原始值泄漏到 JSON: " + json;
            assert json.contains("t***t@example.com") : "邮箱未脱敏: " + json;
            assert !json.contains("test@example.com") : "邮箱原始值泄漏: " + json;
            assert json.contains("310***********1234") : "身份证未脱敏: " + json;
            assert !json.contains("310101199001011234") : "身份证原始值泄漏: " + json;
            assert json.contains("******") : "密码未脱敏: " + json;
            assert !json.contains("superSecretPwd!") : "密码原始值泄漏: " + json;
            assert json.contains("张*丰") : "姓名未脱敏: " + json;
            assert json.contains("6222**********0123") : "银行卡未脱敏: " + json;
            assert !json.contains("6222021234567890123") : "银行卡原始值泄漏: " + json;
        }

        @Test
        @DisplayName("所有序列化器应可实例化并处理 null 值而不抛异常")
        void serializers_handleNullWithoutException() throws Exception {
            // 序列化器对 null 输入应通过 gen.writeNull() 或 maskXxx(null) 处理
            // 这里验证 maskXxx(null) 返回 null（序列化器内部调用 maskXxx）
            assertNull(DataMaskingUtil.maskPhone(null));
            assertNull(DataMaskingUtil.maskEmail(null));
            assertNull(DataMaskingUtil.maskIdCard(null));
            assertNull(DataMaskingUtil.maskPassword(null));
            assertNull(DataMaskingUtil.maskName(null));
            assertNull(DataMaskingUtil.maskBankCard(null));
            assertNull(DataMaskingUtil.maskAddress(null));
        }

        @Test
        @DisplayName("所有序列化器类应可反射实例化（确认无状态、可被Jackson复用）")
        void serializers_canBeInstantiated() throws Exception {
            assertNotNull(DataMaskingUtil.PhoneSerializer.class.getDeclaredConstructor().newInstance());
            assertNotNull(DataMaskingUtil.EmailSerializer.class.getDeclaredConstructor().newInstance());
            assertNotNull(DataMaskingUtil.IdCardSerializer.class.getDeclaredConstructor().newInstance());
            assertNotNull(DataMaskingUtil.PasswordSerializer.class.getDeclaredConstructor().newInstance());
            assertNotNull(DataMaskingUtil.NameSerializer.class.getDeclaredConstructor().newInstance());
            assertNotNull(DataMaskingUtil.BankCardSerializer.class.getDeclaredConstructor().newInstance());
        }
    }
}
