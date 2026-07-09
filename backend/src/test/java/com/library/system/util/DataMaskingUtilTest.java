package com.library.system.util;

import com.fasterxml.jackson.core.JsonGenerator;
import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * DataMaskingUtil 单元测试
 * <p>
 * 该工具类为 {@link com.library.system.entity.User} 等 PII 字段提供 Jackson 序列化脱敏，
 * 下游被广泛依赖。回归风险：脱敏失效会直接导致手机号/邮箱/身份证等敏感信息明文泄露。
 * 本测试覆盖正常值、null 与各类边界长度，固定断言实际产出。
 * </p>
 */
@DisplayName("DataMaskingUtil 数据脱敏工具测试")
class DataMaskingUtilTest extends BaseTest {

    @Nested
    @DisplayName("手机号脱敏")
    class MaskPhoneTests {
        @Test
        void maskPhone_normal11Digits_shouldMaskMiddle() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        void maskPhone_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        void maskPhone_shorterThan7_shouldReturnAsIs() {
            assertEquals("12345", DataMaskingUtil.maskPhone("12345"));
        }

        @Test
        void maskPhone_boundaryExactly7_shouldMask() {
            // 边界：长度恰为阈值 7，应进入脱敏分支
            assertEquals("123****4567", DataMaskingUtil.maskPhone("1234567"));
        }
    }

    @Nested
    @DisplayName("邮箱脱敏")
    class MaskEmailTests {
        @Test
        void maskEmail_normal_shouldMaskUsername() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        void maskEmail_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        void maskEmail_noAtSign_shouldReturnAsIs() {
            assertEquals("noatsign", DataMaskingUtil.maskEmail("noatsign"));
        }

        @Test
        void maskEmail_singleCharUsername_shouldKeepAndMask() {
            assertEquals("a***@b.com", DataMaskingUtil.maskEmail("a@b.com"));
        }

        @Test
        void maskEmail_emptyUsername_shouldReturnAsIs() {
            // 前导 @：split 得到空用户名，应原样返回避免产出 "@domain" 这类无效脱敏
            assertEquals("@b.com", DataMaskingUtil.maskEmail("@b.com"));
        }
    }

    @Nested
    @DisplayName("身份证脱敏")
    class MaskIdCardTests {
        @Test
        void maskIdCard_normal18Chars_shouldMaskMiddle() {
            assertEquals("310***********11234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        void maskIdCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }

        @Test
        void maskIdCard_shorterThan10_shouldReturnAsIs() {
            assertEquals("123456789", DataMaskingUtil.maskIdCard("123456789"));
        }
    }

    @Nested
    @DisplayName("密码脱敏")
    class MaskPasswordTests {
        @Test
        void maskPassword_anyValue_shouldReturnFixedMask() {
            assertEquals("******", DataMaskingUtil.maskPassword("anypassword"));
        }

        @Test
        void maskPassword_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }
    }

    @Nested
    @DisplayName("姓名脱敏")
    class MaskNameTests {
        @Test
        void maskName_twoChars_shouldMaskLast() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        void maskName_moreThanTwo_shouldKeepFirstAndLast() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
        }

        @Test
        void maskName_singleChar_shouldReturnAsIs() {
            assertEquals("张", DataMaskingUtil.maskName("张"));
        }

        @Test
        void maskName_nullOrEmpty_shouldReturnAsIs() {
            assertNull(DataMaskingUtil.maskName(null));
            assertEquals("", DataMaskingUtil.maskName(""));
        }
    }

    @Nested
    @DisplayName("银行卡号脱敏")
    class MaskBankCardTests {
        @Test
        void maskBankCard_normal_shouldMaskMiddle() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        void maskBankCard_shorterThan10_shouldReturnAsIs() {
            assertEquals("123456789", DataMaskingUtil.maskBankCard("123456789"));
        }
    }

    @Nested
    @DisplayName("地址脱敏")
    class MaskAddressTests {
        @Test
        void maskAddress_withDistrictSeparator_shouldTruncateAfterSeparator() {
            // 分隔符"区"位于 index 3，保留至 index+2，之后用 *** 替代
            assertEquals("abc区d***", DataMaskingUtil.maskAddress("abc区defgh"));
        }

        @Test
        void maskAddress_noSeparatorLongerThan6_shouldKeepFirst6() {
            assertEquals("abcdef***", DataMaskingUtil.maskAddress("abcdefghij"));
        }

        @Test
        void maskAddress_noSeparatorShort_shouldReturnAsIs() {
            assertEquals("短", DataMaskingUtil.maskAddress("短"));
        }

        @Test
        void maskAddress_nullOrEmpty_shouldReturnAsIs() {
            assertNull(DataMaskingUtil.maskAddress(null));
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }
    }

    @Nested
    @DisplayName("Jackson 序列化器")
    class SerializerTests {
        @Test
        void phoneSerializer_shouldWriteMaskedPhone() throws Exception {
            JsonGenerator gen = mock(JsonGenerator.class);
            new DataMaskingUtil.PhoneSerializer().serialize("13812345678", gen, null);
            verify(gen).writeString("138****5678");
        }

        @Test
        void emailSerializer_shouldWriteMaskedEmail() throws Exception {
            JsonGenerator gen = mock(JsonGenerator.class);
            new DataMaskingUtil.EmailSerializer().serialize("test@example.com", gen, null);
            verify(gen).writeString("t***t@example.com");
        }
    }
}
