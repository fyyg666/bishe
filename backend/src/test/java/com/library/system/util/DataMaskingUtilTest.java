package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * DataMaskingUtil 单元测试
 * <p>
 * 数据脱敏是安全合规的关键环节，错误的脱敏会导致 PII 泄露或正常数据被破坏。
 * 本测试覆盖各脱敏方法的边界条件与极端输入，确保脱敏行为确定且正确。
 */
@DisplayName("DataMaskingUtil 数据脱敏测试")
class DataMaskingUtilTest extends BaseTest {

    @Nested
    @DisplayName("手机号脱敏 maskPhone")
    class MaskPhoneTest {
        @Test
        void maskPhone_standard11Digits_shouldMaskMiddle4() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        void maskPhone_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        void maskPhone_shorterThan7_shouldReturnOriginal() {
            // 长度不足7位时无法安全脱敏，保持原值
            String shortPhone = "123456";
            assertEquals(shortPhone, DataMaskingUtil.maskPhone(shortPhone));
        }

        @Test
        void maskPhone_exactly7Digits_shouldMask() {
            // 边界：恰好7位，应保留前3+后4
            assertEquals("123****4567", DataMaskingUtil.maskPhone("1234567"));
        }
    }

    @Nested
    @DisplayName("邮箱脱敏 maskEmail")
    class MaskEmailTest {
        @Test
        void maskEmail_normal_shouldMaskUsernameKeepDomain() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        void maskEmail_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        void maskEmail_noAtSign_shouldReturnOriginal() {
            assertEquals("notanemail", DataMaskingUtil.maskEmail("notanemail"));
        }

        @Test
        void maskEmail_singleCharUsername_shouldKeepWithMask() {
            assertEquals("a***@example.com", DataMaskingUtil.maskEmail("a@example.com"));
        }

        @Test
        void maskEmail_emptyUsername_shouldReturnOriginal() {
            // "@example.com" 用户名为空，无法脱敏，保持原值
            assertEquals("@example.com", DataMaskingUtil.maskEmail("@example.com"));
        }
    }

    @Nested
    @DisplayName("身份证脱敏 maskIdCard")
    class MaskIdCardTest {
        @Test
        void maskIdCard_18Digits_shouldMaskMiddle() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        void maskIdCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }

        @Test
        void maskIdCard_shorterThan10_shouldReturnOriginal() {
            assertEquals("12345", DataMaskingUtil.maskIdCard("12345"));
        }
    }

    @Nested
    @DisplayName("密码脱敏 maskPassword")
    class MaskPasswordTest {
        @Test
        void maskPassword_anyValue_shouldReturnFixedMask() {
            assertEquals("******", DataMaskingUtil.maskPassword("superSecret123!"));
        }

        @Test
        void maskPassword_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }

        @Test
        void maskPassword_empty_shouldReturnMask() {
            assertEquals("******", DataMaskingUtil.maskPassword(""));
        }
    }

    @Nested
    @DisplayName("姓名脱敏 maskName")
    class MaskNameTest {
        @Test
        void maskName_twoCharName_shouldKeepFirstMaskSecond() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        void maskName_fourCharName_shouldKeepFirstAndLast() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
        }

        @Test
        void maskName_singleCharName_shouldReturnOriginal() {
            assertEquals("李", DataMaskingUtil.maskName("李"));
        }

        @Test
        void maskName_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskName(null));
        }

        @Test
        void maskName_empty_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskName(""));
        }
    }

    @Nested
    @DisplayName("银行卡脱敏 maskBankCard")
    class MaskBankCardTest {
        @Test
        void maskBankCard_19Digits_shouldMaskMiddle() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        void maskBankCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }

        @Test
        void maskBankCard_shorterThan10_shouldReturnOriginal() {
            assertEquals("123456789", DataMaskingUtil.maskBankCard("123456789"));
        }
    }

    @Nested
    @DisplayName("地址脱敏 maskAddress")
    class MaskAddressTest {
        @Test
        void maskAddress_withDistrict_shouldKeepUpToDistrict() {
            String masked = DataMaskingUtil.maskAddress("上海市浦东新区张江路123号");
            // 应保留到“区”后一位并追加 ***
            assertTrue(masked.startsWith("上海市浦东新区"));
            assertTrue(masked.endsWith("***"));
        }

        @Test
        void maskAddress_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskAddress(null));
        }

        @Test
        void maskAddress_empty_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }

        @Test
        void maskAddress_noSeparatorAndLong_shouldTruncateTo6() {
            String masked = DataMaskingUtil.maskAddress("abcdefghijklmnop");
            assertEquals("abcdef***", masked);
        }

        @Test
        void maskAddress_noSeparatorAndShort_shouldReturnOriginal() {
            String addr = "abc";
            assertEquals(addr, DataMaskingUtil.maskAddress(addr));
        }
    }
}
