package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * DataMaskingUtil 单元测试
 * <p>
 * 数据脱敏工具被 {@link com.library.system.entity.User} 等 JSON 序列化器广泛使用，
 * 一旦脱敏规则回归（如泄露完整手机号/身份证），会直接造成敏感信息外泄。
 * 本测试覆盖每种脱敏方法的正常值、null、以及边界长度。
 * </p>
 */
@DisplayName("DataMaskingUtil 数据脱敏工具测试")
class DataMaskingUtilTest extends BaseTest {

    @Nested
    @DisplayName("手机号脱敏 maskPhone")
    class MaskPhoneTests {

        @Test
        @DisplayName("标准11位手机号 - 中间4位脱敏")
        void maskPhone_standard11Digits_shouldMaskMiddle() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        @DisplayName("null - 原样返回")
        void maskPhone_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        @DisplayName("长度小于7 - 不脱敏原样返回（防止截断越界）")
        void maskPhone_tooShort_shouldReturnAsIs() {
            assertEquals("123456", DataMaskingUtil.maskPhone("123456"));
        }

        @Test
        @DisplayName("恰好7位 - 达到脱敏阈值")
        void maskPhone_exactly7Chars_shouldMask() {
            String masked = DataMaskingUtil.maskPhone("1234567");
            assertEquals("123***4567", masked);
        }
    }

    @Nested
    @DisplayName("邮箱脱敏 maskEmail")
    class MaskEmailTests {

        @Test
        @DisplayName("标准邮箱 - 用户名首尾保留中间脱敏")
        void maskEmail_standard_shouldMaskUsername() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        @DisplayName("null - 原样返回")
        void maskEmail_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        @DisplayName("不含@ - 原样返回")
        void maskEmail_noAtSign_shouldReturnAsIs() {
            assertEquals("notanemail", DataMaskingUtil.maskEmail("notanemail"));
        }

        @Test
        @DisplayName("用户名为单字符 - 保留并追加***")
        void maskEmail_singleCharUsername_shouldKeepAndAppendStars() {
            assertEquals("a***@example.com", DataMaskingUtil.maskEmail("a@example.com"));
        }

        @Test
        @DisplayName("空用户名（@开头）- 原样返回")
        void maskEmail_emptyUsername_shouldReturnAsIs() {
            assertEquals("@example.com", DataMaskingUtil.maskEmail("@example.com"));
        }
    }

    @Nested
    @DisplayName("身份证脱敏 maskIdCard")
    class MaskIdCardTests {

        @Test
        @DisplayName("18位身份证 - 中间11位脱敏")
        void maskIdCard_standard18_shouldMaskMiddle() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        @DisplayName("null - 原样返回")
        void maskIdCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }

        @Test
        @DisplayName("长度小于10 - 不脱敏原样返回")
        void maskIdCard_tooShort_shouldReturnAsIs() {
            assertEquals("123456789", DataMaskingUtil.maskIdCard("123456789"));
        }

        @Test
        @DisplayName("恰好10位 - 达到脱敏阈值")
        void maskIdCard_exactly10Chars_shouldMask() {
            String masked = DataMaskingUtil.maskIdCard("1234567890");
            assertEquals("123***********7890", masked);
        }
    }

    @Nested
    @DisplayName("密码脱敏 maskPassword")
    class MaskPasswordTests {

        @Test
        @DisplayName("任意密码 - 固定返回6个星号")
        void maskPassword_anyValue_shouldReturnFixedStars() {
            assertEquals("******", DataMaskingUtil.maskPassword("anyPassword123!"));
        }

        @Test
        @DisplayName("null - 原样返回")
        void maskPassword_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }

        @Test
        @DisplayName("空密码 - 仍返回6个星号")
        void maskPassword_empty_shouldReturnStars() {
            assertEquals("******", DataMaskingUtil.maskPassword(""));
        }
    }

    @Nested
    @DisplayName("姓名脱敏 maskName")
    class MaskNameTests {

        @Test
        @DisplayName("两字姓名 - 保留首字")
        void maskName_twoChars_shouldKeepFirst() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("三字以上姓名 - 保留首尾")
        void maskName_moreThanTwoChars_shouldKeepFirstAndLast() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
        }

        @Test
        @DisplayName("单字姓名 - 原样返回")
        void maskName_singleChar_shouldReturnAsIs() {
            assertEquals("李", DataMaskingUtil.maskName("李"));
        }

        @Test
        @DisplayName("null - 原样返回")
        void maskName_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskName(null));
        }

        @Test
        @DisplayName("空字符串 - 原样返回")
        void maskName_empty_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskName(""));
        }
    }

    @Nested
    @DisplayName("银行卡号脱敏 maskBankCard")
    class MaskBankCardTests {

        @Test
        @DisplayName("19位银行卡 - 前4后4保留")
        void maskBankCard_standard_shouldMaskMiddle() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        @DisplayName("null - 原样返回")
        void maskBankCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }

        @Test
        @DisplayName("长度小于10 - 不脱敏原样返回")
        void maskBankCard_tooShort_shouldReturnAsIs() {
            assertEquals("123456789", DataMaskingUtil.maskBankCard("123456789"));
        }
    }

    @Nested
    @DisplayName("地址脱敏 maskAddress")
    class MaskAddressTests {

        @Test
        @DisplayName("含'区'的地址 - 保留到区后一位")
        void maskAddress_withDistrict_shouldTruncateAfterDistrict() {
            // "区"位于index 6，keepIndex=8，保留"上海市浦东新区张"
            String masked = DataMaskingUtil.maskAddress("上海市浦东新区张江路123号");
            assertEquals("上海市浦东新区张***", masked);
        }

        @Test
        @DisplayName("含'县'的地址 - 保留到县后一位")
        void maskAddress_withCounty_shouldTruncateAfterCounty() {
            // "县"位于index 8，keepIndex=10，保留"河北省廊坊市三河县某"
            String masked = DataMaskingUtil.maskAddress("河北省廊坊市三河县某镇某村");
            assertEquals("河北省廊坊市三河县某***", masked);
        }

        @Test
        @DisplayName("含'市'但无区/县 - 保留到市后一位")
        void maskAddress_withCityOnly_shouldTruncateAfterCity() {
            // 无区/县，"市"位于index 2，keepIndex=4
            String masked = DataMaskingUtil.maskAddress("上海市浦东路100号");
            assertEquals("上海市浦***", masked);
        }

        @Test
        @DisplayName("null - 原样返回")
        void maskAddress_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskAddress(null));
        }

        @Test
        @DisplayName("空字符串 - 原样返回")
        void maskAddress_empty_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }

        @Test
        @DisplayName("无分隔符且长度大于6 - 仅保留前6位")
        void maskAddress_noSeparatorAndLong_shouldKeepFirst6() {
            String masked = DataMaskingUtil.maskAddress("ABCDEFGHijklmnop");
            assertEquals("ABCDEF***", masked);
        }

        @Test
        @DisplayName("无分隔符且长度不超过6 - 原样返回")
        void maskAddress_noSeparatorAndShort_shouldReturnAsIs() {
            assertEquals("ABC", DataMaskingUtil.maskAddress("ABC"));
        }
    }
}
