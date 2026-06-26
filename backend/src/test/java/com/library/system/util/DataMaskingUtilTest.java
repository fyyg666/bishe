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
 * 该工具通过 Jackson 序列化器（{@link com.library.system.entity.User} 的 phone/email 字段）
 * 在所有响应中自动脱敏，属下游使用广泛的数据验证/隐私保护逻辑，此前无任何测试覆盖。
 * 重点覆盖边界条件与极端输入，防止脱敏失效导致敏感信息泄露。
 * </p>
 */
@DisplayName("DataMaskingUtil 数据脱敏工具测试")
class DataMaskingUtilTest extends BaseTest {

    @Nested
    @DisplayName("maskPhone: 手机号脱敏")
    class MaskPhoneTests {

        @Test
        @DisplayName("null 输入 - 原样返回 null")
        void nullInput_returnsNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        @DisplayName("长度不足7位 - 不脱敏原样返回")
        void tooShort_returnedAsIs() {
            assertEquals("123456", DataMaskingUtil.maskPhone("123456"));
        }

        @Test
        @DisplayName("11位标准手机号 - 保留前3后4")
        void standardPhone_masked() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        @DisplayName("恰好7位边界 - 保留前3后4")
        void boundaryLength7_masked() {
            assertEquals("123****4567", DataMaskingUtil.maskPhone("1234567"));
        }
    }

    @Nested
    @DisplayName("maskEmail: 邮箱脱敏")
    class MaskEmailTests {

        @Test
        @DisplayName("null 输入 - 原样返回")
        void nullInput_returnsNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        @DisplayName("无@符号 - 原样返回")
        void noAtSign_returnedAsIs() {
            assertEquals("noatsign", DataMaskingUtil.maskEmail("noatsign"));
        }

        @Test
        @DisplayName("空用户名(@在前) - 原样返回，不脱敏")
        void emptyUsername_returnedAsIs() {
            assertEquals("@example.com", DataMaskingUtil.maskEmail("@example.com"));
        }

        @Test
        @DisplayName("多个@ - 原样返回（非法邮箱不脱敏）")
        void multipleAt_returnedAsIs() {
            assertEquals("a@@b.com", DataMaskingUtil.maskEmail("a@@b.com"));
        }

        @Test
        @DisplayName("单字符用户名 - 保留该字符")
        void singleCharUsername() {
            assertEquals("a***@example.com", DataMaskingUtil.maskEmail("a@example.com"));
        }

        @Test
        @DisplayName("多字符用户名 - 保留首尾字符")
        void multiCharUsername() {
            assertEquals("a***b@example.com", DataMaskingUtil.maskEmail("ab@example.com"));
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }
    }

    @Nested
    @DisplayName("maskIdCard: 身份证脱敏")
    class MaskIdCardTests {

        @Test
        @DisplayName("null 输入 - 原样返回")
        void nullInput_returnsNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }

        @Test
        @DisplayName("长度不足10位 - 原样返回")
        void tooShort_returnedAsIs() {
            assertEquals("12345", DataMaskingUtil.maskIdCard("12345"));
        }

        @Test
        @DisplayName("18位标准身份证 - 保留前3后4")
        void standardIdCard_masked() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }
    }

    @Nested
    @DisplayName("maskPassword: 密码脱敏")
    class MaskPasswordTests {

        @Test
        @DisplayName("null 输入 - 原样返回 null")
        void nullInput_returnsNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }

        @Test
        @DisplayName("任意非空密码 - 统一替换为******")
        void anyPassword_masked() {
            assertEquals("******", DataMaskingUtil.maskPassword("anything"));
            assertEquals("******", DataMaskingUtil.maskPassword("x"));
            assertEquals("******", DataMaskingUtil.maskPassword("very-long-and-complex-pwd-123!@#"));
        }
    }

    @Nested
    @DisplayName("maskName: 姓名脱敏")
    class MaskNameTests {

        @Test
        @DisplayName("null 输入 - 原样返回")
        void nullInput_returnsNull() {
            assertNull(DataMaskingUtil.maskName(null));
        }

        @Test
        @DisplayName("空串 - 原样返回")
        void empty_returnedAsIs() {
            assertEquals("", DataMaskingUtil.maskName(""));
        }

        @Test
        @DisplayName("单字 - 原样保留")
        void singleChar_returnedAsIs() {
            assertEquals("张", DataMaskingUtil.maskName("张"));
        }

        @Test
        @DisplayName("两字 - 保留首字")
        void twoChars_keepFirst() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("多字 - 保留首尾")
        void multiChars_keepFirstAndLast() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
        }
    }

    @Nested
    @DisplayName("maskBankCard: 银行卡脱敏")
    class MaskBankCardTests {

        @Test
        @DisplayName("null 输入 - 原样返回")
        void nullInput_returnsNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }

        @Test
        @DisplayName("长度不足10位 - 原样返回")
        void tooShort_returnedAsIs() {
            assertEquals("12345", DataMaskingUtil.maskBankCard("12345"));
        }

        @Test
        @DisplayName("19位标准卡号 - 保留前4后4")
        void standardCard_masked() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }
    }

    @Nested
    @DisplayName("maskAddress: 地址脱敏")
    class MaskAddressTests {

        @Test
        @DisplayName("null 输入 - 原样返回")
        void nullInput_returnsNull() {
            assertNull(DataMaskingUtil.maskAddress(null));
        }

        @Test
        @DisplayName("空串 - 原样返回")
        void empty_returnedAsIs() {
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }

        @Test
        @DisplayName("含区分隔符 - 保留到区后一位")
        void withDistrictSeparator() {
            // "区" 在 index 1 -> keepIndex=3 -> 保留 "a区b"
            assertEquals("a区b***", DataMaskingUtil.maskAddress("a区bcdef"));
        }

        @Test
        @DisplayName("含市分隔符但无区/县 - 走市分支")
        void withCitySeparator() {
            assertEquals("a市b***", DataMaskingUtil.maskAddress("a市bcdefg"));
        }

        @Test
        @DisplayName("分隔符在末尾 - 不触发分隔分支，走长度截断")
        void separatorAtEnd_fallsBackToLengthTruncation() {
            // "区" 在末尾(index+1 不 < length)，回退到 >6 字符截断分支
            assertEquals("abcdef***", DataMaskingUtil.maskAddress("abcdef区"));
        }

        @Test
        @DisplayName("无分隔符且长度>6 - 保留前6位")
        void noSeparator_long_truncated() {
            assertEquals("abcdef***", DataMaskingUtil.maskAddress("abcdefghij"));
        }

        @Test
        @DisplayName("无分隔符且长度<=6 - 原样返回")
        void noSeparator_short_returnedAsIs() {
            assertEquals("abc", DataMaskingUtil.maskAddress("abc"));
        }
    }
}
