package com.library.system.util;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.library.system.base.BaseTest;
import lombok.Data;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

/**
 * DataMaskingUtil 单元测试。
 *
 * <p>覆盖动机：DataMaskingUtil 是被 User 实体、ReaderServiceImpl、AuthServiceImpl 共享的脱敏工具，
 * 任一分支行为退化都会直接导致敏感信息（手机号/身份证/邮箱/银行卡/姓名/地址）泄露到接口响应或日志中。
 * 该类原本无任何直接单元测试覆盖，存在回归风险。</p>
 */
@DisplayName("DataMaskingUtil 单元测试")
class DataMaskingUtilTest extends BaseTest {

    @Nested
    @DisplayName("maskPhone 手机号脱敏")
    class MaskPhoneTests {

        @Test
        @DisplayName("null 输入应原样返回 null")
        void maskPhone_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        @DisplayName("长度小于7应原样返回（防止短号被破坏）")
        void maskPhone_shortInput_shouldReturnAsIs() {
            assertEquals("123456", DataMaskingUtil.maskPhone("123456"));
        }

        @Test
        @DisplayName("长度等于7（边界）应保留首3末4并插入星号")
        void maskPhone_length7_shouldMaskMiddle() {
            // 边界：长度刚好等于阈值7，触发脱敏分支
            assertEquals("123****4567", DataMaskingUtil.maskPhone("1234567"));
        }

        @Test
        @DisplayName("11位标准手机号应保留前3后4")
        void maskPhone_standard11Digits_shouldKeepFirst3AndLast4() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        @DisplayName("含分隔符的非数字手机号也应按长度规则脱敏")
        void maskPhone_nonDigit_shouldMaskByLength() {
            // substring(0,3) + "****" + substring(length-4) = "13-" + "****" + "6789"
            assertEquals("13-****6789", DataMaskingUtil.maskPhone("13-12345-6789"));
        }
    }

    @Nested
    @DisplayName("maskEmail 邮箱脱敏")
    class MaskEmailTests {

        @Test
        @DisplayName("null 输入应原样返回 null")
        void maskEmail_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        @DisplayName("不含 @ 符号应原样返回")
        void maskEmail_noAtSign_shouldReturnAsIs() {
            assertEquals("not-an-email", DataMaskingUtil.maskEmail("not-an-email"));
        }

        @Test
        @DisplayName("空用户名（@domain）应原样返回，避免返回纯星号误判")
        void maskEmail_emptyLocalPart_shouldReturnAsIs() {
            assertEquals("@example.com", DataMaskingUtil.maskEmail("@example.com"));
        }

        @Test
        @DisplayName("单字符用户名应保留并加星号")
        void maskEmail_singleCharLocal_shouldKeepCharAndAddStars() {
            assertEquals("a***@b.com", DataMaskingUtil.maskEmail("a@b.com"));
        }

        @Test
        @DisplayName("多字符用户名应保留首尾字符，中间替换为星号")
        void maskEmail_normalLocal_shouldKeepFirstAndLastChar() {
            // 实际行为：首字符 + *** + 末字符 + @domain
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        @DisplayName("多个 @ 符号应原样返回（非法邮箱不脱敏）")
        void maskEmail_multipleAtSigns_shouldReturnAsIs() {
            assertEquals("a@b@c.com", DataMaskingUtil.maskEmail("a@b@c.com"));
        }
    }

    @Nested
    @DisplayName("maskIdCard 身份证脱敏")
    class MaskIdCardTests {

        @Test
        @DisplayName("null 输入应原样返回 null")
        void maskIdCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }

        @Test
        @DisplayName("长度小于10应原样返回")
        void maskIdCard_shortInput_shouldReturnAsIs() {
            assertEquals("123456789", DataMaskingUtil.maskIdCard("123456789"));
        }

        @Test
        @DisplayName("18位标准身份证应保留前3后4")
        void maskIdCard_standard18Chars_shouldMaskMiddle() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        @DisplayName("长度等于10（边界）应触发脱敏")
        void maskIdCard_length10_shouldMask() {
            assertEquals("123***********7890", DataMaskingUtil.maskIdCard("1234567890"));
        }
    }

    @Nested
    @DisplayName("maskPassword 密码脱敏")
    class MaskPasswordTests {

        @Test
        @DisplayName("null 输入应原样返回 null")
        void maskPassword_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }

        @Test
        @DisplayName("任意非空密码应统一返回固定星号串，不泄露长度信息")
        void maskPassword_anyValue_shouldReturnFixedStars() {
            assertEquals("******", DataMaskingUtil.maskPassword("a"));
            assertEquals("******", DataMaskingUtil.maskPassword("short"));
            assertEquals("******", DataMaskingUtil.maskPassword("very-long-and-complex-p@ssw0rd!"));
        }
    }

    @Nested
    @DisplayName("maskName 姓名脱敏")
    class MaskNameTests {

        @Test
        @DisplayName("null 输入应原样返回 null")
        void maskName_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskName(null));
        }

        @Test
        @DisplayName("空字符串应原样返回空")
        void maskName_empty_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskName(""));
        }

        @Test
        @DisplayName("单字姓名应原样返回")
        void maskName_singleChar_shouldReturnAsIs() {
            assertEquals("张", DataMaskingUtil.maskName("张"));
        }

        @Test
        @DisplayName("双字姓名应保留首字，末字替换为星号")
        void maskName_twoChars_shouldKeepFirstOnly() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("多字姓名应保留首尾字符，中间替换为星号")
        void maskName_multiChars_shouldKeepFirstAndLast() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
            assertEquals("王*五", DataMaskingUtil.maskName("王大五"));
        }
    }

    @Nested
    @DisplayName("maskBankCard 银行卡脱敏")
    class MaskBankCardTests {

        @Test
        @DisplayName("null 输入应原样返回 null")
        void maskBankCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }

        @Test
        @DisplayName("长度小于10应原样返回")
        void maskBankCard_shortInput_shouldReturnAsIs() {
            assertEquals("123456789", DataMaskingUtil.maskBankCard("123456789"));
        }

        @Test
        @DisplayName("19位标准银行卡号应保留前4后4")
        void maskBankCard_standard19Digits_shouldMaskMiddle() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        @DisplayName("长度等于10（边界）应触发脱敏")
        void maskBankCard_length10_shouldMask() {
            assertEquals("1234**********7890", DataMaskingUtil.maskBankCard("1234567890"));
        }
    }

    @Nested
    @DisplayName("maskAddress 地址脱敏")
    class MaskAddressTests {

        @Test
        @DisplayName("null 输入应原样返回 null")
        void maskAddress_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskAddress(null));
        }

        @Test
        @DisplayName("空字符串应原样返回空")
        void maskAddress_empty_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }

        @Test
        @DisplayName("含『区』分隔符的地址应保留到区后一位")
        void maskAddress_withDistrict_shouldKeepUpToDistrictPlus1() {
            // 实际行为：找到『区』后保留区 + 其后1位
            assertEquals("上海市浦东新区张***", DataMaskingUtil.maskAddress("上海市浦东新区张江路123号"));
        }

        @Test
        @DisplayName("含『县』分隔符的地址应保留到县后一位")
        void maskAddress_withCounty_shouldKeepUpToCountyPlus1() {
            assertEquals("上海市浦东新县张***", DataMaskingUtil.maskAddress("上海市浦东新县张江路123号"));
        }

        @Test
        @DisplayName("分隔符位于末尾时应回退到下一个分隔符或截断规则")
        void maskAddress_separatorAtEnd_shouldFallback() {
            // 『区』在末尾(index+1==length)不满足条件，回退到『市』
            assertEquals("北京市朝***", DataMaskingUtil.maskAddress("北京市朝阳区"));
        }

        @Test
        @DisplayName("不含分隔符的长地址应只保留前6位")
        void maskAddress_noSeparatorLong_shouldKeepFirst6Chars() {
            // substring(0,6) 保留前6个字符（测试地址测试）+ "***"
            assertEquals("测试地址测试***", DataMaskingUtil.maskAddress("测试地址测试地址测试"));
        }

        @Test
        @DisplayName("不含分隔符的短地址应原样返回")
        void maskAddress_noSeparatorShort_shouldReturnAsIs() {
            assertEquals("短地址", DataMaskingUtil.maskAddress("短地址"));
        }
    }

    @Nested
    @DisplayName("Jackson 序列化器集成")
    class SerializerIntegrationTests {

        /**
         * 验证 @JsonSerialize(using = DataMaskingUtil.PhoneSerializer.class) 等注解
         * 能在 Jackson 序列化时自动调用对应脱敏方法。
         */
        @Data
        static class MaskingSample {
            @JsonSerialize(using = DataMaskingUtil.PhoneSerializer.class)
            private String phone;
            @JsonSerialize(using = DataMaskingUtil.EmailSerializer.class)
            private String email;
            @JsonSerialize(using = DataMaskingUtil.IdCardSerializer.class)
            private String idCard;
            @JsonSerialize(using = DataMaskingUtil.PasswordSerializer.class)
            private String password;
            @JsonSerialize(using = DataMaskingUtil.NameSerializer.class)
            private String name;
            @JsonSerialize(using = DataMaskingUtil.BankCardSerializer.class)
            private String bankCard;
        }

        @Test
        @DisplayName("序列化时应自动应用所有脱敏规则")
        void serialize_shouldApplyAllMasks() throws IOException {
            MaskingSample sample = new MaskingSample();
            sample.setPhone("13812345678");
            sample.setEmail("test@example.com");
            sample.setIdCard("310101199001011234");
            sample.setPassword("any-password");
            sample.setName("张三");
            sample.setBankCard("6222021234567890123");

            String json = new ObjectMapper().writeValueAsString(sample);

            assertTrue(json.contains("\"phone\":\"138****5678\""), "手机号未脱敏: " + json);
            assertTrue(json.contains("\"email\":\"t***t@example.com\""), "邮箱未脱敏: " + json);
            assertTrue(json.contains("\"idCard\":\"310***********1234\""), "身份证未脱敏: " + json);
            assertTrue(json.contains("\"password\":\"******\""), "密码未脱敏: " + json);
            assertTrue(json.contains("\"name\":\"张*\""), "姓名未脱敏: " + json);
            assertTrue(json.contains("\"bankCard\":\"6222**********0123\""), "银行卡未脱敏: " + json);
        }

        @Test
        @DisplayName("null 字段序列化应保留为 null，不抛异常")
        void serialize_nullFields_shouldSerializeAsNull() throws IOException {
            MaskingSample sample = new MaskingSample();
            // 所有字段均为 null

            String json = new ObjectMapper().writeValueAsString(sample);

            // Jackson 默认会序列化 null 字段
            assertTrue(json.contains("\"phone\":null"), "null 手机号处理异常: " + json);
            assertTrue(json.contains("\"email\":null"), "null 邮箱处理异常: " + json);
        }
    }
}
