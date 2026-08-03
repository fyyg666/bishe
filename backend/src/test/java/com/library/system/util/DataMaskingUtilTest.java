package com.library.system.util;

import com.fasterxml.jackson.core.JsonGenerator;
import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * DataMaskingUtil 单元测试
 *
 * <p>该工具类通过 {@link com.fasterxml.jackson.databind.annotation.JsonSerialize}
 * 注解在 {@link com.library.system.entity.User} 等实体的 JSON 输出中被广泛使用，
 * 任何脱敏规则的回归都会直接泄露用户隐私数据。本测试锁定每种脱敏函数的边界行为。</p>
 */
@DisplayName("DataMaskingUtil 数据脱敏测试")
class DataMaskingUtilTest extends BaseTest {

    // ==================== maskPhone ====================

    @Nested
    @DisplayName("maskPhone - 手机号脱敏")
    class MaskPhoneTests {

        @Test
        @DisplayName("标准 11 位手机号应保留前 3 后 4，中间替换为 ****")
        void standardPhone() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        @DisplayName("null 入参应原样返回 null")
        void nullPhone() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        @DisplayName("长度小于 7 应原样返回（不足以安全脱敏）")
        void tooShortPhone() {
            assertEquals("123456", DataMaskingUtil.maskPhone("123456"));
        }

        @Test
        @DisplayName("长度刚好 7 应触发脱敏（边界值）")
        void boundaryLength7() {
            // 长度 7：前 3 + **** + 后 4（首尾不重叠）
            String masked = DataMaskingUtil.maskPhone("1234567");
            assertEquals("123****4567", masked);
            assertFalse(masked.contains("1234567"), "原始 7 位串不应完整出现在结果中");
        }
    }

    // ==================== maskEmail ====================

    @Nested
    @DisplayName("maskEmail - 邮箱脱敏")
    class MaskEmailTests {

        @Test
        @DisplayName("标准邮箱应保留用户名首尾字符")
        void standardEmail() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        @DisplayName("null 入参应原样返回")
        void nullEmail() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        @DisplayName("不含 @ 的字符串应原样返回")
        void noAtSign() {
            assertEquals("notanemail", DataMaskingUtil.maskEmail("notanemail"));
        }

        @Test
        @DisplayName("空用户名（@domain）应原样返回")
        void emptyUsername() {
            assertEquals("@example.com", DataMaskingUtil.maskEmail("@example.com"));
        }

        @Test
        @DisplayName("单字符用户名应保留该字符 + ***")
        void singleCharUsername() {
            assertEquals("a***@example.com", DataMaskingUtil.maskEmail("a@example.com"));
        }
    }

    // ==================== maskIdCard ====================

    @Nested
    @DisplayName("maskIdCard - 身份证脱敏")
    class MaskIdCardTests {

        @Test
        @DisplayName("标准 18 位身份证应保留前 3 后 4")
        void standardIdCard() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        @DisplayName("null 应原样返回")
        void nullIdCard() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }

        @Test
        @DisplayName("长度小于 10 应原样返回")
        void tooShortIdCard() {
            assertEquals("123456789", DataMaskingUtil.maskIdCard("123456789"));
        }

        @Test
        @DisplayName("长度刚好 10 应触发脱敏（边界值）")
        void boundaryLength10() {
            String masked = DataMaskingUtil.maskIdCard("1234567890");
            assertEquals("123***********7890", masked);
            assertFalse(masked.contains("1234567890"));
        }
    }

    // ==================== maskPassword ====================

    @Nested
    @DisplayName("maskPassword - 密码脱敏")
    class MaskPasswordTests {

        @Test
        @DisplayName("任意密码应统一替换为 ******")
        void anyPassword() {
            assertEquals("******", DataMaskingUtil.maskPassword("superSecret123!"));
        }

        @Test
        @DisplayName("null 应原样返回")
        void nullPassword() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }

        @Test
        @DisplayName("空密码也应替换为 ******")
        void emptyPassword() {
            assertEquals("******", DataMaskingUtil.maskPassword(""));
        }
    }

    // ==================== maskName ====================

    @Nested
    @DisplayName("maskName - 姓名脱敏")
    class MaskNameTests {

        @Test
        @DisplayName("两字姓名应保留首字，末字替换为 *")
        void twoCharName() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("多字姓名应保留首尾字符")
        void multiCharName() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
        }

        @Test
        @DisplayName("单字姓名应原样返回")
        void singleCharName() {
            assertEquals("李", DataMaskingUtil.maskName("李"));
        }

        @Test
        @DisplayName("null 应原样返回")
        void nullName() {
            assertNull(DataMaskingUtil.maskName(null));
        }

        @Test
        @DisplayName("空串应原样返回")
        void emptyName() {
            assertEquals("", DataMaskingUtil.maskName(""));
        }
    }

    // ==================== maskBankCard ====================

    @Nested
    @DisplayName("maskBankCard - 银行卡脱敏")
    class MaskBankCardTests {

        @Test
        @DisplayName("标准 19 位银行卡应保留前 4 后 4")
        void standardBankCard() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        @DisplayName("null 应原样返回")
        void nullBankCard() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }

        @Test
        @DisplayName("长度小于 10 应原样返回")
        void tooShortBankCard() {
            assertEquals("123456789", DataMaskingUtil.maskBankCard("123456789"));
        }
    }

    // ==================== maskAddress ====================

    @Nested
    @DisplayName("maskAddress - 地址脱敏")
    class MaskAddressTests {

        @Test
        @DisplayName("含 '区' 的地址应保留至区后一位并追加 ***")
        void addressWithDistrict() {
            // "区" 位于 index 6，keepIndex = min(8, length) = 8，输出前 8 字符 + ***
            // 代码语义为：保留分隔符"区"及其后一位字符（这里为"张"）
            assertEquals("上海市浦东新区张***", DataMaskingUtil.maskAddress("上海市浦东新区张江路123号"));
        }

        @Test
        @DisplayName("含 '县' 的地址应保留至县后一位")
        void addressWithCounty() {
            // "密云县" 中 "县" 在 index 2，keepIndex = min(4, 7) = 4，输出前 4 字符 + ***
            // 即保留"密云县"及其后一位"某"
            assertEquals("密云县某***", DataMaskingUtil.maskAddress("密云县某镇某村"));
        }

        @Test
        @DisplayName("仅含 '市' 的地址应使用市作为分隔")
        void addressWithCityOnly() {
            // "市" 在 index 2，keepIndex = min(4, length)
            assertEquals("上海市浦***", DataMaskingUtil.maskAddress("上海市浦东大道100号"));
        }

        @Test
        @DisplayName("null 应原样返回")
        void nullAddress() {
            assertNull(DataMaskingUtil.maskAddress(null));
        }

        @Test
        @DisplayName("空串应原样返回")
        void emptyAddress() {
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }

        @Test
        @DisplayName("无分隔符且长度 > 6 应只保留前 6 字符")
        void noSeparatorLongAddress() {
            assertEquals("abcdef***", DataMaskingUtil.maskAddress("abcdefghij"));
        }

        @Test
        @DisplayName("无分隔符且长度 <= 6 应原样返回")
        void noSeparatorShortAddress() {
            assertEquals("abc", DataMaskingUtil.maskAddress("abc"));
        }
    }

    // ==================== Jackson 序列化器委托 ====================

    @Nested
    @DisplayName("Jackson 序列化器 - 应正确委托给对应脱敏函数")
    class SerializerDelegationTests {

        @Test
        @DisplayName("PhoneSerializer 应委托 maskPhone")
        void phoneSerializer() throws Exception {
            JsonGenerator gen = mock(JsonGenerator.class);
            new DataMaskingUtil.PhoneSerializer().serialize("13812345678", gen, null);
            verify(gen).writeString("138****5678");
        }

        @Test
        @DisplayName("EmailSerializer 应委托 maskEmail")
        void emailSerializer() throws Exception {
            JsonGenerator gen = mock(JsonGenerator.class);
            new DataMaskingUtil.EmailSerializer().serialize("test@example.com", gen, null);
            verify(gen).writeString("t***t@example.com");
        }

        @Test
        @DisplayName("IdCardSerializer 应委托 maskIdCard")
        void idCardSerializer() throws Exception {
            JsonGenerator gen = mock(JsonGenerator.class);
            new DataMaskingUtil.IdCardSerializer()
                    .serialize("310101199001011234", gen, null);
            verify(gen).writeString("310***********1234");
        }

        @Test
        @DisplayName("PasswordSerializer 应委托 maskPassword")
        void passwordSerializer() throws Exception {
            JsonGenerator gen = mock(JsonGenerator.class);
            new DataMaskingUtil.PasswordSerializer().serialize("anyPwd", gen, null);
            verify(gen).writeString("******");
        }

        @Test
        @DisplayName("NameSerializer 应委托 maskName")
        void nameSerializer() throws Exception {
            JsonGenerator gen = mock(JsonGenerator.class);
            new DataMaskingUtil.NameSerializer().serialize("张三", gen, null);
            verify(gen).writeString("张*");
        }

        @Test
        @DisplayName("BankCardSerializer 应委托 maskBankCard")
        void bankCardSerializer() throws Exception {
            JsonGenerator gen = mock(JsonGenerator.class);
            new DataMaskingUtil.BankCardSerializer()
                    .serialize("6222021234567890123", gen, null);
            verify(gen).writeString("6222**********0123");
        }

        @Test
        @DisplayName("null 值经序列化器应原样写出 null")
        void nullValueThroughSerializer() throws Exception {
            JsonGenerator gen = mock(JsonGenerator.class);
            new DataMaskingUtil.PhoneSerializer().serialize(null, gen, null);
            verify(gen).writeString((String) null);
        }
    }
}
