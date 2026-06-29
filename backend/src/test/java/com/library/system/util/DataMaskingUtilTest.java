package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * DataMaskingUtil 单元测试
 * <p>
 * 该工具被 {@link com.library.system.entity.User} 的 Jackson 序列化器、
 * AuthServiceImpl 与 ReaderServiceImpl 用于敏感信息脱敏。
 * 任何边界条件回归都会直接导致 PII 泄漏，因此覆盖各脱敏方法的边界场景。
 * </p>
 */
@DisplayName("DataMaskingUtil 数据脱敏单元测试")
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
        @DisplayName("长度小于7时应原样返回（无法安全脱敏）")
        void maskPhone_shorterThan7_shouldReturnAsIs() {
            assertEquals("123456", DataMaskingUtil.maskPhone("123456"));
        }

        @Test
        @DisplayName("长度恰好7时应保留前3后4中间用****")
        void maskPhone_length7_shouldMaskMiddle() {
            assertEquals("123****4567", DataMaskingUtil.maskPhone("1234567"));
        }

        @Test
        @DisplayName("标准11位手机号应保留前3后4")
        void maskPhone_standard11Digits_shouldReturn138StarStarStarStar5678() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        @DisplayName("带国家码的长号码也应仅保留前3后4")
        void maskPhone_withCountryCode_shouldKeepFirst3AndLast4() {
            assertEquals("861****5678", DataMaskingUtil.maskPhone("8613812345678"));
        }
    }

    @Nested
    @DisplayName("maskEmail 邮箱脱敏")
    class MaskEmailTests {

        @Test
        @DisplayName("null 输入应原样返回")
        void maskEmail_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        @DisplayName("不含@的字符串应原样返回")
        void maskEmail_noAtSign_shouldReturnAsIs() {
            assertEquals("notanemail", DataMaskingUtil.maskEmail("notanemail"));
        }

        @Test
        @DisplayName("@前用户名为空时应原样返回")
        void maskEmail_emptyLocalPart_shouldReturnAsIs() {
            assertEquals("@example.com", DataMaskingUtil.maskEmail("@example.com"));
        }

        @Test
        @DisplayName("单字符用户名应保留并补***")
        void maskEmail_singleCharLocal_shouldKeepCharAndMask() {
            assertEquals("t***@example.com", DataMaskingUtil.maskEmail("t@example.com"));
        }

        @Test
        @DisplayName("多字符用户名应保留首尾字符中间替换为***")
        void maskEmail_multiCharLocal_shouldKeepFirstAndLast() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        @DisplayName("两个字符的用户名首尾相同也应按规则脱敏")
        void maskEmail_twoCharLocal_shouldKeepBothEnds() {
            assertEquals("a***b@x.com", DataMaskingUtil.maskEmail("ab@x.com"));
        }
    }

    @Nested
    @DisplayName("maskIdCard 身份证脱敏")
    class MaskIdCardTests {

        @Test
        @DisplayName("null 输入应原样返回")
        void maskIdCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }

        @Test
        @DisplayName("长度小于10时应原样返回")
        void maskIdCard_shorterThan10_shouldReturnAsIs() {
            assertEquals("123456789", DataMaskingUtil.maskIdCard("123456789"));
        }

        @Test
        @DisplayName("标准18位身份证应保留前3后4中间11个*")
        void maskIdCard_standard18_shouldKeepFirst3AndLast4() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        @DisplayName("15位老身份证也应保留前3后4")
        void maskIdCard_legacy15_shouldKeepFirst3AndLast4() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("3101019001011234"));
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
        @DisplayName("任意非空密码都应被替换为固定占位符，不泄露长度信息")
        void maskPassword_anyValue_shouldReturnFixedPlaceholder() {
            assertEquals("******", DataMaskingUtil.maskPassword("a"));
            assertEquals("******", DataMaskingUtil.maskPassword("super-secret-long-password-123!"));
        }
    }

    @Nested
    @DisplayName("maskName 姓名脱敏")
    class MaskNameTests {

        @Test
        @DisplayName("null 输入应原样返回")
        void maskName_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskName(null));
        }

        @Test
        @DisplayName("空字符串应原样返回")
        void maskName_empty_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskName(""));
        }

        @Test
        @DisplayName("单字姓名应原样返回（无法脱敏）")
        void maskName_singleChar_shouldReturnAsIs() {
            assertEquals("张", DataMaskingUtil.maskName("张"));
        }

        @Test
        @DisplayName("两字姓名应保留首字末字替换为*")
        void maskName_twoChars_shouldKeepFirstAndMaskLast() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("多字姓名应保留首尾中间替换为*")
        void maskName_multiChars_shouldKeepFirstAndLast() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
        }
    }

    @Nested
    @DisplayName("maskBankCard 银行卡号脱敏")
    class MaskBankCardTests {

        @Test
        @DisplayName("null 输入应原样返回")
        void maskBankCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }

        @Test
        @DisplayName("长度小于10时应原样返回")
        void maskBankCard_shorterThan10_shouldReturnAsIs() {
            assertEquals("123456789", DataMaskingUtil.maskBankCard("123456789"));
        }

        @Test
        @DisplayName("标准19位卡号应保留前4后4中间10个*")
        void maskBankCard_standard19_shouldKeepFirst4AndLast4() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }
    }

    @Nested
    @DisplayName("maskAddress 地址脱敏")
    class MaskAddressTests {

        @Test
        @DisplayName("null 输入应原样返回")
        void maskAddress_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskAddress(null));
        }

        @Test
        @DisplayName("空字符串应原样返回")
        void maskAddress_empty_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }

        @Test
        @DisplayName("包含区的地址应保留到区后一位")
        void maskAddress_withDistrict_shouldKeepThroughOneCharAfterDistrict() {
            // "区" 位于 index 6，保留到 index 8（含区后一位）
            assertEquals("上海市浦东新区张***", DataMaskingUtil.maskAddress("上海市浦东新区张江路123号"));
        }

        @Test
        @DisplayName("包含县的地址应保留到县后一位")
        void maskAddress_withCounty_shouldKeepThroughOneCharAfterCounty() {
            assertEquals("北京市密云县某***", DataMaskingUtil.maskAddress("北京市密云县某镇某村123号"));
        }

        @Test
        @DisplayName("仅含市且其后无字符时应回退到长度截断逻辑")
        void maskAddress_onlyCityNoCharsAfter_shouldFallback() {
            // "上海市" 长度3，"市" 在 index 2，但 index+1=3 不 < 3，故分支不命中
            // 无分隔符命中且长度 <=6，原样返回
            assertEquals("上海市", DataMaskingUtil.maskAddress("上海市"));
        }

        @Test
        @DisplayName("无分隔符且长度大于6时应只保留前6个字符")
        void maskAddress_noSeparatorLongerThan6_shouldTruncateTo6() {
            assertEquals("abcdef***", DataMaskingUtil.maskAddress("abcdefghijk"));
        }

        @Test
        @DisplayName("无分隔符且长度小于等于6时应原样返回")
        void maskAddress_noSeparatorShort_shouldReturnAsIs() {
            assertEquals("abc", DataMaskingUtil.maskAddress("abc"));
        }
    }
}
