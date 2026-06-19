package com.library.system.util;

import com.library.system.base.BaseTest;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.SerializerProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

/**
 * DataMaskingUtil 单元测试
 * <p>
 * 该工具类被 {@link com.library.system.entity.User} 实体的 Jackson 序列化器引用，
 * 直接影响所有返回用户信息的接口的 PII 脱敏行为，属于下游使用广泛的核心工具。
 * 重点覆盖边界条件与极端输入，防止脱敏失效导致敏感信息泄露。
 * </p>
 */
@DisplayName("DataMaskingUtil 单元测试")
class DataMaskingUtilTest extends BaseTest {

    @Nested
    @DisplayName("maskPhone 手机号脱敏")
    class MaskPhoneTests {

        @Test
        @DisplayName("标准11位手机号应保留前3后4，中间用****替代")
        void maskPhone_standard11Digits() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        @DisplayName("null输入应原样返回")
        void maskPhone_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        @DisplayName("长度不足7位应原样返回，避免截断异常")
        void maskPhone_shortInput_shouldReturnAsIs() {
            assertEquals("12345", DataMaskingUtil.maskPhone("12345"));
            assertEquals("123456", DataMaskingUtil.maskPhone("123456"));
        }

        @Test
        @DisplayName("恰好7位应执行脱敏（边界值）")
        void maskPhone_exactly7Digits_shouldMask() {
            // 前3位 + 固定4个* + 后4位
            String result = DataMaskingUtil.maskPhone("1234567");
            assertEquals("123****4567", result);
        }

        @Test
        @DisplayName("带国际区号前缀的手机号也应正常脱敏")
        void maskPhone_withCountryCode() {
            String result = DataMaskingUtil.maskPhone("+8613812345678");
            // 前3位为"+86"，固定4个*，后4位为"5678"
            assertEquals("+86****5678", result);
        }
    }

    @Nested
    @DisplayName("maskEmail 邮箱脱敏")
    class MaskEmailTests {

        @Test
        @DisplayName("标准邮箱应保留用户名首尾字符")
        void maskEmail_standard() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        @DisplayName("null输入应原样返回")
        void maskEmail_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        @DisplayName("不含@的字符串应原样返回")
        void maskEmail_noAtSign_shouldReturnAsIs() {
            assertEquals("notanemail", DataMaskingUtil.maskEmail("notanemail"));
        }

        @Test
        @DisplayName("用户名为空（@开头）应原样返回")
        void maskEmail_emptyUsername_shouldReturnAsIs() {
            assertEquals("@example.com", DataMaskingUtil.maskEmail("@example.com"));
        }

        @Test
        @DisplayName("单字符用户名应保留并追加***")
        void maskEmail_singleCharUsername() {
            assertEquals("a***@example.com", DataMaskingUtil.maskEmail("a@example.com"));
        }

        @Test
        @DisplayName("两字符用户名应保留首尾（相同字符）")
        void maskEmail_twoCharUsername() {
            assertEquals("a***b@example.com", DataMaskingUtil.maskEmail("ab@example.com"));
        }

        @Test
        @DisplayName("多个@符号的异常输入应原样返回")
        void maskEmail_multipleAtSigns_shouldReturnAsIs() {
            // split("@") 会产生多于2段的数组，触发 parts.length != 2 分支
            assertEquals("a@b@example.com", DataMaskingUtil.maskEmail("a@b@example.com"));
        }
    }

    @Nested
    @DisplayName("maskIdCard 身份证号脱敏")
    class MaskIdCardTests {

        @Test
        @DisplayName("标准18位身份证应保留前3后4")
        void maskIdCard_standard18() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        @DisplayName("null输入应原样返回")
        void maskIdCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }

        @Test
        @DisplayName("长度不足10位应原样返回")
        void maskIdCard_shortInput_shouldReturnAsIs() {
            assertEquals("12345", DataMaskingUtil.maskIdCard("12345"));
        }

        @Test
        @DisplayName("恰好10位应执行脱敏（边界值）")
        void maskIdCard_exactly10Chars_shouldMask() {
            String result = DataMaskingUtil.maskIdCard("1234567890");
            // 前3位 + 固定11个* + 后4位
            assertEquals("123***********7890", result);
        }
    }

    @Nested
    @DisplayName("maskPassword 密码脱敏")
    class MaskPasswordTests {

        @Test
        @DisplayName("任意非空密码应统一返回******")
        void maskPassword_anyInput_shouldReturnFixedMask() {
            assertEquals("******", DataMaskingUtil.maskPassword("anyPassword123!"));
            assertEquals("******", DataMaskingUtil.maskPassword(""));
            assertEquals("******", DataMaskingUtil.maskPassword("a"));
        }

        @Test
        @DisplayName("null密码应返回null")
        void maskPassword_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }
    }

    @Nested
    @DisplayName("maskName 姓名脱敏")
    class MaskNameTests {

        @Test
        @DisplayName("两字姓名应保留首字")
        void maskName_twoChars() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("三字及以上姓名应保留首尾")
        void maskName_threeOrMoreChars() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
            assertEquals("李*四", DataMaskingUtil.maskName("李子四"));
        }

        @Test
        @DisplayName("单字姓名应原样返回")
        void maskName_singleChar_shouldReturnAsIs() {
            assertEquals("张", DataMaskingUtil.maskName("张"));
        }

        @Test
        @DisplayName("null或空字符串应原样返回")
        void maskName_nullOrEmpty_shouldReturnAsIs() {
            assertNull(DataMaskingUtil.maskName(null));
            assertEquals("", DataMaskingUtil.maskName(""));
        }
    }

    @Nested
    @DisplayName("maskBankCard 银行卡号脱敏")
    class MaskBankCardTests {

        @Test
        @DisplayName("标准19位银行卡应保留前4后4")
        void maskBankCard_standard19() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        @DisplayName("null输入应原样返回")
        void maskBankCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }

        @Test
        @DisplayName("长度不足10位应原样返回")
        void maskBankCard_shortInput_shouldReturnAsIs() {
            assertEquals("12345", DataMaskingUtil.maskBankCard("12345"));
        }

        @Test
        @DisplayName("恰好10位应执行脱敏（边界值）")
        void maskBankCard_exactly10Chars_shouldMask() {
            String result = DataMaskingUtil.maskBankCard("1234567890");
            // 前4位 + 固定10个* + 后4位
            assertEquals("1234**********7890", result);
        }
    }

    @Nested
    @DisplayName("maskAddress 地址脱敏")
    class MaskAddressTests {

        @Test
        @DisplayName("含区的地址应保留到区后再一位")
        void maskAddress_withDistrict() {
            String result = DataMaskingUtil.maskAddress("上海市浦东新区张江路123号");
            // "区"位于index 6，保留到 index+2=8，即"上海市浦东新区张"
            assertEquals("上海市浦东新区张***", result);
        }

        @Test
        @DisplayName("含县的地址应保留到县后再一位")
        void maskAddress_withCounty() {
            String result = DataMaskingUtil.maskAddress("江苏省苏州市吴县某镇某村");
            // "县"位于index 7，保留到 index+2=9，即"江苏省苏州市吴县某"
            assertEquals("江苏省苏州市吴县某***", result);
        }

        @Test
        @DisplayName("含市的地址应保留到市后再一位")
        void maskAddress_withCity() {
            String result = DataMaskingUtil.maskAddress("上海市某街道100号");
            // "市"位于index 2，保留到 index+2=4，即"上海市某"
            assertEquals("上海市某***", result);
        }

        @Test
        @DisplayName("null或空地址应原样返回")
        void maskAddress_nullOrEmpty_shouldReturnAsIs() {
            assertNull(DataMaskingUtil.maskAddress(null));
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }

        @Test
        @DisplayName("无分隔符且长度大于6应只保留前6位")
        void maskAddress_noSeparator_longInput() {
            String result = DataMaskingUtil.maskAddress("ABCDEFGHijklmnop");
            assertEquals("ABCDEF***", result);
        }

        @Test
        @DisplayName("无分隔符且长度不超过6应原样返回")
        void maskAddress_noSeparator_shortInput() {
            assertEquals("ABC", DataMaskingUtil.maskAddress("ABC"));
        }

        @Test
        @DisplayName("分隔符位于末尾时不应越界")
        void maskAddress_separatorAtEnd() {
            // "上海市" 中"市"在末尾，index+1 == length，应跳过该分隔符
            String result = DataMaskingUtil.maskAddress("上海市");
            // 没有可用分隔符（条件 index+1 < length 不满足），走 fallback
            assertEquals("上海市", result);
        }
    }

    @Nested
    @DisplayName("Jackson 序列化器")
    class SerializerTests {

        @Test
        @DisplayName("PhoneSerializer 应调用 maskPhone")
        void phoneSerializer_shouldMask() throws IOException {
            JsonGenerator gen = Mockito.mock(JsonGenerator.class);
            SerializerProvider provider = Mockito.mock(SerializerProvider.class);
            new DataMaskingUtil.PhoneSerializer().serialize("13812345678", gen, provider);
            Mockito.verify(gen).writeString("138****5678");
        }

        @Test
        @DisplayName("EmailSerializer 应调用 maskEmail")
        void emailSerializer_shouldMask() throws IOException {
            JsonGenerator gen = Mockito.mock(JsonGenerator.class);
            SerializerProvider provider = Mockito.mock(SerializerProvider.class);
            new DataMaskingUtil.EmailSerializer().serialize("test@example.com", gen, provider);
            Mockito.verify(gen).writeString("t***t@example.com");
        }

        @Test
        @DisplayName("IdCardSerializer 应调用 maskIdCard")
        void idCardSerializer_shouldMask() throws IOException {
            JsonGenerator gen = Mockito.mock(JsonGenerator.class);
            SerializerProvider provider = Mockito.mock(SerializerProvider.class);
            new DataMaskingUtil.IdCardSerializer().serialize("310101199001011234", gen, provider);
            Mockito.verify(gen).writeString("310***********1234");
        }

        @Test
        @DisplayName("PasswordSerializer 应统一输出 ******")
        void passwordSerializer_shouldMask() throws IOException {
            JsonGenerator gen = Mockito.mock(JsonGenerator.class);
            SerializerProvider provider = Mockito.mock(SerializerProvider.class);
            new DataMaskingUtil.PasswordSerializer().serialize("secretPwd", gen, provider);
            Mockito.verify(gen).writeString("******");
        }

        @Test
        @DisplayName("NameSerializer 应调用 maskName")
        void nameSerializer_shouldMask() throws IOException {
            JsonGenerator gen = Mockito.mock(JsonGenerator.class);
            SerializerProvider provider = Mockito.mock(SerializerProvider.class);
            new DataMaskingUtil.NameSerializer().serialize("张三", gen, provider);
            Mockito.verify(gen).writeString("张*");
        }

        @Test
        @DisplayName("BankCardSerializer 应调用 maskBankCard")
        void bankCardSerializer_shouldMask() throws IOException {
            JsonGenerator gen = Mockito.mock(JsonGenerator.class);
            SerializerProvider provider = Mockito.mock(SerializerProvider.class);
            new DataMaskingUtil.BankCardSerializer().serialize("6222021234567890123", gen, provider);
            Mockito.verify(gen).writeString("6222**********0123");
        }
    }
}
