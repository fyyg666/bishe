package com.library.system.util;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 数据脱敏工具类单元测试
 * <p>
 * DataMaskingUtil 通过 Jackson 序列化器被 {@code User.phone/email} 等敏感字段全局引用，
 * 任何脱敏逻辑回归都会直接导致隐私数据泄漏（脱敏失效）或正常数据被破坏（过度脱敏）。
 * 本测试锁定每种脱敏函数的边界与极端输入行为，作为回归安全网。
 */
@DisplayName("DataMaskingUtil 数据脱敏 — 边界与极端输入")
class DataMaskingUtilTest extends BaseTest {

    // ==================== 手机号脱敏 ====================
    @Nested
    @DisplayName("maskPhone 手机号脱敏")
    class MaskPhone {

        @Test
        @DisplayName("标准11位手机号：保留前3后4，中间替换为****")
        void maskPhone_standard11Digits() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        @DisplayName("刚好7位（边界）：应执行脱敏")
        void maskPhone_exactly7Chars_shouldMask() {
            // length=7 不满足 "< 7"，走脱敏分支：前3 + **** + 后4 = 3+4+4=11 字符
            assertEquals("123****4567", DataMaskingUtil.maskPhone("1234567"));
        }

        @Test
        @DisplayName("不足7位（边界）：原样返回，避免截断越界")
        void maskPhone_shorterThan7_returnAsIs() {
            assertEquals("123456", DataMaskingUtil.maskPhone("123456"));
        }

        @Test
        @DisplayName("null 输入：原样返回 null")
        void maskPhone_null_returnNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        @DisplayName("超长号码：仍只保留前3后4")
        void maskPhone_longInput() {
            assertEquals("138****9012", DataMaskingUtil.maskPhone("138123456789012"));
        }
    }

    // ==================== 邮箱脱敏 ====================
    @Nested
    @DisplayName("maskEmail 邮箱脱敏")
    class MaskEmail {

        @Test
        @DisplayName("标准邮箱：保留用户名首尾，中间替换为***")
        void maskEmail_standard() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        @DisplayName("单字符用户名：直接保留并追加***")
        void maskEmail_singleCharUsername() {
            assertEquals("a***@example.com", DataMaskingUtil.maskEmail("a@example.com"));
        }

        @Test
        @DisplayName("null 输入：原样返回")
        void maskEmail_null() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        @DisplayName("不含@：原样返回（无法判定用户名/域名）")
        void maskEmail_noAtSign_returnAsIs() {
            assertEquals("notanemail", DataMaskingUtil.maskEmail("notanemail"));
        }

        @Test
        @DisplayName("空用户名（@在前）：原样返回")
        void maskEmail_emptyUsername_returnAsIs() {
            assertEquals("@example.com", DataMaskingUtil.maskEmail("@example.com"));
        }

        @Test
        @DisplayName("多个@符号：原样返回，避免错误拆分")
        void maskEmail_multipleAtSigns_returnAsIs() {
            // "a@b@c".split("@") => ["a","b","c"]，长度!=2，原样返回
            assertEquals("a@b@c", DataMaskingUtil.maskEmail("a@b@c"));
        }
    }

    // ==================== 身份证脱敏 ====================
    @Nested
    @DisplayName("maskIdCard 身份证脱敏")
    class MaskIdCard {

        @Test
        @DisplayName("18位身份证：保留前3后4")
        void maskIdCard_standard18() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        @DisplayName("刚好10位（边界）：应执行脱敏")
        void maskIdCard_exactly10Chars_shouldMask() {
            assertEquals("123***********0123", DataMaskingUtil.maskIdCard("1234560123"));
        }

        @Test
        @DisplayName("不足10位（边界）：原样返回")
        void maskIdCard_shorterThan10_returnAsIs() {
            assertEquals("123456789", DataMaskingUtil.maskIdCard("123456789"));
        }

        @Test
        @DisplayName("null 输入：原样返回 null")
        void maskIdCard_null() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }
    }

    // ==================== 密码脱敏 ====================
    @Nested
    @DisplayName("maskPassword 密码脱敏")
    class MaskPassword {

        @Test
        @DisplayName("任意密码：统一替换为******")
        void maskPassword_anyValue() {
            assertEquals("******", DataMaskingUtil.maskPassword("superSecret123!"));
        }

        @Test
        @DisplayName("空密码：仍返回******（非null）")
        void maskPassword_emptyString() {
            assertEquals("******", DataMaskingUtil.maskPassword(""));
        }

        @Test
        @DisplayName("null 输入：返回 null")
        void maskPassword_null() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }
    }

    // ==================== 姓名脱敏 ====================
    @Nested
    @DisplayName("maskName 姓名脱敏")
    class MaskName {

        @Test
        @DisplayName("两字姓名：保留首字，末字替换为*")
        void maskName_twoChars() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("多字姓名：保留首尾，中间替换为*")
        void maskName_multiChars() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
        }

        @Test
        @DisplayName("单字姓名（边界）：原样返回")
        void maskName_singleChar_returnAsIs() {
            assertEquals("李", DataMaskingUtil.maskName("李"));
        }

        @Test
        @DisplayName("空字符串：原样返回")
        void maskName_emptyString() {
            assertEquals("", DataMaskingUtil.maskName(""));
        }

        @Test
        @DisplayName("null 输入：返回 null")
        void maskName_null() {
            assertNull(DataMaskingUtil.maskName(null));
        }
    }

    // ==================== 银行卡脱敏 ====================
    @Nested
    @DisplayName("maskBankCard 银行卡脱敏")
    class MaskBankCard {

        @Test
        @DisplayName("19位卡号：保留前4后4")
        void maskBankCard_standard19() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        @DisplayName("刚好10位（边界）：应执行脱敏")
        void maskBankCard_exactly10Chars_shouldMask() {
            assertEquals("1234**********7890", DataMaskingUtil.maskBankCard("1234567890"));
        }

        @Test
        @DisplayName("不足10位（边界）：原样返回")
        void maskBankCard_shorterThan10_returnAsIs() {
            assertEquals("123456789", DataMaskingUtil.maskBankCard("123456789"));
        }

        @Test
        @DisplayName("null 输入：返回 null")
        void maskBankCard_null() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }
    }

    // ==================== 地址脱敏 ====================
    @Nested
    @DisplayName("maskAddress 地址脱敏")
    class MaskAddress {

        @Test
        @DisplayName("含\"区\"的地址：按区截断并追加***")
        void maskAddress_withDistrict() {
            // "北京市朝阳区建国路" 中 "区" 位于 index=5，保留到 index+2=7
            assertEquals("北京市朝阳区建***", DataMaskingUtil.maskAddress("北京市朝阳区建国路"));
        }

        @Test
        @DisplayName("含\"县\"的地址：按县截断")
        void maskAddress_withCounty() {
            // "密云县某镇某村" 中 "县" 位于 index=2，保留到 index+2=4
            assertEquals("密云县某***", DataMaskingUtil.maskAddress("密云县某镇某村"));
        }

        @Test
        @DisplayName("仅含\"市\"且市在末尾：不截断（index+1 不小于 length）")
        void maskAddress_cityAtEnd_returnAsIs() {
            // "上海市" length=3, "市" at index=2, index+1=3 不 < 3，跳过；无其他分隔符；length<=6 原样返回
            assertEquals("上海市", DataMaskingUtil.maskAddress("上海市"));
        }

        @Test
        @DisplayName("无分隔符且长度>6：保留前6字符+***")
        void maskAddress_noSeparator_longEnough() {
            assertEquals("abcdef***", DataMaskingUtil.maskAddress("abcdefghijk"));
        }

        @Test
        @DisplayName("无分隔符且长度<=6：原样返回")
        void maskAddress_noSeparator_short_returnAsIs() {
            assertEquals("abc", DataMaskingUtil.maskAddress("abc"));
        }

        @Test
        @DisplayName("null 输入：返回 null")
        void maskAddress_null() {
            assertNull(DataMaskingUtil.maskAddress(null));
        }

        @Test
        @DisplayName("空字符串：原样返回")
        void maskAddress_empty() {
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }
    }

    // ==================== Jackson 序列化器集成 ====================
    @Nested
    @DisplayName("Jackson 序列化器自动脱敏")
    class SerializerIntegration {

        @Test
        @DisplayName("PhoneSerializer 序列化时自动脱敏手机号")
        void phoneSerializer_masksOnSerialize() throws Exception {
            SimpleModule module = new SimpleModule();
            module.addSerializer(String.class, new DataMaskingUtil.PhoneSerializer());
            ObjectMapper mapper = new ObjectMapper().registerModule(module);

            String json = mapper.writeValueAsString("13812345678");
            // Jackson 会用引号包裹字符串
            assertEquals("\"138****5678\"", json);
        }

        @Test
        @DisplayName("EmailSerializer 序列化时自动脱敏邮箱")
        void emailSerializer_masksOnSerialize() throws Exception {
            SimpleModule module = new SimpleModule();
            module.addSerializer(String.class, new DataMaskingUtil.EmailSerializer());
            ObjectMapper mapper = new ObjectMapper().registerModule(module);

            String json = mapper.writeValueAsString("test@example.com");
            assertEquals("\"t***t@example.com\"", json);
        }
    }
}
