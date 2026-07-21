package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * DataMaskingUtil 单元测试
 *
 * <p>该工具类负责 PII（手机号、邮箱、身份证、姓名、银行卡、地址）脱敏，
 * 直接影响日志与 API 响应中是否会泄漏用户敏感信息。
 * 在添加本测试之前，DataMaskingUtil 没有任何直接测试覆盖，
 * 仅在 BorrowServiceTest 等以 mock 形式被引用。</p>
 */
@DisplayName("DataMaskingUtil 单元测试")
class DataMaskingUtilTest extends BaseTest {

    @Nested
    @DisplayName("maskPhone - 手机号脱敏")
    class MaskPhoneTests {

        @Test
        @DisplayName("11位手机号 - 保留前3后4，中间4位替换为*")
        void maskPhone_normal11Digits_shouldKeepHead3Tail4() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        @DisplayName("长度刚好7位 - 触发脱敏（边界条件）")
        void maskPhone_exact7Chars_shouldMask() {
            // "1234567" 长度 7：前 3 = "123"，后 4 = "4567"
            assertEquals("123****4567", DataMaskingUtil.maskPhone("1234567"));
        }

        @Test
        @DisplayName("长度6位 - 低于阈值应原样返回")
        void maskPhone_short6Chars_shouldReturnAsIs() {
            assertEquals("123456", DataMaskingUtil.maskPhone("123456"));
        }

        @Test
        @DisplayName("null 输入 - 原样返回 null")
        void maskPhone_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        @DisplayName("国际格式手机号 - 同样按前3后4脱敏")
        void maskPhone_internationalFormat_shouldStillMask() {
            assertEquals("+86****5678", DataMaskingUtil.maskPhone("+8613812345678"));
        }
    }

    @Nested
    @DisplayName("maskEmail - 邮箱脱敏")
    class MaskEmailTests {

        @Test
        @DisplayName("常规邮箱 - 保留首尾字符，中间用***替代")
        void maskEmail_normal_shouldKeepFirstAndLastChar() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        @DisplayName("单字符用户名 - 仅保留首字符")
        void maskEmail_singleCharUsername_shouldKeepAsIs() {
            assertEquals("a***@example.com", DataMaskingUtil.maskEmail("a@example.com"));
        }

        @Test
        @DisplayName("两字符用户名 - 首尾均保留（相同字符）")
        void maskEmail_twoCharUsername_shouldKeepBoth() {
            assertEquals("a***b@example.com", DataMaskingUtil.maskEmail("ab@example.com"));
        }

        @Test
        @DisplayName("无@符号 - 原样返回")
        void maskEmail_noAtSign_shouldReturnAsIs() {
            assertEquals("notanemail", DataMaskingUtil.maskEmail("notanemail"));
        }

        @Test
        @DisplayName("null 输入 - 原样返回 null")
        void maskEmail_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        @DisplayName("空用户名 - 原样返回")
        void maskEmail_emptyUsername_shouldReturnAsIs() {
            assertEquals("@example.com", DataMaskingUtil.maskEmail("@example.com"));
        }

        /**
         * 这是一个 characterization test，记录了一个已知的安全缺陷：
         * 当邮箱地址中出现多个 @ 时（如转发地址、恶意输入），split("@") 返回的
         * parts.length != 2，导致函数直接返回原始邮箱，PII 被泄漏。
         *
         * <p>该测试用于防止任何人"无意中修复"该 bug 而不更新测试，
         * 同时提示后续修复者：修复后请将本测试改为断言新的安全行为。</p>
         */
        @Test
        @DisplayName("【已知缺陷】多@邮箱 - 当前会泄漏原始地址，未脱敏")
        void maskEmail_multipleAtSigns_currentlyLeaksRawAddress() {
            String multiAt = "user@alias@example.com";
            // 当前实现：split("@") 返回 3 部分，触发 parts.length != 2 早返回，泄漏原地址
            assertEquals("user@alias@example.com", DataMaskingUtil.maskEmail(multiAt),
                    "当前实现存在 PII 泄漏缺陷：多 @ 邮箱未被脱敏。修复后请同步更新本断言");
        }
    }

    @Nested
    @DisplayName("maskIdCard - 身份证脱敏")
    class MaskIdCardTests {

        @Test
        @DisplayName("18位身份证 - 保留前3后4")
        void maskIdCard_normal18Digits_shouldKeepHead3Tail4() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        @DisplayName("15位老身份证 - 同样脱敏（满足 >=10 阈值）")
        void maskIdCard_legacy15Digits_shouldMask() {
            // "310101900101123" 长度 15：前 3 = "310"，后 4 = "1123"
            assertEquals("310***********1123", DataMaskingUtil.maskIdCard("310101900101123"));
        }

        @Test
        @DisplayName("长度刚好10位 - 触发脱敏（边界条件）")
        void maskIdCard_exact10Chars_shouldMask() {
            // "1234567890" 长度 10：前 3 = "123"，后 4 = "7890"
            assertEquals("123***********7890", DataMaskingUtil.maskIdCard("1234567890"));
        }

        @Test
        @DisplayName("长度9位 - 低于阈值原样返回")
        void maskIdCard_short9Chars_shouldReturnAsIs() {
            assertEquals("123456789", DataMaskingUtil.maskIdCard("123456789"));
        }

        @Test
        @DisplayName("null 输入 - 原样返回 null")
        void maskIdCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }
    }

    @Nested
    @DisplayName("maskPassword - 密码脱敏")
    class MaskPasswordTests {

        @Test
        @DisplayName("任意密码 - 一律替换为 ******")
        void maskPassword_anyInput_shouldReturnFixedMask() {
            assertEquals("******", DataMaskingUtil.maskPassword("anyPassword123!"));
        }

        @Test
        @DisplayName("空密码 - 仍然返回 ******")
        void maskPassword_empty_shouldReturnFixedMask() {
            assertEquals("******", DataMaskingUtil.maskPassword(""));
        }

        @Test
        @DisplayName("null 输入 - 原样返回 null（不掩盖为 ******，避免与空字符串混淆）")
        void maskPassword_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }
    }

    @Nested
    @DisplayName("maskName - 姓名脱敏")
    class MaskNameTests {

        @Test
        @DisplayName("单字姓名 - 原样返回（无法脱敏）")
        void maskName_singleChar_shouldReturnAsIs() {
            assertEquals("张", DataMaskingUtil.maskName("张"));
        }

        @Test
        @DisplayName("两字姓名 - 保留首字符")
        void maskName_twoChars_shouldKeepFirstChar() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("三字姓名 - 保留首尾")
        void maskName_threeChars_shouldKeepFirstAndLast() {
            assertEquals("张*三", DataMaskingUtil.maskName("张小三"));
        }

        @Test
        @DisplayName("四字复姓姓名 - 保留首尾")
        void maskName_fourChars_shouldKeepFirstAndLast() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
        }

        @Test
        @DisplayName("null 输入 - 原样返回 null")
        void maskName_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskName(null));
        }

        @Test
        @DisplayName("空字符串 - 原样返回空")
        void maskName_empty_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskName(""));
        }
    }

    @Nested
    @DisplayName("maskBankCard - 银行卡号脱敏")
    class MaskBankCardTests {

        @Test
        @DisplayName("19位银行卡号 - 保留前4后4")
        void maskBankCard_normal19Digits_shouldKeepHead4Tail4() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        @DisplayName("16位银行卡号 - 同样脱敏")
        void maskBankCard_16Digits_shouldMask() {
            assertEquals("6222**********6789", DataMaskingUtil.maskBankCard("6222020212345678"));
        }

        @Test
        @DisplayName("长度刚好10位 - 触发脱敏（边界条件）")
        void maskBankCard_exact10Chars_shouldMask() {
            // "6222012345" 长度 10：前 4 = "6222"，后 4 = "2345"
            assertEquals("6222**********2345", DataMaskingUtil.maskBankCard("6222012345"));
        }

        @Test
        @DisplayName("长度9位 - 低于阈值原样返回")
        void maskBankCard_short9Chars_shouldReturnAsIs() {
            assertEquals("123456789", DataMaskingUtil.maskBankCard("123456789"));
        }

        @Test
        @DisplayName("null 输入 - 原样返回 null")
        void maskBankCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }
    }

    @Nested
    @DisplayName("maskAddress - 地址脱敏")
    class MaskAddressTests {

        @Test
        @DisplayName("含'区'分隔符 - 保留到区后一位")
        void maskAddress_withDistrictSeparator_shouldKeepUntilDistrict() {
            assertEquals("上海市浦东新区张***", DataMaskingUtil.maskAddress("上海市浦东新区张江路123号"));
        }

        @Test
        @DisplayName("含'县'分隔符 - 保留到县后一位")
        void maskAddress_withCountySeparator_shouldKeepUntilCounty() {
            assertEquals("某省某县某***", DataMaskingUtil.maskAddress("某省某县某乡镇123号"));
        }

        @Test
        @DisplayName("含'市'分隔符且无区/县 - 保留到市后一位")
        void maskAddress_withCitySeparator_shouldKeepUntilCity() {
            // 注意：分隔符优先级为 区 > 县 > 市，若地址同时含"区"会优先匹配"区"。
            // 这里使用只含"市"的地址以隔离测试"市"分支。
            assertEquals("某省某市某***", DataMaskingUtil.maskAddress("某省某市某街道"));
        }

        @Test
        @DisplayName("无分隔符且长度 > 6 - 仅保留前6位")
        void maskAddress_noSeparatorLong_shouldKeepFirst6() {
            // "abcdefg详细地址" 长度 11 > 6，substring(0,6) = "abcdef"
            assertEquals("abcdef***", DataMaskingUtil.maskAddress("abcdefg详细地址"));
        }

        @Test
        @DisplayName("无分隔符且长度 <= 6 - 原样返回")
        void maskAddress_noSeparatorShort_shouldReturnAsIs() {
            assertEquals("短地址", DataMaskingUtil.maskAddress("短地址"));
        }

        @Test
        @DisplayName("null 输入 - 原样返回 null")
        void maskAddress_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskAddress(null));
        }

        @Test
        @DisplayName("空字符串 - 原样返回空")
        void maskAddress_empty_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }

        /**
         * 当"区"位于字符串末尾时（如 "上海市浦东新区"），indexOf("区") 找到位置 6，
         * 但 index+1 == address.length() (7 == 7)，不满足 index+1 < length 条件，
         * 因此跳过"区"，继续尝试"县"/"市"。"市"在位置 2，匹配成功，
         * keepIndex = min(2+2, 7) = 4，返回 substring(0,4) + "***" = "上海市浦***"。
         * 这条测试明确该边界行为，避免后续重构无意改变。
         */
        @Test
        @DisplayName("分隔符位于末尾 - 跳过该分隔符，匹配下一个优先级的分隔符")
        void maskAddress_separatorAtTail_shouldFallbackToLowerPrioritySeparator() {
            String address = "上海市浦东新区";
            assertEquals("上海市浦***", DataMaskingUtil.maskAddress(address));
        }
    }
}
