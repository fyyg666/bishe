package com.library.system.util;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link DataMaskingUtil} 单元测试。
 * <p>
 * 该工具类被 {@code User} 实体的 Jackson 序列化器（手机号/邮箱）以及
 * {@code ReaderServiceImpl}、{@code AuthServiceImpl} 等下游服务直接调用，
 * 负责对 PII（手机号、邮箱、身份证、姓名、银行卡、地址、密码）进行脱敏。
 * 一旦行为回归（如脱敏规则被改宽或改窄），将直接导致敏感信息泄露或字段不可用。
 * </p>
 */
@DisplayName("DataMaskingUtil - PII 脱敏工具")
class DataMaskingUtilTest extends BaseTest {

    // ==================== 手机号脱敏 ====================
    @Nested
    @DisplayName("maskPhone")
    class MaskPhoneTest {

        @Test
        void shouldMaskStandard11DigitPhone() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        void shouldPreserveLast4AndFirst3() {
            String masked = DataMaskingUtil.maskPhone("13812345678");
            assertTrue(masked.startsWith("138"));
            assertTrue(masked.endsWith("5678"));
            assertTrue(masked.contains("****"));
        }

        @Test
        void shouldMaskMinimum7CharPhone() {
            // 长度恰好为 7 时仍应脱敏：前 3 + **** + 后 4
            assertEquals("123****4567", DataMaskingUtil.maskPhone("1234567"));
        }

        @Test
        void shouldReturnAsIsWhenLengthLessThan7() {
            // 短于阈值时不脱敏，避免对部分号码产生误导性输出
            assertEquals("123456", DataMaskingUtil.maskPhone("123456"));
        }

        @Test
        void shouldReturnNullWhenInputNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        void shouldHandleInternationalFormatWithoutPlus() {
            // 13 位国际号码：前 3 + **** + 后 4
            String masked = DataMaskingUtil.maskPhone("8613812345678");
            assertEquals("861****5678", masked);
        }
    }

    // ==================== 邮箱脱敏 ====================
    @Nested
    @DisplayName("maskEmail")
    class MaskEmailTest {

        @Test
        void shouldMaskNormalEmailPreservingFirstAndLastCharOfUser() {
            // 当前实现：用户名保留首尾字符，中间用 *** 替代
            // 注意：Javadoc 中 "t***@example.com" 的示例与实现不一致，这里以实现为准。
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        void shouldHandleSingleCharUsername() {
            assertEquals("a***@b.com", DataMaskingUtil.maskEmail("a@b.com"));
        }

        @Test
        void shouldReturnAsIsWhenNoAtSign() {
            assertEquals("not-an-email", DataMaskingUtil.maskEmail("not-an-email"));
        }

        @Test
        void shouldReturnAsIsWhenUsernameEmpty() {
            // "a@b".split("@") -> ["", "b"]，parts[0] 为空，应原样返回
            assertEquals("@b.com", DataMaskingUtil.maskEmail("@b.com"));
        }

        @Test
        void shouldReturnNullWhenInputNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        void shouldNeverLeakFullDomain() {
            String masked = DataMaskingUtil.maskEmail("longusername@example.com");
            assertTrue(masked.endsWith("@example.com"));
            assertFalse(masked.contains("longusername"));
        }
    }

    // ==================== 身份证脱敏 ====================
    @Nested
    @DisplayName("maskIdCard")
    class MaskIdCardTest {

        @Test
        void shouldMaskStandard18DigitIdCard() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        void shouldMaskMinimum10CharIdCard() {
            assertEquals("123***********7890", DataMaskingUtil.maskIdCard("1234567890"));
        }

        @Test
        void shouldReturnAsIsWhenLengthLessThan10() {
            assertEquals("123456789", DataMaskingUtil.maskIdCard("123456789"));
        }

        @Test
        void shouldReturnNullWhenInputNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }

        @Test
        void shouldNeverExposeMiddleDigits() {
            String id = "310101199001011234";
            String masked = DataMaskingUtil.maskIdCard(id);
            // 中间 11 位出生日期段不应出现在脱敏结果中
            assertFalse(masked.contains("0101"));
            assertFalse(masked.contains("1990"));
        }
    }

    // ==================== 密码脱敏 ====================
    @Nested
    @DisplayName("maskPassword")
    class MaskPasswordTest {

        @Test
        void shouldAlwaysReturnFixedMask() {
            assertEquals("******", DataMaskingUtil.maskPassword("anyPassword123!"));
        }

        @Test
        void shouldReturnFixedMaskForShortPassword() {
            assertEquals("******", DataMaskingUtil.maskPassword("1"));
        }

        @Test
        void shouldReturnNullWhenInputNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }

        @Test
        void shouldNeverEchoInputValue() {
            String pwd = "superSecret_2026_xyz";
            String masked = DataMaskingUtil.maskPassword(pwd);
            assertNotEquals(pwd, masked);
            assertFalse(masked.contains(pwd));
        }
    }

    // ==================== 姓名脱敏 ====================
    @Nested
    @DisplayName("maskName")
    class MaskNameTest {

        @Test
        void shouldMaskTwoCharNameKeepingFirst() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        void shouldMaskThreeCharNameKeepingFirstAndLast() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜"));
        }

        @Test
        void shouldMaskFourCharNameKeepingFirstAndLast() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
        }

        @Test
        void shouldReturnAsIsForSingleCharName() {
            assertEquals("李", DataMaskingUtil.maskName("李"));
        }

        @ParameterizedTest
        @NullAndEmptySource
        void shouldReturnNullOrEmptyAsIs(String input) {
            assertEquals(input, DataMaskingUtil.maskName(input));
        }
    }

    // ==================== 银行卡脱敏 ====================
    @Nested
    @DisplayName("maskBankCard")
    class MaskBankCardTest {

        @Test
        void shouldMaskStandard19DigitBankCard() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        void shouldReturnAsIsWhenLengthLessThan10() {
            assertEquals("123456789", DataMaskingUtil.maskBankCard("123456789"));
        }

        @Test
        void shouldReturnNullWhenInputNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }

        @Test
        void shouldNeverExposeMiddleDigits() {
            String card = "6222021234567890123";
            String masked = DataMaskingUtil.maskBankCard(card);
            assertFalse(masked.contains("2123456789"));
        }
    }

    // ==================== 地址脱敏 ====================
    @Nested
    @DisplayName("maskAddress")
    class MaskAddressTest {

        @Test
        void shouldMaskAddressWithDistrictSeparator() {
            // "区" 是首个被检查的分隔符；保留到分隔符后一位
            String masked = DataMaskingUtil.maskAddress("上海市浦东新区张江路123号");
            assertTrue(masked.startsWith("上海市浦东新区"));
            assertTrue(masked.endsWith("***"));
            assertFalse(masked.contains("张江路"));
        }

        @Test
        void shouldMaskAddressWithCountySeparator() {
            String masked = DataMaskingUtil.maskAddress("北京市密云县某某镇");
            assertTrue(masked.startsWith("北京市密云县"));
            assertTrue(masked.endsWith("***"));
        }

        @Test
        void shouldMaskAddressWithCitySeparatorOnly() {
            // 不含"区"/"县"时退到"市"
            String masked = DataMaskingUtil.maskAddress("上海市某某路123号");
            assertTrue(masked.endsWith("***"));
            assertTrue(masked.startsWith("上海市"));
        }

        @Test
        void shouldReturnAsIsWhenSeparatorAtTail() {
            // "市"在末尾时 index+1 == length，不进入保留逻辑
            assertEquals("上海市", DataMaskingUtil.maskAddress("上海市"));
        }

        @Test
        void shouldTruncateLongAddressWithoutSeparator() {
            // 无分隔符且长度>6，只保留前 6 位
            assertEquals("abcdef***", DataMaskingUtil.maskAddress("abcdefghijk"));
        }

        @Test
        void shouldReturnAsIsForShortAddressWithoutSeparator() {
            assertEquals("abc", DataMaskingUtil.maskAddress("abc"));
        }

        @ParameterizedTest
        @NullAndEmptySource
        void shouldReturnNullOrEmptyAsIs(String input) {
            assertEquals(input, DataMaskingUtil.maskAddress(input));
        }
    }

    // ==================== Jackson 序列化器（端到端） ====================
    @Nested
    @DisplayName("Jackson Serializers")
    class SerializerTest {

        private final ObjectMapper mapper = new ObjectMapper();

        @Test
        void phoneSerializerShouldMaskOnSerialization() throws Exception {
            com.library.system.entity.User user = new com.library.system.entity.User();
            user.setPhone("13812345678");
            String json = mapper.writeValueAsString(user);
            assertTrue(json.contains("138****5678"), "序列化后应包含脱敏手机号: " + json);
            assertFalse(json.contains("13812345678"), "原始手机号不应出现在 JSON 中: " + json);
        }

        @Test
        void emailSerializerShouldMaskOnSerialization() throws Exception {
            com.library.system.entity.User user = new com.library.system.entity.User();
            user.setEmail("test@example.com");
            String json = mapper.writeValueAsString(user);
            assertFalse(json.contains("test@example.com"), "原始邮箱不应出现在 JSON 中: " + json);
            assertTrue(json.contains("@example.com"), "脱敏邮箱应保留域名: " + json);
        }
    }

    // ==================== 不可实例化 ====================
    @Test
    @DisplayName("工具类仅含一个私有构造方法，避免被实例化")
    void constructorShouldBePrivate() throws NoSuchMethodException {
        java.lang.reflect.Constructor<?>[] ctors = DataMaskingUtil.class.getDeclaredConstructors();
        assertEquals(1, ctors.length, "工具类应仅有一个构造方法");
        assertTrue(java.lang.reflect.Modifier.isPrivate(ctors[0].getModifiers()),
                "工具类构造方法必须为 private 以阻止实例化");
        // 公共 API 应为静态方法
        assertTrue(java.lang.reflect.Modifier.isStatic(
                DataMaskingUtil.class.getMethod("maskPhone", String.class).getModifiers()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  "})
    @DisplayName("空串/空白字符串不应导致异常")
    void blankInputsShouldNotThrow(String input) {
        assertDoesNotThrow(() -> DataMaskingUtil.maskPhone(input));
        assertDoesNotThrow(() -> DataMaskingUtil.maskEmail(input));
        assertDoesNotThrow(() -> DataMaskingUtil.maskIdCard(input));
        assertDoesNotThrow(() -> DataMaskingUtil.maskName(input));
        assertDoesNotThrow(() -> DataMaskingUtil.maskBankCard(input));
        assertDoesNotThrow(() -> DataMaskingUtil.maskAddress(input));
        assertDoesNotThrow(() -> DataMaskingUtil.maskPassword(input));
    }
}
