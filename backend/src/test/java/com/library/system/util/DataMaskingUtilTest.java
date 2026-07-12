package com.library.system.util;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.library.system.util.DataMaskingUtil.BankCardSerializer;
import com.library.system.util.DataMaskingUtil.EmailSerializer;
import com.library.system.util.DataMaskingUtil.IdCardSerializer;
import com.library.system.util.DataMaskingUtil.NameSerializer;
import com.library.system.util.DataMaskingUtil.PasswordSerializer;
import com.library.system.util.DataMaskingUtil.PhoneSerializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * 数据脱敏工具类单元测试
 * <p>
 * 脱敏逻辑直接决定 PII（手机号/身份证/邮箱/银行卡等）是否泄漏到日志或前端，
 * 属于安全关键路径，但此前无任何直接测试覆盖。本测试锁死各类输入的边界行为，
 * 防止脱敏算法在后续迭代中被意外削弱。
 * </p>
 */
@DisplayName("DataMaskingUtil 脱敏工具测试")
class DataMaskingUtilTest {

    // ============================== maskPhone ==============================
    @Nested
    @DisplayName("手机号脱敏")
    class MaskPhoneTests {

        @Test
        @DisplayName("标准11位手机号保留前3后4")
        void maskPhone_standard11Digits() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        @DisplayName("null原样返回")
        void maskPhone_nullReturnsNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        @DisplayName("短于7位不脱敏原样返回，避免输出无意义片段")
        void maskPhone_shorterThan7ReturnsAsIs() {
            assertEquals("123456", DataMaskingUtil.maskPhone("123456"));
        }

        @Test
        @DisplayName("恰好7位为最短可脱敏长度")
        void maskPhone_exactly7Digits() {
            // 前3 + **** + 后4 -> 3+4+4 = 11 字符（第4位被覆盖）
            assertEquals("123****4567", DataMaskingUtil.maskPhone("1234567"));
        }

        @Test
        @DisplayName("非数字字符串同样按长度规则脱敏")
        void maskPhone_nonDigitFollowsLengthRule() {
            assertEquals("abc****wxyz", DataMaskingUtil.maskPhone("abc12345wxyz"));
        }
    }

    // ============================== maskEmail ==============================
    @Nested
    @DisplayName("邮箱脱敏")
    class MaskEmailTests {

        @Test
        @DisplayName("null原样返回")
        void maskEmail_nullReturnsNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        @DisplayName("不含@符号原样返回")
        void maskEmail_noAtSignReturnsAsIs() {
            assertEquals("noatsign", DataMaskingUtil.maskEmail("noatsign"));
        }

        @Test
        @DisplayName("空用户名(以@开头)原样返回，避免暴露空账号被误判")
        void maskEmail_emptyLocalPartReturnsAsIs() {
            assertEquals("@domain.com", DataMaskingUtil.maskEmail("@domain.com"));
        }

        @Test
        @DisplayName("单字符用户名保留并追加***")
        void maskEmail_singleCharLocal() {
            assertEquals("a***@b.com", DataMaskingUtil.maskEmail("a@b.com"));
        }

        @Test
        @DisplayName("多字符用户名保留首尾中间替换")
        void maskEmail_multiCharLocal() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        @DisplayName("两字符用户名首尾相连")
        void maskEmail_twoCharLocal() {
            assertEquals("a***b@b.com", DataMaskingUtil.maskEmail("ab@b.com"));
        }
    }

    // ============================== maskIdCard ==============================
    @Nested
    @DisplayName("身份证脱敏")
    class MaskIdCardTests {

        @Test
        @DisplayName("null原样返回")
        void maskIdCard_nullReturnsNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }

        @Test
        @DisplayName("短于10位不脱敏原样返回")
        void maskIdCard_shorterThan10ReturnsAsIs() {
            assertEquals("123456789", DataMaskingUtil.maskIdCard("123456789"));
        }

        @Test
        @DisplayName("18位身份证保留前3后4中间11个*")
        void maskIdCard_18Digits() {
            // 18位: 3(前) + 11(*) + 4(后) = 18
            assertEquals("110***********2345", DataMaskingUtil.maskIdCard("110101199003072345"));
        }

        @Test
        @DisplayName("15位老式身份证同样按规则脱敏")
        void maskIdCard_15Digits() {
            // 15位: 3(前) + 11(*) + 4(后) = 18 (输出长度固定, 不足部分由*填充)
            assertEquals("110***********2345", DataMaskingUtil.maskIdCard("110101900312345"));
        }
    }

    // ============================== maskPassword ==============================
    @Nested
    @DisplayName("密码脱敏")
    class MaskPasswordTests {

        @Test
        @DisplayName("null原样返回")
        void maskPassword_nullReturnsNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }

        @Test
        @DisplayName("任意非空密码恒定输出6个*")
        void maskPassword_anyValueReturnsFixedMask() {
            assertEquals("******", DataMaskingUtil.maskPassword("x"));
            assertEquals("******", DataMaskingUtil.maskPassword("super-secret-long-password-123!"));
        }
    }

    // ============================== maskName ==============================
    @Nested
    @DisplayName("姓名脱敏")
    class MaskNameTests {

        @Test
        @DisplayName("null原样返回")
        void maskName_nullReturnsNull() {
            assertNull(DataMaskingUtil.maskName(null));
        }

        @Test
        @DisplayName("空字符串原样返回")
        void maskName_emptyReturnsEmpty() {
            assertEquals("", DataMaskingUtil.maskName(""));
        }

        @Test
        @DisplayName("单字姓名不脱敏")
        void maskName_singleChar() {
            assertEquals("张", DataMaskingUtil.maskName("张"));
        }

        @Test
        @DisplayName("两字姓名保留首字")
        void maskName_twoChars() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("三字及以上姓名保留首尾")
        void maskName_threeOrMoreChars() {
            assertEquals("张*丰", DataMaskingUtil.maskName("张三丰"));
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
        }
    }

    // ============================== maskBankCard ==============================
    @Nested
    @DisplayName("银行卡号脱敏")
    class MaskBankCardTests {

        @Test
        @DisplayName("null原样返回")
        void maskBankCard_nullReturnsNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }

        @Test
        @DisplayName("短于10位不脱敏原样返回")
        void maskBankCard_shorterThan10ReturnsAsIs() {
            assertEquals("123456789", DataMaskingUtil.maskBankCard("123456789"));
        }

        @Test
        @DisplayName("19位卡号保留前4后4中间10个*")
        void maskBankCard_19Digits() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }
    }

    // ============================== maskAddress ==============================
    @Nested
    @DisplayName("地址脱敏")
    class MaskAddressTests {

        @Test
        @DisplayName("null原样返回")
        void maskAddress_nullReturnsNull() {
            assertNull(DataMaskingUtil.maskAddress(null));
        }

        @Test
        @DisplayName("空字符串原样返回")
        void maskAddress_emptyReturnsEmpty() {
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }

        @Test
        @DisplayName("含区分隔符按区截断")
        void maskAddress_withDistrictSeparator() {
            // 实现保留到分隔符后一位: "北京市朝阳区建" + "***"
            assertEquals("北京市朝阳区建***", DataMaskingUtil.maskAddress("北京市朝阳区建国路"));
        }

        @Test
        @DisplayName("分隔符位于末尾时不截断原样返回")
        void maskAddress_separatorAtEndReturnsAsIs() {
            // "上海市": 市 在 index=2, index+1=3 不小于 length(3), 跳过; 长度<=6 原样返回
            assertEquals("上海市", DataMaskingUtil.maskAddress("上海市"));
        }

        @Test
        @DisplayName("无分隔符且长度超过6仅保留前6位")
        void maskAddress_noSeparatorLongTruncatesTo6() {
            assertEquals("abcdef***", DataMaskingUtil.maskAddress("abcdefghij"));
        }

        @Test
        @DisplayName("无分隔符且长度不超过6原样返回")
        void maskAddress_noSeparatorShortReturnsAsIs() {
            assertEquals("abc", DataMaskingUtil.maskAddress("abc"));
        }
    }

    // ============================== Jackson Serializers ==============================
    @Nested
    @DisplayName("Jackson 序列化器委托对应脱敏方法")
    class SerializerTests {

        @Test
        @DisplayName("PhoneSerializer 调用 maskPhone")
        void phoneSerializerDelegates() throws IOException {
            JsonGenerator gen = mock(JsonGenerator.class);
            SerializerProvider provider = mock(SerializerProvider.class);
            new PhoneSerializer().serialize("13812345678", gen, provider);
            ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
            verify(gen).writeString(captor.capture());
            assertEquals("138****5678", captor.getValue());
        }

        @Test
        @DisplayName("EmailSerializer 调用 maskEmail")
        void emailSerializerDelegates() throws IOException {
            JsonGenerator gen = mock(JsonGenerator.class);
            SerializerProvider provider = mock(SerializerProvider.class);
            new EmailSerializer().serialize("test@example.com", gen, provider);
            ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
            verify(gen).writeString(captor.capture());
            assertEquals("t***t@example.com", captor.getValue());
        }

        @Test
        @DisplayName("IdCardSerializer 调用 maskIdCard")
        void idCardSerializerDelegates() throws IOException {
            JsonGenerator gen = mock(JsonGenerator.class);
            SerializerProvider provider = mock(SerializerProvider.class);
            new IdCardSerializer().serialize("110101199003072345", gen, provider);
            ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
            verify(gen).writeString(captor.capture());
            assertEquals("110***********2345", captor.getValue());
        }

        @Test
        @DisplayName("PasswordSerializer 恒定输出 ******")
        void passwordSerializerDelegates() throws IOException {
            JsonGenerator gen = mock(JsonGenerator.class);
            SerializerProvider provider = mock(SerializerProvider.class);
            new PasswordSerializer().serialize("any-secret", gen, provider);
            ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
            verify(gen).writeString(captor.capture());
            assertEquals("******", captor.getValue());
        }

        @Test
        @DisplayName("NameSerializer 调用 maskName")
        void nameSerializerDelegates() throws IOException {
            JsonGenerator gen = mock(JsonGenerator.class);
            SerializerProvider provider = mock(SerializerProvider.class);
            new NameSerializer().serialize("张三丰", gen, provider);
            ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
            verify(gen).writeString(captor.capture());
            assertEquals("张*丰", captor.getValue());
        }

        @Test
        @DisplayName("BankCardSerializer 调用 maskBankCard")
        void bankCardSerializerDelegates() throws IOException {
            JsonGenerator gen = mock(JsonGenerator.class);
            SerializerProvider provider = mock(SerializerProvider.class);
            new BankCardSerializer().serialize("6222021234567890123", gen, provider);
            ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
            verify(gen).writeString(captor.capture());
            assertEquals("6222**********0123", captor.getValue());
        }
    }
}
