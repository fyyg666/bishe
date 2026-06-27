package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * DataMaskingUtil 单元测试
 * <p>
 * 数据脱敏工具通过 7 个 Jackson 序列化器在每次 API 响应序列化时运行，
 * 直接决定读者手机号/邮箱/身份证/银行卡等 PII 是否被正确遮蔽。
 * 此前零覆盖：任何 null/长度边界分支的回归都会静默泄露 PII。
 * 本测试覆盖每个 mask 方法的 null、过短、边界长度等分支。
 */
@DisplayName("DataMaskingUtil 单元测试")
class DataMaskingUtilTest extends BaseTest {

    @Nested
    @DisplayName("maskPhone 手机号脱敏")
    class MaskPhoneTests {

        @Test
        @DisplayName("标准 11 位手机号应保留前 3 后 4，中间用 **** 替换")
        void standard11Digits_shouldMaskMiddle() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        @DisplayName("null 应原样返回")
        void null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        @DisplayName("长度小于 7 应原样返回（不脱敏）")
        void shorterThan7_shouldReturnAsIs() {
            assertEquals("12345", DataMaskingUtil.maskPhone("12345"));
            assertEquals("123456", DataMaskingUtil.maskPhone("123456"));
        }

        @Test
        @DisplayName("恰好 7 位应脱敏（覆盖 < 7 边界）")
        void exactly7_shouldMask() {
            String masked = DataMaskingUtil.maskPhone("1234567");
            assertEquals("123****4567", masked);
        }
    }

    @Nested
    @DisplayName("maskEmail 邮箱脱敏")
    class MaskEmailTests {

        @Test
        @DisplayName("标准邮箱应保留用户名首尾字符")
        void standardEmail_shouldKeepFirstAndLast() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        @DisplayName("null 或不含 @ 应原样返回")
        void nullOrNoAt_shouldReturnAsIs() {
            assertNull(DataMaskingUtil.maskEmail(null));
            assertEquals("notanemail", DataMaskingUtil.maskEmail("notanemail"));
        }

        @Test
        @DisplayName("用户名为单字符时应直接保留并加 ***")
        void singleCharUsername_shouldKeepAsIs() {
            assertEquals("a***@example.com", DataMaskingUtil.maskEmail("a@example.com"));
        }

        @Test
        @DisplayName("空用户名（@ 开头）应原样返回")
        void emptyUsername_shouldReturnAsIs() {
            assertEquals("@example.com", DataMaskingUtil.maskEmail("@example.com"));
        }
    }

    @Nested
    @DisplayName("maskIdCard 身份证脱敏")
    class MaskIdCardTests {

        @Test
        @DisplayName("18 位身份证应保留前 3 后 4")
        void standard18Chars_shouldMask() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        @DisplayName("null 或长度小于 10 应原样返回")
        void nullOrShort_shouldReturnAsIs() {
            assertNull(DataMaskingUtil.maskIdCard(null));
            assertEquals("12345", DataMaskingUtil.maskIdCard("12345"));
        }

        @Test
        @DisplayName("恰好 10 位应脱敏（覆盖 < 10 边界）")
        void exactly10_shouldMask() {
            assertEquals("123***********0123", DataMaskingUtil.maskIdCard("1234560123"));
        }
    }

    @Nested
    @DisplayName("maskPassword 密码脱敏")
    class MaskPasswordTests {

        @Test
        @DisplayName("任意密码都应被替换为固定 ******")
        void anyPassword_shouldBeFixedMask() {
            assertEquals("******", DataMaskingUtil.maskPassword("superSecret123!"));
            assertEquals("******", DataMaskingUtil.maskPassword("a"));
        }

        @Test
        @DisplayName("null 应返回 null")
        void null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }
    }

    @Nested
    @DisplayName("maskName 姓名脱敏")
    class MaskNameTests {

        @Test
        @DisplayName("两字姓名应保留首字")
        void twoCharName_shouldKeepFirst() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("三字及以上姓名应保留首尾")
        void longName_shouldKeepFirstAndLast() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
            assertEquals("李*四", DataMaskingUtil.maskName("李子四"));
        }

        @Test
        @DisplayName("单字姓名应原样返回")
        void singleCharName_shouldReturnAsIs() {
            assertEquals("张", DataMaskingUtil.maskName("张"));
        }

        @Test
        @DisplayName("null 或空字符串应原样返回")
        void nullOrEmpty_shouldReturnAsIs() {
            assertNull(DataMaskingUtil.maskName(null));
            assertEquals("", DataMaskingUtil.maskName(""));
        }
    }

    @Nested
    @DisplayName("maskBankCard 银行卡脱敏")
    class MaskBankCardTests {

        @Test
        @DisplayName("19 位银行卡应保留前 4 后 4")
        void standard19Digits_shouldMask() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        @DisplayName("null 或长度小于 10 应原样返回")
        void nullOrShort_shouldReturnAsIs() {
            assertNull(DataMaskingUtil.maskBankCard(null));
            assertEquals("12345", DataMaskingUtil.maskBankCard("12345"));
        }
    }

    @Nested
    @DisplayName("maskAddress 地址脱敏")
    class MaskAddressTests {

        @Test
        @DisplayName("含“区”的地址应保留到“区”后一位（区优先于市匹配）")
        void addressWithDistrict_shouldTruncate() {
            // “区”位于 index 6，keepIndex = 8 -> 保留 “上海市浦东新区张”
            String masked = DataMaskingUtil.maskAddress("上海市浦东新区张江路123号");
            assertEquals("上海市浦东新区张***", masked);
        }

        @Test
        @DisplayName("含“县”的地址应保留到“县”后一位")
        void addressWithCounty_shouldTruncate() {
            assertEquals("某某县某***", DataMaskingUtil.maskAddress("某某县某镇某村"));
        }

        @Test
        @DisplayName("仅含“市”（无区/县）的地址应保留到“市”后一位")
        void addressWithCityOnly_shouldTruncate() {
            assertEquals("上海市外***", DataMaskingUtil.maskAddress("上海市外滩"));
        }

        @Test
        @DisplayName("无分隔符且长度大于 6 应只保留前 6 位")
        void noSeparator_shouldKeepFirst6() {
            assertEquals("ABCDEF***", DataMaskingUtil.maskAddress("ABCDEFGH"));
        }

        @Test
        @DisplayName("无分隔符且长度不超过 6 应原样返回")
        void noSeparatorShort_shouldReturnAsIs() {
            assertEquals("ABC", DataMaskingUtil.maskAddress("ABC"));
        }

        @Test
        @DisplayName("null 或空应原样返回")
        void nullOrEmpty_shouldReturnAsIs() {
            assertNull(DataMaskingUtil.maskAddress(null));
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }
    }
}
