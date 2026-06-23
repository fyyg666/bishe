package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * DataMaskingUtil 单元测试
 * <p>
 * 该工具类负责对手机号、邮箱、身份证、姓名、银行卡、地址等敏感信息进行脱敏，
 * 被 User 等 PII 实体的 Jackson 序列化器广泛使用。脱敏逻辑的错误会直接导致
 * 敏感信息泄露（脱敏不足）或正常数据被破坏（脱敏过度），属于安全与隐私关键路径。
 * </p>
 */
@DisplayName("DataMaskingUtil 数据脱敏工具测试")
class DataMaskingUtilTest extends BaseTest {

    @Nested
    @DisplayName("手机号脱敏 maskPhone")
    class MaskPhoneTests {

        @Test
        @DisplayName("标准11位手机号 - 保留前3后4，中间用****替代")
        void maskPhone_standard11Digits_shouldMaskMiddle() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        @DisplayName("刚好7位 - 达到脱敏阈值，前3后4")
        void maskPhone_exactly7Digits_shouldMask() {
            assertEquals("123****4567", DataMaskingUtil.maskPhone("1234567"));
        }

        @Test
        @DisplayName("不足7位 - 低于阈值，原样返回避免截断失真")
        void maskPhone_shorterThan7_shouldReturnAsIs() {
            assertEquals("123456", DataMaskingUtil.maskPhone("123456"));
        }

        @Test
        @DisplayName("null输入 - 原样返回，避免NPE")
        void maskPhone_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }
    }

    @Nested
    @DisplayName("邮箱脱敏 maskEmail")
    class MaskEmailTests {

        @Test
        @DisplayName("标准邮箱 - 用户名保留首尾，中间用***替代")
        void maskEmail_standard_shouldMaskUsername() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        @DisplayName("单字符用户名 - 保留该字符并追加***")
        void maskEmail_singleCharUsername_shouldKeepAndAppendStars() {
            assertEquals("a***@example.com", DataMaskingUtil.maskEmail("a@example.com"));
        }

        @Test
        @DisplayName("null输入 - 原样返回")
        void maskEmail_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        @DisplayName("不含@符号 - 无法识别邮箱结构，原样返回")
        void maskEmail_noAtSign_shouldReturnAsIs() {
            assertEquals("notanemail", DataMaskingUtil.maskEmail("notanemail"));
        }

        @Test
        @DisplayName("空用户名(@前为空) - 原样返回避免产生无效脱敏结果")
        void maskEmail_emptyUsername_shouldReturnAsIs() {
            assertEquals("@example.com", DataMaskingUtil.maskEmail("@example.com"));
        }
    }

    @Nested
    @DisplayName("身份证脱敏 maskIdCard")
    class MaskIdCardTests {

        @Test
        @DisplayName("标准18位身份证 - 保留前3后4，中间用11个*替代")
        void maskIdCard_standard18Chars_shouldMaskMiddle() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        @DisplayName("不足10位 - 低于阈值，原样返回")
        void maskIdCard_shorterThan10_shouldReturnAsIs() {
            assertEquals("12345", DataMaskingUtil.maskIdCard("12345"));
        }

        @Test
        @DisplayName("null输入 - 原样返回")
        void maskIdCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }
    }

    @Nested
    @DisplayName("密码脱敏 maskPassword")
    class MaskPasswordTests {

        @Test
        @DisplayName("任意密码 - 统一替换为固定掩码，不泄露长度信息")
        void maskPassword_anyValue_shouldReturnFixedMask() {
            assertEquals("******", DataMaskingUtil.maskPassword("anyPassword123!"));
        }

        @Test
        @DisplayName("null输入 - 原样返回")
        void maskPassword_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }

        @Test
        @DisplayName("空密码 - 同样替换为固定掩码")
        void maskPassword_empty_shouldReturnFixedMask() {
            assertEquals("******", DataMaskingUtil.maskPassword(""));
        }
    }

    @Nested
    @DisplayName("姓名脱敏 maskName")
    class MaskNameTests {

        @Test
        @DisplayName("两字姓名 - 保留首字，末字用*替代")
        void maskName_twoChars_shouldKeepFirstAndStarSecond() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("多字姓名 - 保留首尾，中间用*替代")
        void maskName_multiChars_shouldKeepFirstAndLast() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
        }

        @Test
        @DisplayName("单字姓名 - 无法脱敏，原样返回")
        void maskName_singleChar_shouldReturnAsIs() {
            assertEquals("张", DataMaskingUtil.maskName("张"));
        }

        @Test
        @DisplayName("空字符串 - 原样返回")
        void maskName_empty_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskName(""));
        }

        @Test
        @DisplayName("null输入 - 原样返回")
        void maskName_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskName(null));
        }
    }

    @Nested
    @DisplayName("银行卡号脱敏 maskBankCard")
    class MaskBankCardTests {

        @Test
        @DisplayName("标准19位卡号 - 保留前4后4，中间用10个*替代")
        void maskBankCard_standard_shouldMaskMiddle() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        @DisplayName("不足10位 - 低于阈值，原样返回")
        void maskBankCard_shorterThan10_shouldReturnAsIs() {
            assertEquals("123456789", DataMaskingUtil.maskBankCard("123456789"));
        }

        @Test
        @DisplayName("null输入 - 原样返回")
        void maskBankCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }
    }

    @Nested
    @DisplayName("地址脱敏 maskAddress")
    class MaskAddressTests {

        @Test
        @DisplayName("含'市'分隔符 - 保留到分隔符后一位并追加***")
        void maskAddress_withShiSeparator_shouldTruncateAfterSeparator() {
            // "区" 优先匹配，位于 index 6，保留到 index+2=8，即 "上海市浦东新区张"
            String result = DataMaskingUtil.maskAddress("上海市浦东新区张江路123号");
            assertEquals("上海市浦东新区张***", result);
        }

        @Test
        @DisplayName("含'区'分隔符 - 区优先于市匹配，保留到区后一位")
        void maskAddress_withQuSeparator_shouldTruncateAfterQu() {
            // "区" 位于 index 5，保留到 index+2=7，即 "北京市朝阳区建"
            String result = DataMaskingUtil.maskAddress("北京市朝阳区建国路1号");
            assertEquals("北京市朝阳区建***", result);
        }

        @Test
        @DisplayName("无分隔符且长度超过6 - 仅保留前6位")
        void maskAddress_noSeparatorLong_shouldKeepFirst6() {
            assertEquals("ABCDEF***", DataMaskingUtil.maskAddress("ABCDEFGHIJ"));
        }

        @Test
        @DisplayName("无分隔符且长度不超过6 - 原样返回")
        void maskAddress_noSeparatorShort_shouldReturnAsIs() {
            assertEquals("ABC", DataMaskingUtil.maskAddress("ABC"));
        }

        @Test
        @DisplayName("null输入 - 原样返回")
        void maskAddress_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskAddress(null));
        }

        @Test
        @DisplayName("空字符串 - 原样返回")
        void maskAddress_empty_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }
    }
}
