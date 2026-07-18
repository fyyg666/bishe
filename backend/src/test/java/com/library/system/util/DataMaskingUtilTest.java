package com.library.system.util;

import com.fasterxml.jackson.core.JsonGenerator;
import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * DataMaskingUtil 单元测试
 *
 * <p>该工具类负责对手机号、邮箱、身份证、密码、姓名、银行卡、地址等敏感信息进行脱敏，
 * 输出会直接进入 API 响应或日志，是隐私合规的关键路径。任何分支回退（如 null/短输入）
 * 都可能导致敏感信息原样泄漏，因此对每条分支都需要确定性覆盖。</p>
 */
@DisplayName("DataMaskingUtil 数据脱敏单元测试")
class DataMaskingUtilTest extends BaseTest {

    // ==================== maskPhone ====================
    @Nested
    @DisplayName("maskPhone 手机号脱敏")
    class MaskPhoneTests {

        @Test
        @DisplayName("标准11位手机号应保留前3后4中间用****替代")
        void maskPhone_standard11Digits_shouldKeepHeadAndTail() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        @DisplayName("null输入应原样返回null")
        void maskPhone_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        @DisplayName("长度小于7的输入不应被截断应原样返回")
        void maskPhone_shorterThan7_shouldReturnAsIs() {
            assertEquals("12345", DataMaskingUtil.maskPhone("12345"));
        }

        @Test
        @DisplayName("长度刚好7位是边界条件应被脱敏")
        void maskPhone_exactly7_shouldBeMasked() {
            // 长度7: substring(0,3) + "****" + substring(7-4=3) -> 3 + 4 + 4 = 11 chars
            String result = DataMaskingUtil.maskPhone("1234567");
            assertEquals("123****4567", result);
        }

        @Test
        @DisplayName("非数字字符也应按字符位置脱敏不抛异常")
        void maskPhone_nonDigits_shouldMaskByPosition() {
            // length=11, substring(0,3)+"****"+substring(7)="abc"+"****"+"hijk"
            assertEquals("abc****hijk", DataMaskingUtil.maskPhone("abcdefghijk"));
        }
    }

    // ==================== maskEmail ====================
    @Nested
    @DisplayName("maskEmail 邮箱脱敏")
    class MaskEmailTests {

        @Test
        @DisplayName("标准邮箱应保留用户名首尾中间用***替代")
        void maskEmail_standard_shouldMaskUsername() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        @DisplayName("null输入应原样返回null")
        void maskEmail_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        @DisplayName("不含@符号的输入应原样返回")
        void maskEmail_noAtSymbol_shouldReturnAsIs() {
            assertEquals("notanemail", DataMaskingUtil.maskEmail("notanemail"));
        }

        @Test
        @DisplayName("空用户名（@开头）应原样返回避免产生异常脱敏格式")
        void maskEmail_emptyUsername_shouldReturnAsIs() {
            assertEquals("@example.com", DataMaskingUtil.maskEmail("@example.com"));
        }

        @Test
        @DisplayName("单字符用户名应保留并用***填充")
        void maskEmail_singleCharUsername_shouldKeepAndPad() {
            assertEquals("a***@example.com", DataMaskingUtil.maskEmail("a@example.com"));
        }

        @Test
        @DisplayName("两字符用户名应保留首尾字符中间用***填充")
        void maskEmail_twoCharUsername_shouldKeepBoth() {
            assertEquals("a***b@example.com", DataMaskingUtil.maskEmail("ab@example.com"));
        }

        @Test
        @DisplayName("多@符号时split产生超过2段应原样返回避免错误脱敏")
        void maskEmail_multipleAtSigns_shouldReturnAsIs() {
            // "a@b@example.com".split("@") => ["a", "b", "example.com"] => length=3
            String input = "a@b@example.com";
            assertEquals(input, DataMaskingUtil.maskEmail(input));
        }
    }

    // ==================== maskIdCard ====================
    @Nested
    @DisplayName("maskIdCard 身份证脱敏")
    class MaskIdCardTests {

        @Test
        @DisplayName("标准18位身份证应保留前3后4中间用11个*替代")
        void maskIdCard_standard18Chars_shouldKeepHeadAndTail() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        @DisplayName("null输入应原样返回null")
        void maskIdCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }

        @Test
        @DisplayName("长度小于10的输入应原样返回避免信息全暴露")
        void maskIdCard_shorterThan10_shouldReturnAsIs() {
            assertEquals("12345", DataMaskingUtil.maskIdCard("12345"));
        }

        @Test
        @DisplayName("长度刚好10位是边界条件应被脱敏")
        void maskIdCard_exactly10_shouldBeMasked() {
            // 长度10: substring(0,3)="123" + 11个* + substring(6)="7890" => 3 + 11 + 4 = 18
            assertEquals("123***********7890", DataMaskingUtil.maskIdCard("1234567890"));
        }
    }

    // ==================== maskPassword ====================
    @Nested
    @DisplayName("maskPassword 密码脱敏")
    class MaskPasswordTests {

        @Test
        @DisplayName("任何非空密码都应被替换为6个星号不暴露长度信息")
        void maskPassword_anyValue_shouldReturnSixStars() {
            assertEquals("******", DataMaskingUtil.maskPassword("anyPassword123!"));
        }

        @Test
        @DisplayName("空字符串密码也应被替换为6个星号")
        void maskPassword_emptyString_shouldReturnSixStars() {
            assertEquals("******", DataMaskingUtil.maskPassword(""));
        }

        @Test
        @DisplayName("null密码应原样返回null")
        void maskPassword_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }
    }

    // ==================== maskName ====================
    @Nested
    @DisplayName("maskName 姓名脱敏")
    class MaskNameTests {

        @Test
        @DisplayName("null输入应原样返回null")
        void maskName_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskName(null));
        }

        @Test
        @DisplayName("空字符串应原样返回")
        void maskName_empty_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskName(""));
        }

        @Test
        @DisplayName("单字姓名应原样返回不脱敏")
        void maskName_singleChar_shouldReturnAsIs() {
            assertEquals("张", DataMaskingUtil.maskName("张"));
        }

        @Test
        @DisplayName("两字姓名应保留首字末字用*替代")
        void maskName_twoChars_shouldKeepFirstOnly() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("三字及以上姓名应保留首尾字符中间用*替代")
        void maskName_threeOrMoreChars_shouldKeepHeadAndTail() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜"));
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
        }
    }

    // ==================== maskBankCard ====================
    @Nested
    @DisplayName("maskBankCard 银行卡号脱敏")
    class MaskBankCardTests {

        @Test
        @DisplayName("标准19位银行卡号应保留前4后4中间用10个*替代")
        void maskBankCard_standard19Digits_shouldKeepHeadAndTail() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        @DisplayName("null输入应原样返回null")
        void maskBankCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }

        @Test
        @DisplayName("长度小于10的输入应原样返回避免信息全暴露")
        void maskBankCard_shorterThan10_shouldReturnAsIs() {
            assertEquals("12345", DataMaskingUtil.maskBankCard("12345"));
        }

        @Test
        @DisplayName("长度刚好10位是边界条件应被脱敏")
        void maskBankCard_exactly10_shouldBeMasked() {
            // 长度10: substring(0,4)="1234" + 10个* + substring(6)="7890" => 4 + 10 + 4 = 18
            assertEquals("1234**********7890", DataMaskingUtil.maskBankCard("1234567890"));
        }
    }

    // ==================== maskAddress ====================
    @Nested
    @DisplayName("maskAddress 地址脱敏")
    class MaskAddressTests {

        @Test
        @DisplayName("null输入应原样返回null")
        void maskAddress_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskAddress(null));
        }

        @Test
        @DisplayName("空字符串应原样返回")
        void maskAddress_empty_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }

        @Test
        @DisplayName("包含区的地址应保留到区后一位其余用***替代")
        void maskAddress_withDistrict_shouldKeepUpToDistrict() {
            // "上海市浦东新区张江路123号" (length=14)
            // 区位于 index=6, 保留到 index+2=8 => "上海市浦东新区张" + "***"
            assertEquals("上海市浦东新区张***", DataMaskingUtil.maskAddress("上海市浦东新区张江路123号"));
        }

        @Test
        @DisplayName("包含县的地址应保留到县后一位")
        void maskAddress_withCounty_shouldKeepUpToCounty() {
            // "上海市崇明县城桥镇" (length=9)
            // 县位于 index=5, 保留到 index+2=7 => "上海市崇明县城" + "***"
            assertEquals("上海市崇明县城***", DataMaskingUtil.maskAddress("上海市崇明县城桥镇"));
        }

        @Test
        @DisplayName("区/县/市优先级中区优先匹配区在市之前时")
        void maskAddress_withCity_shouldPreferDistrictWhenPresent() {
            // "北京市朝阳区建国路" (length=9)
            // 区位于 index=5 (优先于市 index=2), 保留到 index+2=7 => "北京市朝阳区建" + "***"
            assertEquals("北京市朝阳区建***", DataMaskingUtil.maskAddress("北京市朝阳区建国路"));
        }

        @Test
        @DisplayName("分隔符在字符串末尾时应走兜底分支不截断越界")
        void maskAddress_separatorAtEnd_shouldFallback() {
            // "北京市" - 区/县/市都在末尾 (index+1 == length), 不满足 index+1<length, 走兜底
            // 长度3, 不>6, 原样返回
            assertEquals("北京市", DataMaskingUtil.maskAddress("北京市"));
        }

        @Test
        @DisplayName("无分隔符且长度大于6时应只保留前6位其余用***替代")
        void maskAddress_noSeparatorLongerThan6_shouldKeepFirst6() {
            assertEquals("ABCDEFGHIJ".substring(0, 6) + "***",
                    DataMaskingUtil.maskAddress("ABCDEFGHIJ"));
        }

        @Test
        @DisplayName("无分隔符且长度不超过6时应原样返回")
        void maskAddress_noSeparatorShort_shouldReturnAsIs() {
            assertEquals("ABC", DataMaskingUtil.maskAddress("ABC"));
        }
    }

    // ==================== Jackson 序列化器 ====================
    @Nested
    @DisplayName("Jackson 序列化器委托静态脱敏方法")
    class SerializerTests {

        @Test
        @DisplayName("PhoneSerializer 应将值委托给 maskPhone 写入 generator")
        void phoneSerializer_shouldDelegateToMaskPhone() throws IOException {
            JsonGenerator gen = mock(JsonGenerator.class);
            DataMaskingUtil.PhoneSerializer serializer = new DataMaskingUtil.PhoneSerializer();

            serializer.serialize("13812345678", gen, null);

            ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
            verify(gen).writeString(captor.capture());
            assertEquals("138****5678", captor.getValue());
        }

        @Test
        @DisplayName("EmailSerializer 应将值委托给 maskEmail 写入 generator")
        void emailSerializer_shouldDelegateToMaskEmail() throws IOException {
            JsonGenerator gen = mock(JsonGenerator.class);
            DataMaskingUtil.EmailSerializer serializer = new DataMaskingUtil.EmailSerializer();

            serializer.serialize("test@example.com", gen, null);

            ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
            verify(gen).writeString(captor.capture());
            assertEquals("t***t@example.com", captor.getValue());
        }

        @Test
        @DisplayName("IdCardSerializer 应将值委托给 maskIdCard 写入 generator")
        void idCardSerializer_shouldDelegateToMaskIdCard() throws IOException {
            JsonGenerator gen = mock(JsonGenerator.class);
            DataMaskingUtil.IdCardSerializer serializer = new DataMaskingUtil.IdCardSerializer();

            serializer.serialize("310101199001011234", gen, null);

            ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
            verify(gen).writeString(captor.capture());
            assertEquals("310***********1234", captor.getValue());
        }

        @Test
        @DisplayName("PasswordSerializer 应始终写入6个星号")
        void passwordSerializer_shouldWriteSixStars() throws IOException {
            JsonGenerator gen = mock(JsonGenerator.class);
            DataMaskingUtil.PasswordSerializer serializer = new DataMaskingUtil.PasswordSerializer();

            serializer.serialize("superSecretPwd!", gen, null);

            verify(gen).writeString("******");
        }

        @Test
        @DisplayName("NameSerializer 应将值委托给 maskName 写入 generator")
        void nameSerializer_shouldDelegateToMaskName() throws IOException {
            JsonGenerator gen = mock(JsonGenerator.class);
            DataMaskingUtil.NameSerializer serializer = new DataMaskingUtil.NameSerializer();

            serializer.serialize("张三", gen, null);

            ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
            verify(gen).writeString(captor.capture());
            assertEquals("张*", captor.getValue());
        }

        @Test
        @DisplayName("BankCardSerializer 应将值委托给 maskBankCard 写入 generator")
        void bankCardSerializer_shouldDelegateToMaskBankCard() throws IOException {
            JsonGenerator gen = mock(JsonGenerator.class);
            DataMaskingUtil.BankCardSerializer serializer = new DataMaskingUtil.BankCardSerializer();

            serializer.serialize("6222021234567890123", gen, null);

            ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
            verify(gen).writeString(captor.capture());
            assertEquals("6222**********0123", captor.getValue());
        }
    }

    // ==================== 跨方法回归保护 ====================
    @Test
    @DisplayName("空构造方法应存在以便框架实例化（避免反射调用失败）")
    void privateConstructor_shouldExist() {
        // 反射调用私有构造方法验证其存在性 - 防止后续重构误删
        assertDoesNotThrow(() -> {
            var ctor = DataMaskingUtil.class.getDeclaredConstructor();
            ctor.setAccessible(true);
            ctor.newInstance();
        });
    }
}
