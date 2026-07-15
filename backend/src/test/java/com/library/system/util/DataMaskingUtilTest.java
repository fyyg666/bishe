package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 数据脱敏工具类单元测试
 * <p>
 * 该工具类被 {@link com.library.system.entity.User} 等下游实体通过 Jackson 序列化器广泛使用，
 * 脱敏边界（null、过短输入、单字符用户名等）的回归会直接导致敏感信息泄漏或 NPE。
 */
@DisplayName("DataMaskingUtil 脱敏逻辑测试")
class DataMaskingUtilTest extends BaseTest {

    @Nested
    @DisplayName("手机号脱敏")
    class MaskPhoneTests {

        @Test
        @DisplayName("null输入应原样返回")
        void maskPhone_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        @DisplayName("长度不足7位应原样返回，避免截断越界")
        void maskPhone_tooShort_shouldReturnAsIs() {
            assertEquals("12345", DataMaskingUtil.maskPhone("12345"));
        }

        @Test
        @DisplayName("刚好7位应保留前3后4")
        void maskPhone_length7_shouldMask() {
            assertEquals("123****4567", DataMaskingUtil.maskPhone("1234567"));
        }

        @Test
        @DisplayName("标准11位手机号应保留前3后4中间用****")
        void maskPhone_standard11_shouldMask() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }
    }

    @Nested
    @DisplayName("邮箱脱敏")
    class MaskEmailTests {

        @Test
        @DisplayName("null输入应原样返回")
        void maskEmail_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        @DisplayName("不含@的字符串应原样返回")
        void maskEmail_noAt_shouldReturnAsIs() {
            assertEquals("noatsign", DataMaskingUtil.maskEmail("noatsign"));
        }

        @Test
        @DisplayName("空用户名(@在前)应原样返回，避免生成***@")
        void maskEmail_emptyLocalPart_shouldReturnAsIs() {
            assertEquals("@example.com", DataMaskingUtil.maskEmail("@example.com"));
        }

        @Test
        @DisplayName("含多个@的字符串应原样返回，避免误判域名")
        void maskEmail_multipleAt_shouldReturnAsIs() {
            assertEquals("a@b@c.com", DataMaskingUtil.maskEmail("a@b@c.com"));
        }

        @Test
        @DisplayName("单字符用户名应保留并附加***@")
        void maskEmail_singleCharLocal_shouldKeepAndMask() {
            assertEquals("a***@b.com", DataMaskingUtil.maskEmail("a@b.com"));
        }

        @Test
        @DisplayName("多字符用户名应保留首尾字符中间用***")
        void maskEmail_multiCharLocal_shouldKeepFirstAndLast() {
            assertEquals("a***c@b.com", DataMaskingUtil.maskEmail("abc@b.com"));
        }
    }

    @Nested
    @DisplayName("身份证脱敏")
    class MaskIdCardTests {

        @Test
        @DisplayName("null输入应原样返回")
        void maskIdCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }

        @Test
        @DisplayName("长度不足10位应原样返回")
        void maskIdCard_tooShort_shouldReturnAsIs() {
            assertEquals("12345", DataMaskingUtil.maskIdCard("12345"));
        }

        @Test
        @DisplayName("标准18位身份证应保留前3后4")
        void maskIdCard_standard18_shouldMask() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }
    }

    @Nested
    @DisplayName("密码脱敏")
    class MaskPasswordTests {

        @Test
        @DisplayName("null输入应原样返回")
        void maskPassword_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }

        @Test
        @DisplayName("任意密码都应统一替换为******")
        void maskPassword_anyValue_shouldReturnFixedMask() {
            assertEquals("******", DataMaskingUtil.maskPassword("anySecret123!"));
        }
    }

    @Nested
    @DisplayName("姓名脱敏")
    class MaskNameTests {

        @Test
        @DisplayName("null输入应原样返回")
        void maskName_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskName(null));
        }

        @Test
        @DisplayName("空字符串应原样返回")
        void maskName_empty_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskName(""));
        }

        @Test
        @DisplayName("单字姓名应原样返回")
        void maskName_singleChar_shouldReturnAsIs() {
            assertEquals("张", DataMaskingUtil.maskName("张"));
        }

        @Test
        @DisplayName("两字姓名应保留首字")
        void maskName_twoChars_shouldKeepFirst() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("多字姓名应保留首尾字符")
        void maskName_multiChars_shouldKeepFirstAndLast() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
        }
    }

    @Nested
    @DisplayName("银行卡号脱敏")
    class MaskBankCardTests {

        @Test
        @DisplayName("null输入应原样返回")
        void maskBankCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }

        @Test
        @DisplayName("长度不足10位应原样返回")
        void maskBankCard_tooShort_shouldReturnAsIs() {
            assertEquals("12345", DataMaskingUtil.maskBankCard("12345"));
        }

        @Test
        @DisplayName("标准19位卡号应保留前4后4")
        void maskBankCard_standard_shouldMask() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }
    }

    @Nested
    @DisplayName("地址脱敏")
    class MaskAddressTests {

        @Test
        @DisplayName("null输入应原样返回")
        void maskAddress_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskAddress(null));
        }

        @Test
        @DisplayName("空字符串应原样返回")
        void maskAddress_empty_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }

        @Test
        @DisplayName("含区的地址应截断到区后一位")
        void maskAddress_withDistrict_shouldTruncate() {
            assertEquals("上海市浦东新区张***", DataMaskingUtil.maskAddress("上海市浦东新区张江路123号"));
        }

        @Test
        @DisplayName("仅含县的地址应按县截断")
        void maskAddress_withCounty_shouldTruncate() {
            assertEquals("北京市密云县某***", DataMaskingUtil.maskAddress("北京市密云县某镇"));
        }

        @Test
        @DisplayName("无分隔符且超6字符应只保留前6位")
        void maskAddress_noSeparatorLong_shouldKeepFirst6() {
            assertEquals("abcdef***", DataMaskingUtil.maskAddress("abcdefgh"));
        }

        @Test
        @DisplayName("无分隔符且不超6字符应原样返回")
        void maskAddress_noSeparatorShort_shouldReturnAsIs() {
            assertEquals("abc", DataMaskingUtil.maskAddress("abc"));
        }
    }
}
