package com.library.system.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * DataMaskingUtil 数据脱敏工具的单元测试。
 * <p>
 * 脱敏逻辑直接关系到敏感信息(手机号/身份证/银行卡/地址)的泄露风险，
 * 且每个 mask 方法都包含大量边界条件(长度阈值、null、单字符、分隔符位置等)，
 * 任何回归都可能导致敏感数据未脱敏直接返回前端。
 * </p>
 */
@DisplayName("DataMaskingUtil 数据脱敏工具测试")
class DataMaskingUtilTest {

    @Nested
    @DisplayName("maskPhone 手机号脱敏")
    class MaskPhone {

        @Test
        @DisplayName("标准11位手机号 - 保留前3后4")
        void standard() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        @DisplayName("null - 原样返回")
        void null_returnsNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        @DisplayName("短于7位 - 原样返回不脱敏")
        void short_returnsAsIs() {
            assertEquals("12345", DataMaskingUtil.maskPhone("12345"));
        }

        @Test
        @DisplayName("恰好7位 - 触发脱敏")
        void exactly7_masks() {
            assertEquals("123****4567", DataMaskingUtil.maskPhone("1234567"));
        }

        @Test
        @DisplayName("含国际区号 - 按长度规则脱敏")
        void international_masksByLength() {
            // 长度13, 保留前3后4
            assertEquals("+86****5678", DataMaskingUtil.maskPhone("+8613812345678"));
        }
    }

    @Nested
    @DisplayName("maskEmail 邮箱脱敏")
    class MaskEmail {

        @Test
        @DisplayName("标准邮箱 - 保留用户名首尾字符")
        void standard() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        @DisplayName("单字符用户名 - 仅保留首字符")
        void singleCharUser() {
            assertEquals("a***@example.com", DataMaskingUtil.maskEmail("a@example.com"));
        }

        @Test
        @DisplayName("两字符用户名 - 保留首尾")
        void twoCharUser() {
            assertEquals("a***b@example.com", DataMaskingUtil.maskEmail("ab@example.com"));
        }

        @Test
        @DisplayName("null - 原样返回")
        void null_returnsNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        @DisplayName("无@符号 - 原样返回")
        void noAt_returnsAsIs() {
            assertEquals("notanemail", DataMaskingUtil.maskEmail("notanemail"));
        }

        @Test
        @DisplayName("空用户名(@在首位) - 原样返回")
        void emptyUser_returnsAsIs() {
            assertEquals("@example.com", DataMaskingUtil.maskEmail("@example.com"));
        }
    }

    @Nested
    @DisplayName("maskIdCard 身份证脱敏")
    class MaskIdCard {

        @Test
        @DisplayName("18位身份证 - 保留前3后4")
        void standard18() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        @DisplayName("15位老身份证 - 同样脱敏规则")
        void oldFormat15() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310900110001234"));
        }

        @Test
        @DisplayName("null - 原样返回")
        void null_returnsNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }

        @Test
        @DisplayName("短于10位 - 原样返回")
        void short_returnsAsIs() {
            assertEquals("12345", DataMaskingUtil.maskIdCard("12345"));
        }
    }

    @Nested
    @DisplayName("maskPassword 密码脱敏")
    class MaskPassword {

        @Test
        @DisplayName("任意密码 - 固定替换为******")
        void standard() {
            assertEquals("******", DataMaskingUtil.maskPassword("mySecret123!"));
        }

        @Test
        @DisplayName("null - 原样返回")
        void null_returnsNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }

        @Test
        @DisplayName("空字符串 - 也替换为******")
        void empty_alsoMasked() {
            assertEquals("******", DataMaskingUtil.maskPassword(""));
        }
    }

    @Nested
    @DisplayName("maskName 姓名脱敏")
    class MaskName {

        @Test
        @DisplayName("两字姓名 - 保留首字")
        void twoChar() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("三字姓名 - 保留首尾")
        void threeChar() {
            assertEquals("张*三", DataMaskingUtil.maskName("张小三"));
        }

        @Test
        @DisplayName("四字姓名 - 保留首尾")
        void fourChar() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
        }

        @Test
        @DisplayName("单字姓名 - 原样返回")
        void singleChar() {
            assertEquals("张", DataMaskingUtil.maskName("张"));
        }

        @Test
        @DisplayName("null - 原样返回")
        void null_returnsNull() {
            assertNull(DataMaskingUtil.maskName(null));
        }

        @Test
        @DisplayName("空字符串 - 原样返回")
        void empty_returnsAsIs() {
            assertEquals("", DataMaskingUtil.maskName(""));
        }
    }

    @Nested
    @DisplayName("maskBankCard 银行卡脱敏")
    class MaskBankCard {

        @Test
        @DisplayName("19位卡号 - 保留前4后4")
        void standard19() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        @DisplayName("null - 原样返回")
        void null_returnsNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }

        @Test
        @DisplayName("短于10位 - 原样返回")
        void short_returnsAsIs() {
            assertEquals("12345", DataMaskingUtil.maskBankCard("12345"));
        }
    }

    @Nested
    @DisplayName("maskAddress 地址脱敏")
    class MaskAddress {

        @Test
        @DisplayName("含'区' - 保留到区后一位")
        void withDistrict() {
            // 区在index 6, keepIndex=min(6+2,14)=8
            assertEquals("上海市浦东新区张***", DataMaskingUtil.maskAddress("上海市浦东新区张江路123号"));
        }

        @Test
        @DisplayName("含'县' - 保留到县后一位")
        void withCounty() {
            // 县在index 8, keepIndex=min(8+2,12)=10 => 保留10个字符(含县+1位)
            assertEquals("河南省郑州市中牟县万***", DataMaskingUtil.maskAddress("河南省郑州市中牟县万洪路"));
        }

        @Test
        @DisplayName("含'市' - 保留到市后一位")
        void withCity() {
            // 市在index 2, keepIndex=min(2+2,10)=4
            assertEquals("上海市张***", DataMaskingUtil.maskAddress("上海市张江路123号"));
        }

        @Test
        @DisplayName("区分隔符在末尾 - 跳过该分隔符,回退到市")
        void districtAtEnd_fallsBackToCity() {
            // "北京市朝阳区" 长6, 区在index5, 5+1=6 不<6, 跳过; 市在index2
            assertEquals("北京市朝***", DataMaskingUtil.maskAddress("北京市朝阳区"));
        }

        @Test
        @DisplayName("无分隔符的长地址 - 保留前6位")
        void noSeparatorLong() {
            assertEquals("ABCDEF***", DataMaskingUtil.maskAddress("ABCDEFGH123456"));
        }

        @Test
        @DisplayName("无分隔符的短地址(<=6) - 原样返回")
        void noSeparatorShort_returnsAsIs() {
            assertEquals("ABC", DataMaskingUtil.maskAddress("ABC"));
        }

        @Test
        @DisplayName("null - 原样返回")
        void null_returnsNull() {
            assertNull(DataMaskingUtil.maskAddress(null));
        }

        @Test
        @DisplayName("空字符串 - 原样返回")
        void empty_returnsAsIs() {
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }
    }
}
