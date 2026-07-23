package com.library.system.util;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link DataMaskingUtil} 单元测试。
 *
 * <p>该工具类负责对手机号、邮箱、身份证等 PII 进行脱敏，并通过 Jackson
 * 序列化器（{@code PhoneSerializer} 等）被 {@link com.library.system.entity.User}
 * 实体直接引用，是所有用户信息响应的下游公共依赖。脱敏结果错误会直接导致
 * 隐私泄露，因此对边界条件和每种脱敏形态都必须有确定性覆盖。</p>
 */
@DisplayName("DataMaskingUtil 数据脱敏测试")
class DataMaskingUtilTest extends BaseTest {

    // ========================================================================
    // 1. 手机号脱敏
    // ========================================================================
    @Nested
    @DisplayName("maskPhone: 手机号脱敏")
    class MaskPhoneTests {

        @Test
        @DisplayName("标准11位手机号 -> 保留前3后4")
        void maskPhone_standard11Digits() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        @DisplayName("边界: 恰好7位达到脱敏下限 -> 前3+****+末1")
        void maskPhone_exactly7Chars() {
            assertEquals("123****7", DataMaskingUtil.maskPhone("1234567"));
        }

        @Test
        @DisplayName("边界: 6位不足脱敏阈值 -> 原样返回（不脱敏）")
        void maskPhone_belowThresholdReturnedAsIs() {
            assertEquals("123456", DataMaskingUtil.maskPhone("123456"));
        }

        @Test
        @DisplayName("null 入参 -> 返回 null（无 NPE）")
        void maskPhone_nullReturnsNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }
    }

    // ========================================================================
    // 2. 邮箱脱敏
    // ========================================================================
    @Nested
    @DisplayName("maskEmail: 邮箱脱敏")
    class MaskEmailTests {

        @Test
        @DisplayName("多字符用户名 -> 保留首尾字符")
        void maskEmail_multiCharUsername() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        @DisplayName("边界: 单字符用户名 -> 仅保留首字符")
        void maskEmail_singleCharUsername() {
            assertEquals("a***@b.com", DataMaskingUtil.maskEmail("a@b.com"));
        }

        @Test
        @DisplayName("边界: 空用户名 -> 原样返回，避免返回 ***@domain")
        void maskEmail_emptyUsernameReturnedAsIs() {
            assertEquals("@example.com", DataMaskingUtil.maskEmail("@example.com"));
        }

        @Test
        @DisplayName("无 @ 符号 -> 原样返回")
        void maskEmail_noAtSignReturnedAsIs() {
            assertEquals("not-an-email", DataMaskingUtil.maskEmail("not-an-email"));
        }

        @Test
        @DisplayName("多个 @ 符号 -> 原样返回，避免错误拆分")
        void maskEmail_multipleAtSignsReturnedAsIs() {
            assertEquals("a@b@c.com", DataMaskingUtil.maskEmail("a@b@c.com"));
        }

        @Test
        @DisplayName("null -> 返回 null")
        void maskEmail_nullReturnsNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }
    }

    // ========================================================================
    // 3. 身份证脱敏
    // ========================================================================
    @Nested
    @DisplayName("maskIdCard: 身份证脱敏")
    class MaskIdCardTests {

        @Test
        @DisplayName("18位标准身份证 -> 保留前3后4")
        void maskIdCard_standard18Digits() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        @DisplayName("边界: 恰好10位达到脱敏下限")
        void maskIdCard_exactly10Chars() {
            assertEquals("123***********7890", DataMaskingUtil.maskIdCard("1234567890"));
        }

        @Test
        @DisplayName("边界: 9位不足阈值 -> 原样返回")
        void maskIdCard_belowThresholdReturnedAsIs() {
            assertEquals("123456789", DataMaskingUtil.maskIdCard("123456789"));
        }

        @Test
        @DisplayName("null -> 返回 null")
        void maskIdCard_nullReturnsNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }
    }

    // ========================================================================
    // 4. 密码脱敏
    // ========================================================================
    @Nested
    @DisplayName("maskPassword: 密码脱敏")
    class MaskPasswordTests {

        @Test
        @DisplayName("任意非空密码 -> 固定 ******，长度不再泄露")
        void maskPassword_anyValueFixedMask() {
            assertEquals("******", DataMaskingUtil.maskPassword("super-secret-pwd-123!"));
            assertEquals("******", DataMaskingUtil.maskPassword("x"));
        }

        @Test
        @DisplayName("null -> 返回 null")
        void maskPassword_nullReturnsNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }
    }

    // ========================================================================
    // 5. 姓名脱敏
    // ========================================================================
    @Nested
    @DisplayName("maskName: 姓名脱敏")
    class MaskNameTests {

        @Test
        @DisplayName("双字姓名 -> 保留首字")
        void maskName_twoChars() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("三字及以上 -> 保留首尾")
        void maskName_threeOrMoreChars() {
            assertEquals("张*丰", DataMaskingUtil.maskName("张三丰"));
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
        }

        @Test
        @DisplayName("边界: 单字姓名 -> 原样返回，不应脱敏成空")
        void maskName_singleCharReturnedAsIs() {
            assertEquals("张", DataMaskingUtil.maskName("张"));
        }

        @Test
        @DisplayName("空串 -> 返回空串")
        void maskName_emptyReturnsEmpty() {
            assertEquals("", DataMaskingUtil.maskName(""));
        }

        @Test
        @DisplayName("null -> 返回 null")
        void maskName_nullReturnsNull() {
            assertNull(DataMaskingUtil.maskName(null));
        }
    }

    // ========================================================================
    // 6. 银行卡脱敏
    // ========================================================================
    @Nested
    @DisplayName("maskBankCard: 银行卡脱敏")
    class MaskBankCardTests {

        @Test
        @DisplayName("19位卡号 -> 保留前4后4")
        void maskBankCard_standard() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        @DisplayName("边界: 9位不足阈值 -> 原样返回")
        void maskBankCard_belowThresholdReturnedAsIs() {
            assertEquals("123456789", DataMaskingUtil.maskBankCard("123456789"));
        }

        @Test
        @DisplayName("null -> 返回 null")
        void maskBankCard_nullReturnsNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }
    }

    // ========================================================================
    // 7. 地址脱敏（含分隔符匹配与边界）
    // ========================================================================
    @Nested
    @DisplayName("maskAddress: 地址脱敏")
    class MaskAddressTests {

        @Test
        @DisplayName("包含\"区\" -> 保留到\"区\"及之后一位")
        void maskAddress_withDistrict() {
            // 区位于 index=6，保留 index+2=8 个字符后追加 ***
            assertEquals("上海市浦东新区张***", DataMaskingUtil.maskAddress("上海市浦东新区张江路123号"));
        }

        @Test
        @DisplayName("边界: \"区\"位于末位时该分隔符不命中，回退到\"市\"")
        void maskAddress_districtAtEndFallsBackToCity() {
            // "北京市朝阳区": 区在末位(index+1 < length 不成立)，回退命中"市"
            assertEquals("北京市朝***", DataMaskingUtil.maskAddress("北京市朝阳区"));
        }

        @Test
        @DisplayName("无分隔符且长度>6 -> 仅保留前6字符")
        void maskAddress_noSeparatorLong() {
            assertEquals("abcdef***", DataMaskingUtil.maskAddress("abcdefghij"));
        }

        @Test
        @DisplayName("无分隔符且长度<=6 -> 原样返回")
        void maskAddress_noSeparatorShort() {
            assertEquals("abc", DataMaskingUtil.maskAddress("abc"));
        }

        @Test
        @DisplayName("null / 空串 -> 原样返回")
        void maskAddress_nullAndEmpty() {
            assertNull(DataMaskingUtil.maskAddress(null));
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }
    }

    // ========================================================================
    // 8. Jackson 序列化器（User 实体直接依赖的脱敏入口）
    // ========================================================================
    @Nested
    @DisplayName("Jackson 序列化器: 将脱敏结果写入 JSON 输出")
    class SerializerTests {

        @Test
        @DisplayName("PhoneSerializer 写入脱敏后的手机号")
        void phoneSerializerWritesMaskedValue() throws Exception {
            String written = serialize(new DataMaskingUtil.PhoneSerializer(), "13812345678");
            assertTrue(written.contains("138****5678"), () -> "序列化结果应包含脱敏手机号: " + written);
            assertFalse(written.contains("13812345678"));
        }

        @Test
        @DisplayName("EmailSerializer 写入脱敏后的邮箱")
        void emailSerializerWritesMaskedValue() throws Exception {
            String written = serialize(new DataMaskingUtil.EmailSerializer(), "test@example.com");
            assertTrue(written.contains("t***t@example.com"), () -> "序列化结果应包含脱敏邮箱: " + written);
            assertFalse(written.contains("test@example.com"));
        }

        @Test
        @DisplayName("PasswordSerializer 永远写入固定掩码，不泄露长度")
        void passwordSerializerWritesFixedMask() throws Exception {
            String written = serialize(new DataMaskingUtil.PasswordSerializer(), "any-long-password-123");
            assertTrue(written.contains("******"));
            assertFalse(written.contains("any-long-password-123"));
        }

        @Test
        @DisplayName("IdCardSerializer 写入脱敏后的身份证")
        void idCardSerializerWritesMaskedValue() throws Exception {
            String written = serialize(new DataMaskingUtil.IdCardSerializer(), "310101199001011234");
            assertTrue(written.contains("310***********1234"), () -> "序列化结果应包含脱敏身份证: " + written);
        }

        /**
         * 用真实 Jackson JsonGenerator 驱动序列化器，确认脱敏结果被正确写入流。
         * 不依赖 Spring 上下文，保持测试独立与确定性。
         */
        private String serialize(com.fasterxml.jackson.databind.JsonSerializer<String> serializer,
                                 String value) throws Exception {
            StringWriter writer = new StringWriter();
            try (JsonGenerator gen = new JsonFactory().createGenerator(writer)) {
                gen.writeStartObject();
                gen.writeFieldName("v");
                serializer.serialize(value, gen, null);
                gen.writeEndObject();
            }
            return writer.toString();
        }
    }
}
