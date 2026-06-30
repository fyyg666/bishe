package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * DataMaskingUtil 单元测试
 * <p>
 * 该工具通过 {@code @JsonSerialize} 注解被 {@code User} 实体广泛使用，
 * 对手机号、邮箱、身份证、姓名、银行卡、地址等 PII 字段进行脱敏。
 * 一旦脱敏逻辑回归，将直接导致敏感信息泄露或正常数据被破坏。
 * </p>
 */
@DisplayName("DataMaskingUtil 数据脱敏工具单元测试")
class DataMaskingUtilTest extends BaseTest {

    @Nested
    @DisplayName("maskPhone 手机号脱敏")
    class MaskPhoneTest {

        @Test
        @DisplayName("标准11位手机号应保留前3后4，中间用****替代")
        void standardPhone_shouldMaskMiddle() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        @DisplayName("长度小于7的手机号不进行脱敏，原样返回")
        void shortPhone_shouldReturnAsIs() {
            assertEquals("12345", DataMaskingUtil.maskPhone("12345"));
            assertEquals("123456", DataMaskingUtil.maskPhone("123456"));
        }

        @Test
        @DisplayName("长度恰好7的手机号应进行脱敏")
        void phoneLength7_shouldMask() {
            // 长度7: 前3 + **** + 后4(从 index 3 开始)
            String masked = DataMaskingUtil.maskPhone("1234567");
            assertEquals("123****4567", masked);
        }

        @Test
        @DisplayName("null 手机号应返回 null")
        void nullPhone_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        @DisplayName("带国际区号的手机号同样按前3后4脱敏")
        void phoneWithCountryCode_shouldStillMaskByPosition() {
            // 验证脱敏按字符位置处理，不依赖具体手机号格式
            assertEquals("861****5678", DataMaskingUtil.maskPhone("8612345678"));
        }
    }

    @Nested
    @DisplayName("maskEmail 邮箱脱敏")
    class MaskEmailTest {

        @Test
        @DisplayName("标准邮箱应保留用户名首尾字符，中间用***替代")
        void standardEmail_shouldMaskUsername() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        @DisplayName("单字符用户名应保留并追加***")
        void singleCharUsername_shouldKeepCharAndAppendStars() {
            assertEquals("a***@example.com", DataMaskingUtil.maskEmail("a@example.com"));
        }

        @Test
        @DisplayName("双字符用户名应保留首尾，中间***（首尾相同字符）")
        void twoCharUsername_shouldKeepBothEnds() {
            assertEquals("a***b@example.com", DataMaskingUtil.maskEmail("ab@example.com"));
        }

        @Test
        @DisplayName("null 邮箱应返回 null")
        void nullEmail_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        @DisplayName("不含@的字符串不应被当作邮箱脱敏，原样返回")
        void emailWithoutAt_shouldReturnAsIs() {
            String raw = "notanemail";
            assertEquals(raw, DataMaskingUtil.maskEmail(raw));
        }

        @Test
        @DisplayName("空用户名（@前为空）不应被脱敏，原样返回")
        void emptyUsername_shouldReturnAsIs() {
            String raw = "@example.com";
            assertEquals(raw, DataMaskingUtil.maskEmail(raw));
        }

        @Test
        @DisplayName("多@符号的非法邮箱原样返回，避免误判")
        void multipleAtSigns_shouldReturnAsIs() {
            // "a@b@example.com".split("@") = ["a","b","example.com"]，长度3，不应误脱敏
            String raw = "a@b@example.com";
            assertEquals(raw, DataMaskingUtil.maskEmail(raw));
        }
    }

    @Nested
    @DisplayName("maskIdCard 身份证脱敏")
    class MaskIdCardTest {

        @Test
        @DisplayName("18位身份证应保留前3后4，中间用11个*替代")
        void standardIdCard_shouldMaskMiddle() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        @DisplayName("长度小于10的身份证号原样返回")
        void shortIdCard_shouldReturnAsIs() {
            assertEquals("12345", DataMaskingUtil.maskIdCard("12345"));
            assertEquals("123456789", DataMaskingUtil.maskIdCard("123456789"));
        }

        @Test
        @DisplayName("长度恰好10的身份证号应进行脱敏")
        void idCardLength10_shouldMask() {
            // 长度10: 前3 + 11个* + 后4(substring(6)="7890")
            assertEquals("310***********7890", DataMaskingUtil.maskIdCard("3104567890"));
        }

        @Test
        @DisplayName("null 身份证号应返回 null")
        void nullIdCard_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }

        @Test
        @DisplayName("带末尾X的18位身份证号同样应被脱敏")
        void idCardWithX_shouldStillMaskByPosition() {
            String masked = DataMaskingUtil.maskIdCard("31010119900101123X");
            // 长度18，前3 + 11个* + 后4(substring(14)="123X")
            assertEquals("310***********123X", masked);
        }
    }

    @Nested
    @DisplayName("maskPassword 密码脱敏")
    class MaskPasswordTest {

        @Test
        @DisplayName("任何非空密码都应被替换为固定6个*")
        void anyPassword_shouldBeReplacedWithFixedStars() {
            assertEquals("******", DataMaskingUtil.maskPassword("short"));
            assertEquals("******", DataMaskingUtil.maskPassword("a-very-long-and-complex-password-123!"));
            assertEquals("******", DataMaskingUtil.maskPassword(" "));
        }

        @Test
        @DisplayName("null 密码应返回 null，避免NPE")
        void nullPassword_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }

        @Test
        @DisplayName("空字符串密码应同样被替换为******")
        void emptyPassword_shouldBeReplacedWithStars() {
            assertEquals("******", DataMaskingUtil.maskPassword(""));
        }
    }

    @Nested
    @DisplayName("maskName 姓名脱敏")
    class MaskNameTest {

        @Test
        @DisplayName("两字姓名应保留首字，第二字用*替代")
        void twoCharName_shouldKeepFirstAndMaskSecond() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("三字及以上姓名应保留首尾字符，中间用单个*替代")
        void longName_shouldKeepBothEnds() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
            assertEquals("诸*亮", DataMaskingUtil.maskName("诸葛亮")); // 3字: charAt(0)+"*"+charAt(2)
        }

        @Test
        @DisplayName("单字姓名不脱敏，原样返回")
        void singleCharName_shouldReturnAsIs() {
            assertEquals("张", DataMaskingUtil.maskName("张"));
        }

        @Test
        @DisplayName("null 姓名应返回 null")
        void nullName_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskName(null));
        }

        @Test
        @DisplayName("空字符串姓名应原样返回")
        void emptyName_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskName(""));
        }

        @Test
        @DisplayName("两字姓名应保留首字、用*替代第二字；三字姓名保留首尾")
        void twoAndThreeCharName_branchCoverage() {
            // 2字走 length==2 分支: charAt(0) + "*" (无尾字符)
            assertEquals("欧*", DataMaskingUtil.maskName("欧亮"));
            // 3字走 length>2 分支: charAt(0) + "*" + charAt(2)
            assertEquals("a*c", DataMaskingUtil.maskName("abc"));
        }
    }

    @Nested
    @DisplayName("maskBankCard 银行卡脱敏")
    class MaskBankCardTest {

        @Test
        @DisplayName("标准19位银行卡应保留前4后4，中间用10个*替代")
        void standardBankCard_shouldMaskMiddle() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        @DisplayName("长度小于10的银行卡号原样返回")
        void shortBankCard_shouldReturnAsIs() {
            assertEquals("1234", DataMaskingUtil.maskBankCard("1234"));
            assertEquals("123456789", DataMaskingUtil.maskBankCard("123456789"));
        }

        @Test
        @DisplayName("长度恰好10的银行卡号应进行脱敏")
        void bankCardLength10_shouldMask() {
            // 长度10: 前4 + 10个* + 后4(substring(6)="6789")
            assertEquals("6222**********6789", DataMaskingUtil.maskBankCard("6222456789"));
        }

        @Test
        @DisplayName("null 银行卡号应返回 null")
        void nullBankCard_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }
    }

    @Nested
    @DisplayName("maskAddress 地址脱敏")
    class MaskAddressTest {

        @Test
        @DisplayName("含'区'的地址应保留到区后一位（含分隔符+1字符），其余用***替代")
        void addressWithDistrict_shouldKeepUpToCharAfterDistrict() {
            // 区在index=6；keepIndex=min(6+2,14)=8 -> substring(0,8)="上海市浦东新区张"
            String masked = DataMaskingUtil.maskAddress("上海市浦东新区张江路123号");
            assertEquals("上海市浦东新区张***", masked);
        }

        @Test
        @DisplayName("含'县'的地址应保留到县后一位")
        void addressWithCounty_shouldKeepUpToCharAfterCounty() {
            // 县在index=5；keepIndex=7 -> substring(0,7)="某某省某某县长"
            String masked = DataMaskingUtil.maskAddress("某某省某某县长安路1号");
            assertEquals("某某省某某县长***", masked);
        }

        @Test
        @DisplayName("含'市'的地址应保留到市后一位（注意：区/县优先于市被匹配）")
        void addressWithCity_shouldKeepUpToCharAfterFirstMatchedSeparator() {
            // 分隔符遍历顺序为 [区, 县, 市]；本串含'区'在index=5，命中后直接返回
            // keepIndex=min(5+2,10)=7 -> substring(0,7)="北京市朝阳区国"
            String masked = DataMaskingUtil.maskAddress("北京市朝阳区国贸大厦");
            assertEquals("北京市朝阳区国***", masked);
        }

        @Test
        @DisplayName("仅含'市'的地址应保留到市后一位")
        void addressWithOnlyCity_shouldKeepUpToCharAfterCity() {
            // 市在index=2；keepIndex=min(4,9)=4 -> substring(0,4)="北京市中"
            String masked = DataMaskingUtil.maskAddress("北京市中心商务区");
            assertEquals("北京市中***", masked);
        }

        @Test
        @DisplayName("无分隔符且长度超过6的地址只保留前6字符")
        void addressWithoutSeparator_shouldKeepFirst6() {
            assertEquals("ABCDEF***", DataMaskingUtil.maskAddress("ABCDEFGHabcdefgh"));
        }

        @Test
        @DisplayName("无分隔符且长度不超过6的地址原样返回")
        void shortAddressWithoutSeparator_shouldReturnAsIs() {
            assertEquals("abc", DataMaskingUtil.maskAddress("abc"));
            assertEquals("abcdef", DataMaskingUtil.maskAddress("abcdef"));
        }

        @Test
        @DisplayName("null 地址应返回 null")
        void nullAddress_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskAddress(null));
        }

        @Test
        @DisplayName("空字符串地址应原样返回")
        void emptyAddress_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }

        @Test
        @DisplayName("分隔符恰在末尾时不应越界，原样返回")
        void separatorAtEnd_shouldNotMaskAndReturnAsIs() {
            // "上海市" -> '市' 在 index 2，但 index+1 == 3 == length，所以不会进入保留分支
            // 继续查找其他分隔符均不命中，最终因长度不>6而原样返回
            String raw = "上海市";
            assertEquals(raw, DataMaskingUtil.maskAddress(raw));
        }
    }
}
