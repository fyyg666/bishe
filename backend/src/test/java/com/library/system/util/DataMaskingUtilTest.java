package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 数据脱敏工具单元测试。
 *
 * 覆盖动机：DataMaskingUtil 是下游共享的 PII 脱敏工具，被 User 实体的 Jackson
 * 序列化器（PhoneSerializer/EmailSerializer 等）广泛引用，任何边界处理错误都会
 * 直接导致敏感信息泄露或在序列化时抛异常。此前无任何测试覆盖。
 */
@DisplayName("DataMaskingUtil 脱敏工具测试")
class DataMaskingUtilTest extends BaseTest {

    @Nested
    @DisplayName("手机号脱敏 maskPhone")
    class MaskPhone {

        @Test
        void standardMobile_shouldMaskMiddle4Digits() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        void nullInput_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        void shorterThan7_shouldReturnUnchanged() {
            assertEquals("1381234", DataMaskingUtil.maskPhone("1381234"));
            assertEquals("123", DataMaskingUtil.maskPhone("123"));
        }

        @Test
        void exactly7Digits_shouldMaskKeeping3And4() {
            // 边界：长度恰为 7，保留前 3 + 后 4
            assertEquals("138****1234", DataMaskingUtil.maskPhone("1381234"));
        }
    }

    @Nested
    @DisplayName("邮箱脱敏 maskEmail")
    class MaskEmail {

        @Test
        void normalEmail_shouldKeepFirstAndLastOfUsername() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        void singleCharUsername_shouldKeepAsIs() {
            assertEquals("x***@y.com", DataMaskingUtil.maskEmail("x@y.com"));
        }

        @Test
        void nullInput_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        void noAtSign_shouldReturnUnchanged() {
            assertEquals("notanemail", DataMaskingUtil.maskEmail("notanemail"));
        }

        @Test
        void multipleAtSigns_shouldReturnUnchanged() {
            // 多个 @ 视为非法邮箱，原样返回，避免错误截断
            assertEquals("a@b@c.com", DataMaskingUtil.maskEmail("a@b@c.com"));
        }

        @Test
        void emptyUsername_shouldReturnUnchanged() {
            assertEquals("@b.com", DataMaskingUtil.maskEmail("@b.com"));
        }
    }

    @Nested
    @DisplayName("身份证脱敏 maskIdCard")
    class MaskIdCard {

        @Test
        void standard18Digit_shouldMaskMiddle() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        void nullInput_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }

        @Test
        void shorterThan10_shouldReturnUnchanged() {
            assertEquals("123456789", DataMaskingUtil.maskIdCard("123456789"));
        }
    }

    @Nested
    @DisplayName("密码脱敏 maskPassword")
    class MaskPassword {

        @Test
        void anyPassword_shouldReturnFixedMask() {
            assertEquals("******", DataMaskingUtil.maskPassword("anyPassword123!"));
        }

        @Test
        void nullInput_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }

        @Test
        void emptyPassword_shouldReturnFixedMask() {
            assertEquals("******", DataMaskingUtil.maskPassword(""));
        }
    }

    @Nested
    @DisplayName("姓名脱敏 maskName")
    class MaskName {

        @Test
        void twoCharName_shouldKeepFirstAndMaskSecond() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        void longName_shouldKeepFirstAndLast() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
        }

        @Test
        void singleCharName_shouldReturnUnchanged() {
            assertEquals("张", DataMaskingUtil.maskName("张"));
        }

        @Test
        void nullInput_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskName(null));
        }

        @Test
        void emptyName_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskName(""));
        }
    }

    @Nested
    @DisplayName("银行卡号脱敏 maskBankCard")
    class MaskBankCard {

        @Test
        void standard19Digit_shouldMaskMiddle() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        void nullInput_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }

        @Test
        void shorterThan10_shouldReturnUnchanged() {
            assertEquals("123456789", DataMaskingUtil.maskBankCard("123456789"));
        }
    }

    @Nested
    @DisplayName("地址脱敏 maskAddress")
    class MaskAddress {

        @Test
        void nullInput_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskAddress(null));
        }

        @Test
        void emptyInput_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }

        @Test
        void noSeparatorAndShort_shouldReturnUnchanged() {
            assertEquals("abc", DataMaskingUtil.maskAddress("abc"));
        }

        @Test
        void noSeparatorAndLongerThan6_shouldKeepFirst6() {
            assertEquals("abcdef***", DataMaskingUtil.maskAddress("abcdefghij"));
        }

        @Test
        void containsDistrictSeparator_shouldKeepOneCharAfterSeparator() {
            // 区 在 index 6，保留至 index 7（含），即保留“区”之后一位“张”
            assertEquals("上海市浦东新区张***", DataMaskingUtil.maskAddress("上海市浦东新区张江路123号"));
        }

        @Test
        void citySeparatorInMiddle_shouldKeepOneCharAfterCity() {
            // “市”在 index 2 命中，保留至 index 3（含），即“市”之后一位“朝”
            assertEquals("北京市朝***", DataMaskingUtil.maskAddress("北京市朝阳"));
        }
    }
}
