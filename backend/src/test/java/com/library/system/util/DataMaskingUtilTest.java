package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * DataMaskingUtil 单元测试
 * <p>
 * 数据脱敏属于安全敏感逻辑：手机号/邮箱/身份证/姓名/银行卡等 PII 字段在
 * JSON 序列化（{@link com.library.system.entity.User} 等）和日志输出时被广泛复用。
 * 一旦脱敏边界条件失效，将直接导致敏感信息泄露。本测试覆盖各脱敏方法的
 * 边界条件与极端输入，确保脱敏行为确定且不可回退。
 * </p>
 */
@DisplayName("DataMaskingUtil 数据脱敏测试")
class DataMaskingUtilTest extends BaseTest {

    @Nested
    @DisplayName("手机号脱敏 maskPhone")
    class MaskPhoneTests {
        @Test
        @DisplayName("标准11位手机号应保留前3后4中间替换为****")
        void maskPhone_standard11Digits_shouldKeepHead3Tail4() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        @DisplayName("null输入应原样返回null")
        void maskPhone_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        @DisplayName("不足7位的短号码应原样返回不脱敏")
        void maskPhone_shorterThan7_shouldReturnAsIs() {
            assertEquals("12345", DataMaskingUtil.maskPhone("12345"));
        }

        @Test
        @DisplayName("刚好7位的号码应执行脱敏（边界）")
        void maskPhone_exactly7_shouldMask() {
            // length=7: substring(0,3) + **** + substring(3) -> "123****4567"
            assertEquals("123****4567", DataMaskingUtil.maskPhone("1234567"));
        }

        @Test
        @DisplayName("含分隔符的非标准号码只要长度足够也应脱敏")
        void maskPhone_nonDigitButLongEnough_shouldMask() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("138-5678"));
        }
    }

    @Nested
    @DisplayName("邮箱脱敏 maskEmail")
    class MaskEmailTests {
        @Test
        @DisplayName("标准邮箱应保留用户名首尾中间替换")
        void maskEmail_standard_shouldKeepFirstAndLastOfUsername() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        @DisplayName("null输入应原样返回null")
        void maskEmail_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        @DisplayName("无@符号的字符串应原样返回")
        void maskEmail_noAtSign_shouldReturnAsIs() {
            assertEquals("notanemail", DataMaskingUtil.maskEmail("notanemail"));
        }

        @Test
        @DisplayName("用户名为空（@开头）应原样返回")
        void maskEmail_emptyUsername_shouldReturnAsIs() {
            assertEquals("@example.com", DataMaskingUtil.maskEmail("@example.com"));
        }

        @Test
        @DisplayName("单字符用户名应保留并追加***")
        void maskEmail_singleCharUsername_shouldKeepAndMask() {
            assertEquals("a***@example.com", DataMaskingUtil.maskEmail("a@example.com"));
        }

        @Test
        @DisplayName("多@符号场景应原样返回（防御性）")
        void maskEmail_multipleAtSigns_shouldReturnAsIs() {
            // split("@") produces length != 2, 原样返回
            assertEquals("a@b@c.com", DataMaskingUtil.maskEmail("a@b@c.com"));
        }
    }

    @Nested
    @DisplayName("身份证脱敏 maskIdCard")
    class MaskIdCardTests {
        @Test
        @DisplayName("18位身份证应保留前3后4中间11位替换为*")
        void maskIdCard_standard18_shouldKeepHead3Tail4() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        @DisplayName("null输入应原样返回null")
        void maskIdCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }

        @Test
        @DisplayName("不足10位应原样返回")
        void maskIdCard_shorterThan10_shouldReturnAsIs() {
            assertEquals("12345", DataMaskingUtil.maskIdCard("12345"));
        }

        @Test
        @DisplayName("刚好10位应执行脱敏（边界）")
        void maskIdCard_exactly10_shouldMask() {
            // length=10: substring(0,3) + *********** + substring(6) -> "123***********4567"... 实际为 "123***********7890"
            assertEquals("123***********7890", DataMaskingUtil.maskIdCard("1234567890"));
        }
    }

    @Nested
    @DisplayName("密码脱敏 maskPassword")
    class MaskPasswordTests {
        @Test
        @DisplayName("任何非空密码都应替换为固定6个*")
        void maskPassword_anyNonEmpty_shouldReturnFixedMask() {
            assertEquals("******", DataMaskingUtil.maskPassword("anyPassword123!"));
            assertEquals("******", DataMaskingUtil.maskPassword("a"));
            assertEquals("******", DataMaskingUtil.maskPassword("very-long-and-complex-password"));
        }

        @Test
        @DisplayName("null密码应原样返回null")
        void maskPassword_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }
    }

    @Nested
    @DisplayName("姓名脱敏 maskName")
    class MaskNameTests {
        @Test
        @DisplayName("null应原样返回null")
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
        void maskName_twoChars_shouldKeepFirstMaskSecond() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("多字姓名应保留首尾中间替换为*")
        void maskName_moreThanTwoChars_shouldKeepFirstAndLast() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
            assertEquals("张*三", DataMaskingUtil.maskName("张二三"));
        }
    }

    @Nested
    @DisplayName("银行卡号脱敏 maskBankCard")
    class MaskBankCardTests {
        @Test
        @DisplayName("19位卡号应保留前4后4中间10位替换为*")
        void maskBankCard_standard19_shouldKeepHead4Tail4() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        @DisplayName("null应原样返回null")
        void maskBankCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }

        @Test
        @DisplayName("不足10位应原样返回")
        void maskBankCard_shorterThan10_shouldReturnAsIs() {
            assertEquals("12345", DataMaskingUtil.maskBankCard("12345"));
        }
    }

    @Nested
    @DisplayName("地址脱敏 maskAddress")
    class MaskAddressTests {
        @Test
        @DisplayName("null应原样返回null")
        void maskAddress_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskAddress(null));
        }

        @Test
        @DisplayName("空字符串应原样返回")
        void maskAddress_empty_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }

        @Test
        @DisplayName("含'区'的地址应保留到区后1位并追加***")
        void maskAddress_withDistrict_shouldKeepThroughDistrict() {
            // "上海市浦东新区张江路123号": indexOf("区")=6, keepIndex=min(6+2,14)=8
            // -> substring(0,8)="上海市浦东新区张" + "***"
            assertEquals("上海市浦东新区张***", DataMaskingUtil.maskAddress("上海市浦东新区张江路123号"));
        }

        @Test
        @DisplayName("含'市'的地址且'区'不在末尾时优先匹配'区'")
        void maskAddress_districtTakesPrecedenceOverCity() {
            // "北京市朝阳区建国门外": indexOf("区")=5 (朝=3,阳=4,区=5), keepIndex=min(5+2,9)=7
            // -> substring(0,7)="北京市朝阳区建" + "***"
            assertEquals("北京市朝阳区建***", DataMaskingUtil.maskAddress("北京市朝阳区建国门外"));
        }

        @Test
        @DisplayName("无分隔符的长地址应只保留前6位并追加***")
        void maskAddress_noSeparatorLong_shouldKeepFirst6() {
            // 长度>6且无区/县/市: substring(0,6) + "***"
            assertEquals("abcdef***", DataMaskingUtil.maskAddress("abcdefghij"));
        }

        @Test
        @DisplayName("无分隔符的短地址（<=6）应原样返回")
        void maskAddress_noSeparatorShort_shouldReturnAsIs() {
            assertEquals("abc", DataMaskingUtil.maskAddress("abc"));
        }
    }
}
