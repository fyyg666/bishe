package com.library.system.util;

import com.library.system.base.BaseTest;
import com.library.system.util.DataMaskingUtil.BankCardSerializer;
import com.library.system.util.DataMaskingUtil.EmailSerializer;
import com.library.system.util.DataMaskingUtil.IdCardSerializer;
import com.library.system.util.DataMaskingUtil.NameSerializer;
import com.library.system.util.DataMaskingUtil.PasswordSerializer;
import com.library.system.util.DataMaskingUtil.PhoneSerializer;
import com.fasterxml.jackson.core.JsonGenerator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 数据脱敏工具类单元测试
 * <p>
 * 脱敏逻辑直接决定敏感个人信息（手机号/邮箱/身份证/银行卡/姓名/地址）的对外暴露面，
 * 一旦回归将造成隐私泄露或合规风险。该工具被 {@link com.library.system.entity.User}
 * 的 JSON 序列化器广泛引用，属于下游使用广泛的核心工具。
 * </p>
 */
@DisplayName("DataMaskingUtil 数据脱敏测试")
class DataMaskingUtilTest extends BaseTest {

    @Nested
    @DisplayName("手机号脱敏 maskPhone")
    class MaskPhoneTest {
        @Test
        void shouldMaskStandardMobile() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        void shouldMaskLongerPhoneKeepingHead3Tail4() {
            // 长度 13：前 3 + **** + 后 4（substring(9)="7899"）
            assertEquals("138****7899", DataMaskingUtil.maskPhone("1381234567899"));
            // 长度 12：前 3 + **** + 后 4（substring(8)="6789"）
            assertEquals("138****6789", DataMaskingUtil.maskPhone("138123456789"));
        }

        @Test
        void shouldReturnAsIsWhenLengthLessThan7() {
            // 边界：长度 6 不脱敏，避免截断出无意义结果
            assertEquals("123456", DataMaskingUtil.maskPhone("123456"));
        }

        @Test
        void shouldReturnAsIsWhenExactly7() {
            // 长度 7 触发脱敏：前 3 + **** + 后 4（中间会重叠，但仍按规则计算）
            assertEquals("123****4567", DataMaskingUtil.maskPhone("1234567"));
        }

        @Test
        void shouldReturnNullWhenNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }
    }

    @Nested
    @DisplayName("邮箱脱敏 maskEmail")
    class MaskEmailTest {
        @Test
        void shouldMaskMultiCharUsernameKeepingFirstAndLast() {
            // "test" -> 首字符 t + *** + 尾字符 t
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        void shouldMaskTwoCharUsername() {
            assertEquals("a***b@domain.com", DataMaskingUtil.maskEmail("ab@domain.com"));
        }

        @Test
        void shouldKeepSingleCharUsernameWithMaskSuffix() {
            assertEquals("a***@domain.com", DataMaskingUtil.maskEmail("a@domain.com"));
        }

        @Test
        void shouldReturnAsIsWhenNoAtSign() {
            assertEquals("notanemail", DataMaskingUtil.maskEmail("notanemail"));
        }

        @Test
        void shouldReturnAsIsWhenEmptyUsername() {
            // "@domain.com" split 后 username 为空，应原样返回
            assertEquals("@domain.com", DataMaskingUtil.maskEmail("@domain.com"));
        }

        @Test
        void shouldReturnNullWhenNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }
    }

    @Nested
    @DisplayName("身份证脱敏 maskIdCard")
    class MaskIdCardTest {
        @Test
        void shouldMaskStandard18DigitIdCard() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        void shouldReturnAsIsWhenLengthLessThan10() {
            assertEquals("123456789", DataMaskingUtil.maskIdCard("123456789"));
        }

        @Test
        void shouldMaskWhenExactly10() {
            // 长度 10：前 3 + *********** + 后 4（substring(6)="7890"），输出长度 18
            assertEquals("123***********7890", DataMaskingUtil.maskIdCard("1234567890"));
        }

        @Test
        void shouldReturnNullWhenNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }
    }

    @Nested
    @DisplayName("密码脱敏 maskPassword")
    class MaskPasswordTest {
        @Test
        void shouldAlwaysReturnFixedMask() {
            assertEquals("******", DataMaskingUtil.maskPassword("anyPassword123!"));
            assertEquals("******", DataMaskingUtil.maskPassword("a"));
            assertEquals("******", DataMaskingUtil.maskPassword(""));
        }

        @Test
        void shouldReturnNullWhenNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }
    }

    @Nested
    @DisplayName("姓名脱敏 maskName")
    class MaskNameTest {
        @Test
        void shouldMaskTwoCharNameKeepingFirst() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        void shouldMaskFourCharNameKeepingFirstAndLast() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
        }

        @Test
        void shouldReturnAsIsWhenSingleChar() {
            assertEquals("李", DataMaskingUtil.maskName("李"));
        }

        @Test
        void shouldReturnEmptyWhenEmpty() {
            assertEquals("", DataMaskingUtil.maskName(""));
        }

        @Test
        void shouldReturnNullWhenNull() {
            assertNull(DataMaskingUtil.maskName(null));
        }

        @Test
        void shouldMaskThreeCharNameKeepingFirstAndLast() {
            assertEquals("张*三", DataMaskingUtil.maskName("张小三"));
        }
    }

    @Nested
    @DisplayName("银行卡脱敏 maskBankCard")
    class MaskBankCardTest {
        @Test
        void shouldMaskStandard19DigitCard() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        void shouldReturnAsIsWhenLengthLessThan10() {
            assertEquals("622202", DataMaskingUtil.maskBankCard("622202"));
        }

        @Test
        void shouldReturnNullWhenNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }
    }

    @Nested
    @DisplayName("地址脱敏 maskAddress")
    class MaskAddressTest {
        @Test
        void shouldTruncateAtDistrictSeparator() {
            // "区" 在 index 6，保留到 index+2=8（即 "区" + 后 1 字符 "张"）
            assertEquals("上海市浦东新区张***", DataMaskingUtil.maskAddress("上海市浦东新区张江路123号"));
        }

        @Test
        void shouldTruncateAtCountySeparator() {
            // "县" 在 index 2，保留到 index+2=4（即 "县" + 后 1 字符 "某"）
            assertEquals("某某县某***", DataMaskingUtil.maskAddress("某某县某镇某村某组"));
        }

        @Test
        void shouldTruncateAtCitySeparator() {
            // 无区/县，"市" 在 index 2，保留到 index+2=4（即 "市" + 后 1 字符 "某"）
            assertEquals("某某市某***", DataMaskingUtil.maskAddress("某某市某街道某某号"));
        }

        @Test
        void shouldKeepFirstSixCharsWhenNoSeparatorAndLongerThan6() {
            assertEquals("abcdef***", DataMaskingUtil.maskAddress("abcdefghijklmn"));
        }

        @Test
        void shouldReturnAsIsWhenShortAndNoSeparator() {
            assertEquals("abc", DataMaskingUtil.maskAddress("abc"));
        }

        @Test
        void shouldReturnNullWhenNull() {
            assertNull(DataMaskingUtil.maskAddress(null));
        }

        @Test
        void shouldReturnEmptyWhenEmpty() {
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }
    }

    @Nested
    @DisplayName("Jackson 序列化器委托脱敏方法")
    class SerializerTest {
        @Test
        void phoneSerializerShouldDelegateToMaskPhone() throws IOException {
            JsonGenerator gen = Mockito.mock(JsonGenerator.class);
            new PhoneSerializer().serialize("13812345678", gen, null);
            Mockito.verify(gen).writeString("138****5678");
        }

        @Test
        void emailSerializerShouldDelegateToMaskEmail() throws IOException {
            JsonGenerator gen = Mockito.mock(JsonGenerator.class);
            new EmailSerializer().serialize("ab@domain.com", gen, null);
            Mockito.verify(gen).writeString("a***b@domain.com");
        }

        @Test
        void idCardSerializerShouldDelegateToMaskIdCard() throws IOException {
            JsonGenerator gen = Mockito.mock(JsonGenerator.class);
            new IdCardSerializer().serialize("310101199001011234", gen, null);
            Mockito.verify(gen).writeString("310***********1234");
        }

        @Test
        void passwordSerializerShouldDelegateToMaskPassword() throws IOException {
            JsonGenerator gen = Mockito.mock(JsonGenerator.class);
            new PasswordSerializer().serialize("secret", gen, null);
            Mockito.verify(gen).writeString("******");
        }

        @Test
        void nameSerializerShouldDelegateToMaskName() throws IOException {
            JsonGenerator gen = Mockito.mock(JsonGenerator.class);
            new NameSerializer().serialize("张三", gen, null);
            Mockito.verify(gen).writeString("张*");
        }

        @Test
        void bankCardSerializerShouldDelegateToMaskBankCard() throws IOException {
            JsonGenerator gen = Mockito.mock(JsonGenerator.class);
            new BankCardSerializer().serialize("6222021234567890123", gen, null);
            Mockito.verify(gen).writeString("6222**********0123");
        }
    }
}
