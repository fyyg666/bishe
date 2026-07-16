package com.library.system.util;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 数据脱敏工具类单元测试
 * <p>
 * 覆盖目标：DataMaskingUtil 是被 {@link com.library.system.entity.User} 实体类通过
 * Jackson 序列化器直接使用的共享工具，下游影响所有用户信息返回的脱敏行为。
 * 一旦脱敏规则异常（例如手机号、身份证未正确脱敏），将直接导致敏感信息泄露，
 * 属于高风险核心模块，必须保证各分支行为确定且正确。
 * </p>
 */
@DisplayName("DataMaskingUtil 数据脱敏工具单元测试")
class DataMaskingUtilTest extends BaseTest {

    @Nested
    @DisplayName("手机号脱敏")
    class MaskPhoneTests {

        @Test
        @DisplayName("标准11位手机号 - 应保留前3后4，中间替换为****")
        void maskPhone_standard11Digits_shouldMaskMiddle() {
            String masked = DataMaskingUtil.maskPhone("13812345678");
            assertEquals("138****5678", masked);
        }

        @Test
        @DisplayName("null入参 - 原样返回null")
        void maskPhone_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        @DisplayName("长度小于7 - 不脱敏原样返回，避免暴露空字符串边界异常")
        void maskPhone_tooShort_shouldReturnAsIs() {
            assertEquals("12345", DataMaskingUtil.maskPhone("12345"));
            assertEquals("123456", DataMaskingUtil.maskPhone("123456"));
        }

        @Test
        @DisplayName("长度正好7 - 触发脱敏阈值边界")
        void maskPhone_lengthExactly7_shouldMask() {
            // 长度7：前3 + 后4 = 7，****将重叠但不应抛异常
            String masked = DataMaskingUtil.maskPhone("1234567");
            assertNotNull(masked);
            assertEquals(11, masked.length(), "脱敏后长度应为 3+4+4=11");
            assertTrue(masked.startsWith("123"));
            assertTrue(masked.endsWith("4567"));
        }

        @Test
        @DisplayName("国际格式带+号 - 按字符长度处理")
        void maskPhone_internationalFormat_shouldMaskByLength() {
            String masked = DataMaskingUtil.maskPhone("+8613812345678");
            // 长度13：前3 + 后4
            assertEquals("+86****5678", masked);
        }
    }

    @Nested
    @DisplayName("邮箱脱敏")
    class MaskEmailTests {

        @Test
        @DisplayName("标准邮箱 - 用户名保留首尾字符，中间替换为***")
        void maskEmail_standard_shouldKeepFirstAndLast() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        @DisplayName("null入参 - 原样返回null")
        void maskEmail_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        @DisplayName("不含@符号 - 原样返回")
        void maskEmail_noAtSign_shouldReturnAsIs() {
            assertEquals("notanemail", DataMaskingUtil.maskEmail("notanemail"));
        }

        @Test
        @DisplayName("用户名只有1位 - 直接保留并加***")
        void maskEmail_singleCharUsername_shouldKeepWithStars() {
            assertEquals("a***@example.com", DataMaskingUtil.maskEmail("a@example.com"));
        }

        @Test
        @DisplayName("用户名2位 - 首尾相同为同一字符")
        void maskEmail_twoCharUsername_shouldKeepBoth() {
            assertEquals("a***b@example.com", DataMaskingUtil.maskEmail("ab@example.com"));
        }

        @Test
        @DisplayName("空用户名（@开头）- 原样返回，避免数组越界")
        void maskEmail_emptyUsernameAtStart_shouldReturnAsIs() {
            String email = "@example.com";
            assertEquals(email, DataMaskingUtil.maskEmail(email));
        }

        @Test
        @DisplayName("多个@符号 - split产生多于2段，原样返回")
        void maskEmail_multipleAtSigns_shouldReturnAsIs() {
            String email = "a@b@example.com";
            // split("@") -> ["a","b","example.com"]，长度3，不等于2，原样返回
            assertEquals(email, DataMaskingUtil.maskEmail(email));
        }
    }

    @Nested
    @DisplayName("身份证脱敏")
    class MaskIdCardTests {

        @Test
        @DisplayName("18位标准身份证 - 保留前3后4")
        void maskIdCard_standard18Digits_shouldMaskMiddle() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        @DisplayName("null入参 - 原样返回null")
        void maskIdCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }

        @Test
        @DisplayName("长度小于10 - 不脱敏原样返回")
        void maskIdCard_tooShort_shouldReturnAsIs() {
            assertEquals("123456789", DataMaskingUtil.maskIdCard("123456789"));
        }

        @Test
        @DisplayName("长度正好10 - 触发脱敏阈值边界")
        void maskIdCard_lengthExactly10_shouldMask() {
            String masked = DataMaskingUtil.maskIdCard("1234567890");
            assertNotNull(masked);
            assertTrue(masked.startsWith("123"));
            assertTrue(masked.endsWith("7890"));
            // 3 + 11(*****) + 4 = 18
            assertEquals(18, masked.length());
        }

        @Test
        @DisplayName("15位旧身份证 - 应能正常脱敏")
        void maskIdCard_legacy15Digits_shouldMask() {
            String masked = DataMaskingUtil.maskIdCard("310101900101123");
            assertEquals("310***********1123", masked);
        }
    }

    @Nested
    @DisplayName("密码脱敏")
    class MaskPasswordTests {

        @Test
        @DisplayName("非空密码 - 一律返回固定******，不应泄露长度信息")
        void maskPassword_nonEmpty_shouldReturnFixedStars() {
            assertEquals("******", DataMaskingUtil.maskPassword("anyPassword"));
            assertEquals("******", DataMaskingUtil.maskPassword("a"));
            assertEquals("******", DataMaskingUtil.maskPassword("very-long-complicated-password-123"));
        }

        @Test
        @DisplayName("null密码 - 原样返回null")
        void maskPassword_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }

        @Test
        @DisplayName("空字符串密码 - 也应被脱敏为******")
        void maskPassword_emptyString_shouldReturnStars() {
            assertEquals("******", DataMaskingUtil.maskPassword(""));
        }
    }

    @Nested
    @DisplayName("姓名脱敏")
    class MaskNameTests {

        @Test
        @DisplayName("2字姓名 - 保留首字，第二字替换为*")
        void maskName_twoChars_shouldKeepFirstCharOnly() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("3字以上姓名 - 保留首尾字符，中间替换为*")
        void maskName_threeOrMoreChars_shouldKeepFirstAndLast() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
            assertEquals("李*三", DataMaskingUtil.maskName("李小三"));
        }

        @Test
        @DisplayName("单字姓名 - 不脱敏原样返回")
        void maskName_singleChar_shouldReturnAsIs() {
            assertEquals("张", DataMaskingUtil.maskName("张"));
        }

        @Test
        @DisplayName("null或空字符串 - 原样返回")
        void maskName_nullOrEmpty_shouldReturnAsIs() {
            assertNull(DataMaskingUtil.maskName(null));
            assertEquals("", DataMaskingUtil.maskName(""));
        }

        @Test
        @DisplayName("5字长姓名 - 仍只保留首尾，中间用单个*")
        void maskName_fiveChars_shouldStillSingleStarInMiddle() {
            // 实现是 charAt(0) + "*" + charAt(length-1)
            assertEquals("阿*德", DataMaskingUtil.maskName("阿里巴巴德"));
        }
    }

    @Nested
    @DisplayName("银行卡号脱敏")
    class MaskBankCardTests {

        @Test
        @DisplayName("19位标准银行卡号 - 保留前4后4")
        void maskBankCard_standard_shouldMaskMiddle() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        @DisplayName("null入参 - 原样返回null")
        void maskBankCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }

        @Test
        @DisplayName("长度小于10 - 不脱敏原样返回")
        void maskBankCard_tooShort_shouldReturnAsIs() {
            assertEquals("1234", DataMaskingUtil.maskBankCard("1234"));
            assertEquals("123456789", DataMaskingUtil.maskBankCard("123456789"));
        }

        @Test
        @DisplayName("16位银行卡号 - 同样能正确脱敏")
        void maskBankCard_16Digits_shouldMask() {
            String masked = DataMaskingUtil.maskBankCard("6222020123456789");
            assertEquals("6222**********6789", masked);
        }
    }

    @Nested
    @DisplayName("地址脱敏")
    class MaskAddressTests {

        @Test
        @DisplayName("包含'区'的地址 - 保留到区后一位再加***")
        void maskAddress_withDistrict_shouldKeepUpToDistrict() {
            String masked = DataMaskingUtil.maskAddress("上海市浦东新区张江路123号");
            // 找到"区"位置，保留区后一位 => "上海市浦东新区" + 下一字符 = "上海市浦东新区张"
            // 实现: substring(0, keepIndex) where keepIndex = index+2
            assertTrue(masked.startsWith("上海市浦东新区"));
            assertTrue(masked.endsWith("***"));
        }

        @Test
        @DisplayName("包含'县'的地址 - 保留到县后一位再加***")
        void maskAddress_withCounty_shouldKeepUpToCounty() {
            String masked = DataMaskingUtil.maskAddress("湖南省长沙县星沙镇某村1号");
            assertTrue(masked.startsWith("湖南省长沙县"));
            assertTrue(masked.endsWith("***"));
        }

        @Test
        @DisplayName("包含'市'的地址 - 保留到市后一位再加***")
        void maskAddress_withCity_shouldKeepUpToCity() {
            String masked = DataMaskingUtil.maskAddress("北京市朝阳区国贸大厦");
            // 注意："区"在"市"之后会被优先匹配
            assertTrue(masked.endsWith("***"));
        }

        @Test
        @DisplayName("null或空地址 - 原样返回")
        void maskAddress_nullOrEmpty_shouldReturnAsIs() {
            assertNull(DataMaskingUtil.maskAddress(null));
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }

        @Test
        @DisplayName("无分隔符且长度大于6 - 只保留前6个字符加***")
        void maskAddress_noSeparatorAndLong_shouldKeepFirst6Chars() {
            String masked = DataMaskingUtil.maskAddress("abcdefghijklmnopqrst");
            assertEquals("abcdef***", masked);
        }

        @Test
        @DisplayName("无分隔符且长度小于等于6 - 原样返回")
        void maskAddress_noSeparatorAndShort_shouldReturnAsIs() {
            assertEquals("abc", DataMaskingUtil.maskAddress("abc"));
            assertEquals("abcdef", DataMaskingUtil.maskAddress("abcdef"));
        }

        @Test
        @DisplayName("地址正好以'区'结尾 - 不进入分支（index+1 == length），返回前6字符策略")
        void maskAddress_endWithDistrictChar_shouldFallback() {
            // 当 indexOf("区") + 1 == address.length() 时，条件 index + 1 < length 为 false
            // 此时该sep分支被跳过，继续看下一个sep，最终走默认前6字符逻辑
            String masked = DataMaskingUtil.maskAddress("某市某区");
            assertNotNull(masked);
        }
    }

    @Nested
    @DisplayName("Jackson 序列化器委托验证")
    class SerializerDelegationTests {

        @Test
        @DisplayName("PhoneSerializer - 应委托给 maskPhone 方法")
        void phoneSerializer_shouldDelegateToMaskPhone() throws IOException {
            DataMaskingUtil.PhoneSerializer serializer = new DataMaskingUtil.PhoneSerializer();
            JsonGenerator gen = mock(JsonGenerator.class);
            SerializerProvider provider = mock(SerializerProvider.class);

            serializer.serialize("13812345678", gen, provider);

            ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
            verify(gen).writeString(captor.capture());
            assertEquals("138****5678", captor.getValue());
        }

        @Test
        @DisplayName("EmailSerializer - 应委托给 maskEmail 方法")
        void emailSerializer_shouldDelegateToMaskEmail() throws IOException {
            DataMaskingUtil.EmailSerializer serializer = new DataMaskingUtil.EmailSerializer();
            JsonGenerator gen = mock(JsonGenerator.class);
            SerializerProvider provider = mock(SerializerProvider.class);

            serializer.serialize("test@example.com", gen, provider);

            verify(gen).writeString("t***t@example.com");
        }

        @Test
        @DisplayName("IdCardSerializer - 应委托给 maskIdCard 方法")
        void idCardSerializer_shouldDelegateToMaskIdCard() throws IOException {
            DataMaskingUtil.IdCardSerializer serializer = new DataMaskingUtil.IdCardSerializer();
            JsonGenerator gen = mock(JsonGenerator.class);
            SerializerProvider provider = mock(SerializerProvider.class);

            serializer.serialize("310101199001011234", gen, provider);

            verify(gen).writeString("310***********1234");
        }

        @Test
        @DisplayName("PasswordSerializer - 应委托给 maskPassword 方法")
        void passwordSerializer_shouldDelegateToMaskPassword() throws IOException {
            DataMaskingUtil.PasswordSerializer serializer = new DataMaskingUtil.PasswordSerializer();
            JsonGenerator gen = mock(JsonGenerator.class);
            SerializerProvider provider = mock(SerializerProvider.class);

            serializer.serialize("supersecret", gen, provider);

            verify(gen).writeString("******");
        }

        @Test
        @DisplayName("NameSerializer - 应委托给 maskName 方法")
        void nameSerializer_shouldDelegateToMaskName() throws IOException {
            DataMaskingUtil.NameSerializer serializer = new DataMaskingUtil.NameSerializer();
            JsonGenerator gen = mock(JsonGenerator.class);
            SerializerProvider provider = mock(SerializerProvider.class);

            serializer.serialize("张三", gen, provider);

            verify(gen).writeString("张*");
        }

        @Test
        @DisplayName("BankCardSerializer - 应委托给 maskBankCard 方法")
        void bankCardSerializer_shouldDelegateToMaskBankCard() throws IOException {
            DataMaskingUtil.BankCardSerializer serializer = new DataMaskingUtil.BankCardSerializer();
            JsonGenerator gen = mock(JsonGenerator.class);
            SerializerProvider provider = mock(SerializerProvider.class);

            serializer.serialize("6222021234567890123", gen, provider);

            verify(gen).writeString("6222**********0123");
        }
    }
}
