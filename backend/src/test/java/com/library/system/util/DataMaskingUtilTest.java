package com.library.system.util;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * DataMaskingUtil 单元测试
 * <p>
 * 该工具类用于对敏感信息（手机号/邮箱/身份证/姓名/银行卡/地址/密码）进行脱敏，
 * 被 {@link com.library.system.entity.User} 等 DTO 通过 Jackson 序列化器使用，
 * 直接关系到对外接口的敏感数据保护，存在较多边界条件，必须保持稳定。
 * </p>
 */
@DisplayName("DataMaskingUtil 单元测试")
class DataMaskingUtilTest extends BaseTest {

    // ==================== 手机号脱敏 ====================

    @Nested
    @DisplayName("maskPhone 手机号脱敏")
    class MaskPhoneTests {

        @Test
        void maskPhone_standard11Digits_shouldMaskMiddle4Digits() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        void maskPhone_exactly7Chars_shouldMaskMiddle() {
            // 边界：长度 == 7 时刚好满足 >=7 的条件
            String result = DataMaskingUtil.maskPhone("1234567");
            assertEquals("123****4567", result);
        }

        @Test
        void maskPhone_shorterThan7_shouldReturnOriginal() {
            // 边界：长度 < 7 时不应进行任何截取（避免越界）
            String shortPhone = "123456";
            assertSame(shortPhone, DataMaskingUtil.maskPhone(shortPhone));
        }

        @Test
        void maskPhone_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }
    }

    // ==================== 邮箱脱敏 ====================

    @Nested
    @DisplayName("maskEmail 邮箱脱敏")
    class MaskEmailTests {

        @Test
        void maskEmail_normalEmail_shouldMaskUsername() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        void maskEmail_singleCharUsername_shouldKeepAsIs() {
            // 边界：用户名长度为 1，特殊路径
            assertEquals("a***@example.com", DataMaskingUtil.maskEmail("a@example.com"));
        }

        @Test
        void maskEmail_twoCharUsername_shouldMaskMiddle() {
            // 长度为 2 时使用首尾保留逻辑（首尾相同，中间为***）
            assertEquals("a***b@example.com", DataMaskingUtil.maskEmail("ab@example.com"));
        }

        @Test
        void maskEmail_noAtSign_shouldReturnOriginal() {
            // 无效邮箱格式不应崩溃
            String invalid = "not-an-email";
            assertEquals(invalid, DataMaskingUtil.maskEmail(invalid));
        }

        @Test
        void maskEmail_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        void maskEmail_emptyUsername_shouldReturnOriginal() {
            // "@example.com" 这种 split 后用户名为空的特殊场景
            String emptyUser = "@example.com";
            assertEquals(emptyUser, DataMaskingUtil.maskEmail(emptyUser));
        }
    }

    // ==================== 身份证脱敏 ====================

    @Nested
    @DisplayName("maskIdCard 身份证脱敏")
    class MaskIdCardTests {

        @Test
        void maskIdCard_standard18Digits_shouldMaskMiddle11() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        void maskIdCard_exactly10Chars_shouldMask() {
            // 边界：长度 == 10 时刚好满足 >=10 的条件
            assertEquals("123*******0123", DataMaskingUtil.maskIdCard("1234567890"));
        }

        @Test
        void maskIdCard_shorterThan10_shouldReturnOriginal() {
            String shortId = "123456789";
            assertSame(shortId, DataMaskingUtil.maskIdCard(shortId));
        }

        @Test
        void maskIdCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }
    }

    // ==================== 密码脱敏 ====================

    @Nested
    @DisplayName("maskPassword 密码脱敏")
    class MaskPasswordTests {

        @Test
        void maskPassword_anyNonEmptyPassword_shouldReturnFixedMask() {
            assertEquals("******", DataMaskingUtil.maskPassword("anyPassword123!"));
        }

        @Test
        void maskPassword_emptyPassword_shouldReturnMask() {
            // 注意：空字符串非 null，按当前实现仍应返回 ******
            assertEquals("******", DataMaskingUtil.maskPassword(""));
        }

        @Test
        void maskPassword_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }
    }

    // ==================== 姓名脱敏 ====================

    @Nested
    @DisplayName("maskName 姓名脱敏")
    class MaskNameTests {

        @Test
        void maskName_twoCharName_shouldMaskLastChar() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        void maskName_singleCharName_shouldReturnAsIs() {
            // 边界：长度为 1 不脱敏
            assertEquals("李", DataMaskingUtil.maskName("李"));
        }

        @Test
        void maskName_fourCharName_shouldKeepFirstAndLast() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
        }

        @Test
        void maskName_emptyName_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskName(""));
        }

        @Test
        void maskName_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskName(null));
        }
    }

    // ==================== 银行卡脱敏 ====================

    @Nested
    @DisplayName("maskBankCard 银行卡脱敏")
    class MaskBankCardTests {

        @Test
        void maskBankCard_standard19Digits_shouldMaskMiddle10() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        void maskBankCard_exactly10Chars_shouldMask() {
            // 边界：长度 == 10 刚好满足 >=10
            assertEquals("6222******0123", DataMaskingUtil.maskBankCard("6222017890"));
        }

        @Test
        void maskBankCard_shorterThan10_shouldReturnOriginal() {
            String shortCard = "123456789";
            assertSame(shortCard, DataMaskingUtil.maskBankCard(shortCard));
        }

        @Test
        void maskBankCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }
    }

    // ==================== 地址脱敏 ====================

    @Nested
    @DisplayName("maskAddress 地址脱敏")
    class MaskAddressTests {

        @Test
        void maskAddress_containsDistrictSeparator_shouldKeepPrefix() {
            // "区" 在 index 6，保留 index+1 之后的 1 位字符（即"张"），共保留 8 字符
            String result = DataMaskingUtil.maskAddress("上海市浦东新区张江路123号");
            assertEquals("上海市浦东新区张***", result);
        }

        @Test
        void maskAddress_containsCountySeparator_shouldKeepPrefix() {
            // "县" 在 index 2，保留 index+1 之后的 1 位字符（即"长"）
            String result = DataMaskingUtil.maskAddress("某某县长安路456号");
            assertEquals("某某县长***", result);
        }

        @Test
        void maskAddress_prefersDistrictOverCity_whenBothPresent() {
            // 分隔符按 {"区","县","市"} 顺序匹配，命中"区"即返回
            String result = DataMaskingUtil.maskAddress("北京市朝阳区建国路");
            assertEquals("北京市朝阳区建***", result);
        }

        @Test
        void maskAddress_noSeparator_shouldKeepFirst6CharsWhenTooLong() {
            // 不包含区/县/市，且长度 > 6
            String result = DataMaskingUtil.maskAddress("ABCDEFGH1234567890");
            assertEquals("ABCDEF***", result);
        }

        @Test
        void maskAddress_shortWithoutSeparator_shouldReturnOriginal() {
            // 不含分隔符且长度 <= 6，保持原样
            String addr = "ABCDEF";
            assertSame(addr, DataMaskingUtil.maskAddress(addr));
        }

        @Test
        void maskAddress_empty_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }

        @Test
        void maskAddress_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskAddress(null));
        }

        @Test
        void maskAddress_separatorAtEnd_shouldReturnOriginal() {
            // 边界：分隔符在末尾（index+1 == length），if 条件不满足，回落到原值返回
            String result = DataMaskingUtil.maskAddress("某某区");
            assertEquals("某某区", result);
        }

        @Test
        void maskAddress_separatorWithOneCharAfter_shouldKeepAndAppendStars() {
            // 分隔符后正好 1 位：keepIndex = min(index+2, length) 正好等于 length
            String result = DataMaskingUtil.maskAddress("某某区长");
            assertEquals("某某区长***", result);
        }
    }

    // ==================== Jackson 序列化器集成 ====================

    @Nested
    @DisplayName("Jackson 序列化器集成")
    class SerializerIntegrationTests {

        @Test
        void phoneSerializer_shouldApplyMaskingDuringSerialization() throws Exception {
            ObjectMapper mapper = new ObjectMapper();
            SimpleModule module = new SimpleModule();
            module.addSerializer(String.class, new DataMaskingUtil.PhoneSerializer());
            mapper.registerModule(module);

            String json = mapper.writeValueAsString("13812345678");
            // Jackson 会用双引号包裹字符串
            assertEquals("\"138****5678\"", json);
        }

        @Test
        void passwordSerializer_shouldAlwaysReturnFixedMask() throws Exception {
            ObjectMapper mapper = new ObjectMapper();
            SimpleModule module = new SimpleModule();
            module.addSerializer(String.class, new DataMaskingUtil.PasswordSerializer());
            mapper.registerModule(module);

            // 不同输入都应输出相同掩码，防止通过掩码差异反推密码长度
            assertEquals("\"******\"", mapper.writeValueAsString("short"));
            assertEquals("\"******\"", mapper.writeValueAsString("very-long-password-123!"));
        }

        @Test
        void nullValueSerialization_shouldNotThrow() throws Exception {
            // 序列化 null 值时不应抛 NPE（PhoneSerializer 调用 maskPhone(null) 返回 null）
            ObjectMapper mapper = new ObjectMapper();
            SimpleModule module = new SimpleModule();
            module.addSerializer(String.class, new DataMaskingUtil.PhoneSerializer());
            mapper.registerModule(module);

            assertEquals("null", mapper.writeValueAsString((String) null));
        }
    }

    // ==================== 实例化防御 ====================

    @Test
    @DisplayName("私有构造函数应防御实例化")
    void privateConstructor_shouldNotBeInstantiable() throws Exception {
        var ctor = DataMaskingUtil.class.getDeclaredConstructor();
        assertTrue(java.lang.reflect.Modifier.isPrivate(ctor.getModifiers()),
                "构造函数应为 private，防止外部实例化");
    }
}
