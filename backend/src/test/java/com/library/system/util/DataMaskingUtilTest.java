package com.library.system.util;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link DataMaskingUtil} 单元测试。
 * <p>
 * 该工具类被 {@link com.library.system.entity.User} 的 phone/email 字段通过 Jackson
 * 序列化器引用，脱敏结果直接进入对外 API 响应，属隐私敏感的下游共用工具，回归风险高。
 * 本测试锁定各脱敏方法的边界行为与安全不变量。
 * </p>
 */
@DisplayName("DataMaskingUtil 数据脱敏测试")
class DataMaskingUtilTest extends BaseTest {

    // ==================== 手机号脱敏 ====================

    @Nested
    @DisplayName("maskPhone 手机号脱敏")
    class MaskPhoneTests {

        @Test
        @DisplayName("标准11位手机号 - 保留前3后4")
        void maskPhone_standard11Digits() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        @DisplayName("null 输入原样返回")
        void maskPhone_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        @DisplayName("长度小于7 - 不脱敏原样返回（防御性边界）")
        void maskPhone_shorterThan7_shouldReturnAsIs() {
            assertEquals("123456", DataMaskingUtil.maskPhone("123456"));
        }

        @Test
        @DisplayName("长度恰好7 - 临界值应进行脱敏")
        void maskPhone_exactly7_shouldMask() {
            // 边界：length < 7 才跳过，length == 7 应脱敏
            assertEquals("123****4567", DataMaskingUtil.maskPhone("1234567"));
        }

        @Test
        @DisplayName("脱敏后中间4位不可见 - 安全不变量")
        void maskPhone_middleDigitsShouldBeHidden() {
            String masked = DataMaskingUtil.maskPhone("13812345678");
            assertNotNull(masked);
            assertFalse(masked.contains("1234"), "脱敏后不应包含被遮蔽的中间4位");
            assertTrue(masked.startsWith("138"));
            assertTrue(masked.endsWith("5678"));
        }
    }

    // ==================== 邮箱脱敏 ====================

    @Nested
    @DisplayName("maskEmail 邮箱脱敏")
    class MaskEmailTests {

        @Test
        @DisplayName("标准邮箱 - 保留首尾字符")
        void maskEmail_standard() {
            assertEquals("t***t@test.com", DataMaskingUtil.maskEmail("test@test.com"));
        }

        @Test
        @DisplayName("null 输入原样返回")
        void maskEmail_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        @DisplayName("不含@符号 - 原样返回")
        void maskEmail_noAtSign_shouldReturnAsIs() {
            assertEquals("notanemail", DataMaskingUtil.maskEmail("notanemail"));
        }

        @Test
        @DisplayName("用户名为单字符 - 保留并追加***")
        void maskEmail_singleCharUsername() {
            assertEquals("a***@example.com", DataMaskingUtil.maskEmail("a@example.com"));
        }

        @Test
        @DisplayName("用户名为空(@开头) - 原样返回，避免产生***@domain")
        void maskEmail_emptyUsername_shouldReturnAsIs() {
            assertEquals("@example.com", DataMaskingUtil.maskEmail("@example.com"));
        }

        @Test
        @DisplayName("多个@符号 - 视为非法格式原样返回，不进行部分脱敏")
        void maskEmail_multipleAtSigns_shouldReturnAsIs() {
            // split("@") 会产生 3 段，parts.length != 2 → 原样返回
            assertEquals("a@b@c.com", DataMaskingUtil.maskEmail("a@b@c.com"));
        }

        @Test
        @DisplayName("脱敏后用户名中间字符不可见 - 安全不变量")
        void maskEmail_middleShouldBeHidden() {
            String masked = DataMaskingUtil.maskEmail("longusername@example.com");
            assertNotNull(masked);
            assertFalse(masked.contains("ongusernam"), "脱敏后不应包含用户名中间字符");
            assertTrue(masked.endsWith("@example.com"));
        }
    }

    // ==================== 身份证脱敏 ====================

    @Nested
    @DisplayName("maskIdCard 身份证脱敏")
    class MaskIdCardTests {

        @Test
        @DisplayName("18位标准身份证 - 保留前3后4")
        void maskIdCard_standard18() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        @DisplayName("null 输入原样返回")
        void maskIdCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }

        @Test
        @DisplayName("长度小于10 - 原样返回")
        void maskIdCard_shorterThan10_shouldReturnAsIs() {
            assertEquals("123456789", DataMaskingUtil.maskIdCard("123456789"));
        }

        @Test
        @DisplayName("长度恰好10 - 临界值应脱敏")
        void maskIdCard_exactly10_shouldMask() {
            assertEquals("123*******0123", DataMaskingUtil.maskIdCard("1234560123"));
        }

        @Test
        @DisplayName("脱敏后中间出生日期段不可见 - 安全不变量")
        void maskIdCard_birthDateShouldBeHidden() {
            String masked = DataMaskingUtil.maskIdCard("310101199001011234");
            assertNotNull(masked);
            assertFalse(masked.contains("19900101"), "脱敏后不应暴露出生日期段");
        }
    }

    // ==================== 密码脱敏 ====================

    @Nested
    @DisplayName("maskPassword 密码脱敏")
    class MaskPasswordTests {

        @Test
        @DisplayName("任意密码统一返回固定掩码 - 不泄露长度信息")
        void maskPassword_anyValue_returnsFixedMask() {
            assertEquals("******", DataMaskingUtil.maskPassword("anyPassword"));
            assertEquals("******", DataMaskingUtil.maskPassword("a"));
            assertEquals("******", DataMaskingUtil.maskPassword("very-long-and-complex-password-123!@#"));
        }

        @Test
        @DisplayName("null 输入原样返回")
        void maskPassword_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }

        @Test
        @DisplayName("空字符串也返回固定掩码")
        void maskPassword_emptyString_returnsFixedMask() {
            assertEquals("******", DataMaskingUtil.maskPassword(""));
        }
    }

    // ==================== 姓名脱敏 ====================

    @Nested
    @DisplayName("maskName 姓名脱敏")
    class MaskNameTests {

        @Test
        @DisplayName("两字姓名 - 保留首字")
        void maskName_twoChars() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("四字姓名 - 保留首尾")
        void maskName_fourChars() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
        }

        @Test
        @DisplayName("单字姓名 - 原样返回")
        void maskName_singleChar() {
            assertEquals("张", DataMaskingUtil.maskName("张"));
        }

        @Test
        @DisplayName("null 输入原样返回")
        void maskName_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskName(null));
        }

        @Test
        @DisplayName("空字符串原样返回")
        void maskName_empty_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskName(""));
        }

        @Test
        @DisplayName("三字姓名 - 保留首尾，中间脱敏")
        void maskName_threeChars() {
            assertEquals("张*三", DataMaskingUtil.maskName("张小三"));
        }
    }

    // ==================== 银行卡脱敏 ====================

    @Nested
    @DisplayName("maskBankCard 银行卡脱敏")
    class MaskBankCardTests {

        @Test
        @DisplayName("19位银行卡 - 保留前4后4")
        void maskBankCard_standard19() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        @DisplayName("null 输入原样返回")
        void maskBankCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }

        @Test
        @DisplayName("长度小于10 - 原样返回")
        void maskBankCard_shorterThan10_shouldReturnAsIs() {
            assertEquals("123456789", DataMaskingUtil.maskBankCard("123456789"));
        }

        @Test
        @DisplayName("脱敏后中间卡号不可见 - 安全不变量")
        void maskBankCard_middleShouldBeHidden() {
            String masked = DataMaskingUtil.maskBankCard("6222021234567890123");
            assertNotNull(masked);
            assertFalse(masked.contains("021234567890"), "脱敏后不应包含中间卡号段");
        }
    }

    // ==================== 地址脱敏 ====================

    @Nested
    @DisplayName("maskAddress 地址脱敏")
    class MaskAddressTests {

        @Test
        @DisplayName("含区分隔符的地址 - 按区截断")
        void maskAddress_withDistrict() {
            // 区位于 index 6，保留至 index 8
            String masked = DataMaskingUtil.maskAddress("上海市浦东新区张江路123号");
            assertNotNull(masked);
            assertFalse(masked.contains("张江路123号"), "脱敏后不应包含详细门牌");
            assertTrue(masked.startsWith("上海市浦东新"));
        }

        @Test
        @DisplayName("含市分隔符的地址 - 按市截断")
        void maskAddress_withCity() {
            // 无区/县，仅含市
            String masked = DataMaskingUtil.maskAddress("北京市朝阳区某街道");
            assertNotNull(masked);
            assertFalse(masked.contains("某街道"));
        }

        @Test
        @DisplayName("null 输入原样返回")
        void maskAddress_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskAddress(null));
        }

        @Test
        @DisplayName("空字符串原样返回")
        void maskAddress_empty_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }

        @Test
        @DisplayName("无分隔符且长度大于6 - 保留前6字符")
        void maskAddress_noSeparator_longerThan6() {
            String masked = DataMaskingUtil.maskAddress("ABCDEFGHJK");
            assertEquals("ABCDEF***", masked);
        }

        @Test
        @DisplayName("无分隔符且长度不超过6 - 原样返回")
        void maskAddress_noSeparator_short_shouldReturnAsIs() {
            assertEquals("ABC", DataMaskingUtil.maskAddress("ABC"));
        }
    }

    // ==================== Jackson 序列化器集成 ====================

    @Nested
    @DisplayName("Jackson 序列化器集成")
    class SerializerTests {

        @Test
        @DisplayName("PhoneSerializer 在 JSON 序列化时自动脱敏 - 验证下游实际使用路径")
        void phoneSerializer_masksInJsonSerialization() throws Exception {
            ObjectMapper mapper = new ObjectMapper();
            SimpleModule module = new SimpleModule();
            module.addSerializer(String.class, new DataMaskingUtil.PhoneSerializer());
            mapper.registerModule(module);

            String json = mapper.writeValueAsString("13812345678");
            // JSON 输出应包含脱敏后的值，不包含原始中间4位
            assertTrue(json.contains("138****5678"));
            assertFalse(json.contains("1234"));
        }

        @Test
        @DisplayName("EmailSerializer 在 JSON 序列化时自动脱敏")
        void emailSerializer_masksInJsonSerialization() throws Exception {
            ObjectMapper mapper = new ObjectMapper();
            SimpleModule module = new SimpleModule();
            module.addSerializer(String.class, new DataMaskingUtil.EmailSerializer());
            mapper.registerModule(module);

            String json = mapper.writeValueAsString("testuser@example.com");
            assertFalse(json.contains("testuser"), "脱敏后不应包含完整用户名");
            assertTrue(json.contains("@example.com"));
        }

        @Test
        @DisplayName("PasswordSerializer 永远输出固定掩码")
        void passwordSerializer_alwaysMasks() throws Exception {
            ObjectMapper mapper = new ObjectMapper();
            SimpleModule module = new SimpleModule();
            module.addSerializer(String.class, new DataMaskingUtil.PasswordSerializer());
            mapper.registerModule(module);

            String json = mapper.writeValueAsString("super-secret-pwd-123");
            assertTrue(json.contains("******"));
            assertFalse(json.contains("super-secret"));
        }
    }
}
