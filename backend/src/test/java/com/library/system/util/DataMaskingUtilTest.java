package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 数据脱敏工具单元测试
 *
 * 覆盖风险：DataMaskingUtil 被用作 Jackson 序列化器（PhoneSerializer/EmailSerializer/...），
 * 在所有 REST 响应中自动对手机号、邮箱、身份证、姓名、银行卡等敏感字段脱敏。
 * 一旦边界条件处理回退，将直接导致敏感信息明文外泄，属安全关键路径且此前无任何测试覆盖。
 */
@DisplayName("DataMaskingUtil 单元测试")
class DataMaskingUtilTest extends BaseTest {

    @Nested
    @DisplayName("手机号脱敏")
    class MaskPhoneTests {

        @Test
        @DisplayName("标准11位手机号 - 保留前3后4")
        void maskPhone_standard11Digits_shouldKeepHeadAndTail() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        @DisplayName("null 输入 - 原样返回")
        void maskPhone_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        @DisplayName("短于7位 - 不脱敏原样返回（无法既保留前3后4又隐藏中间）")
        void maskPhone_shorterThan7_shouldReturnAsIs() {
            assertEquals("123456", DataMaskingUtil.maskPhone("123456"));
        }

        @Test
        @DisplayName("恰好7位 - 前缀与后缀重叠，原实现仍会插入掩码")
        void maskPhone_exactly7Digits_shouldApplyMask() {
            // 7位输入：substring(0,3)+****+substring(3)，前3后4完全重叠
            // 锁定当前契约，防止后续重构无意中改变行为
            assertEquals("123****4567", DataMaskingUtil.maskPhone("1234567"));
        }
    }

    @Nested
    @DisplayName("邮箱脱敏")
    class MaskEmailTests {

        @Test
        @DisplayName("标准邮箱 - 用户名保留首尾")
        void maskEmail_standard_shouldKeepHeadAndTailOfUsername() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        @DisplayName("null 输入 - 原样返回")
        void maskEmail_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        @DisplayName("不含@符号 - 原样返回")
        void maskEmail_noAtSign_shouldReturnAsIs() {
            assertEquals("notanemail", DataMaskingUtil.maskEmail("notanemail"));
        }

        @Test
        @DisplayName("用户名为空 - 原样返回")
        void maskEmail_emptyUsername_shouldReturnAsIs() {
            assertEquals("@example.com", DataMaskingUtil.maskEmail("@example.com"));
        }

        @Test
        @DisplayName("单字符用户名 - 仅保留该字符")
        void maskEmail_singleCharUsername_shouldKeepOnlyThatChar() {
            assertEquals("a***@example.com", DataMaskingUtil.maskEmail("a@example.com"));
        }
    }

    @Nested
    @DisplayName("身份证脱敏")
    class MaskIdCardTests {

        @Test
        @DisplayName("标准18位身份证 - 保留前3后4")
        void maskIdCard_standard18_shouldKeepHeadAndTail() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        @DisplayName("null 输入 - 原样返回")
        void maskIdCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }

        @Test
        @DisplayName("短于10位 - 原样返回")
        void maskIdCard_shorterThan10_shouldReturnAsIs() {
            assertEquals("12345", DataMaskingUtil.maskIdCard("12345"));
        }
    }

    @Nested
    @DisplayName("密码脱敏")
    class MaskPasswordTests {

        @Test
        @DisplayName("任意密码 - 统一替换为掩码")
        void maskPassword_anyInput_shouldReturnFixedMask() {
            assertEquals("******", DataMaskingUtil.maskPassword("anypassword"));
        }

        @Test
        @DisplayName("null 输入 - 原样返回")
        void maskPassword_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }
    }

    @Nested
    @DisplayName("姓名脱敏")
    class MaskNameTests {

        @Test
        @DisplayName("单字姓名 - 原样返回")
        void maskName_singleChar_shouldReturnAsIs() {
            assertEquals("张", DataMaskingUtil.maskName("张"));
        }

        @Test
        @DisplayName("双字姓名 - 保留首字")
        void maskName_twoChars_shouldKeepFirstChar() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("多字姓名 - 保留首尾")
        void maskName_multiChars_shouldKeepHeadAndTail() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
        }

        @Test
        @DisplayName("null 输入 - 原样返回")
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
    @DisplayName("银行卡脱敏")
    class MaskBankCardTests {

        @Test
        @DisplayName("标准19位卡号 - 保留前4后4")
        void maskBankCard_standard_shouldKeepHeadAndTail() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        @DisplayName("null 输入 - 原样返回")
        void maskBankCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }

        @Test
        @DisplayName("短于10位 - 原样返回")
        void maskBankCard_shorterThan10_shouldReturnAsIs() {
            assertEquals("123456789", DataMaskingUtil.maskBankCard("123456789"));
        }
    }

    @Nested
    @DisplayName("地址脱敏")
    class MaskAddressTests {

        @Test
        @DisplayName("含区的地址 - 保留到区后一位")
        void maskAddress_withDistrict_shouldTruncateAfterDistrict() {
            // "上海市浦东新区张江路123号": 区@idx6 -> keepIndex=min(8,14)=8 -> "上海市浦东新区张" + "***"
            assertEquals("上海市浦东新区张***", DataMaskingUtil.maskAddress("上海市浦东新区张江路123号"));
        }

        @Test
        @DisplayName("含县的地址 - 保留到县后一位")
        void maskAddress_withCounty_shouldTruncateAfterCounty() {
            // "某某某某县某某镇某村"(10): 县@idx4 -> keepIndex=min(6,10)=6 -> "某某某某县某" + "***"
            assertEquals("某某某某县某***", DataMaskingUtil.maskAddress("某某某某县某某镇某村"));
        }

        @Test
        @DisplayName("含市的地址 - 保留到市后一位")
        void maskAddress_withCity_shouldTruncateAfterCity() {
            // "上海市上海市黄浦区": 区@idx8 但 8+1=9 不<9 -> 改匹配市@idx2 -> "上海市上" + "***"
            assertEquals("上海市上***", DataMaskingUtil.maskAddress("上海市上海市黄浦区"));
        }

        @Test
        @DisplayName("null 输入 - 原样返回")
        void maskAddress_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskAddress(null));
        }

        @Test
        @DisplayName("空字符串 - 原样返回")
        void maskAddress_empty_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }

        @Test
        @DisplayName("无分隔符且超长 - 仅保留前6位")
        void maskAddress_noSeparatorLong_shouldKeepFirst6Chars() {
            // "无分隔符的长地址内容应被截断"(14): 无区/县/市 -> substring(0,6)="无分隔符的长" + "***"
            assertEquals("无分隔符的长***", DataMaskingUtil.maskAddress("无分隔符的长地址内容应被截断"));
        }
    }
}
