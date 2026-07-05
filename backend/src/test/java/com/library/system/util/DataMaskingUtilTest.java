package com.library.system.util;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.*;

/**
 * DataMaskingUtil 单元测试
 * <p>
 * 该工具类被 {@link com.library.system.entity.User} 通过
 * {@link com.library.system.util.DataMaskingUtil.PhoneSerializer} /
 * {@link com.library.system.util.DataMaskingUtil.EmailSerializer} 在 JSON 序列化时自动调用，
 * 任何回归都会直接导致 PII（手机号/邮箱/身份证等）泄露到 API 响应。
 * 因此重点覆盖：边界长度（避免越界/未脱敏）、解析失败兜底、序列化器委托正确性。
 */
@DisplayName("DataMaskingUtil 单元测试")
class DataMaskingUtilTest extends BaseTest {

    @Nested
    @DisplayName("maskPhone 手机号脱敏")
    class MaskPhoneTests {
        @Test
        void maskPhone_standard11Digit_shouldMaskMiddle4() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        void maskPhone_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        void maskPhone_shorterThan7_shouldReturnAsIs() {
            // 长度<7时直接返回，避免 substring 越界
            assertEquals("12345", DataMaskingUtil.maskPhone("12345"));
        }

        @Test
        void maskPhone_exactly7_shouldMask() {
            // 边界：长度=7时需要正确脱敏（前3+****+后4）
            String result = DataMaskingUtil.maskPhone("1234567");
            assertEquals("123****4567", result);
            // 关键回归点：脱敏后长度必须 > 原长度，且包含 ****
            assertTrue(result.contains("****"));
        }

        @Test
        void maskPhone_keepsPrefixAndSuffixConsistent() {
            String result = DataMaskingUtil.maskPhone("13812345678");
            assertTrue(result.startsWith("138"));
            assertTrue(result.endsWith("5678"));
        }
    }

    @Nested
    @DisplayName("maskEmail 邮箱脱敏")
    class MaskEmailTests {
        @Test
        void maskEmail_normal_shouldKeepFirstAndLastCharOfUsername() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        void maskEmail_singleCharUsername_shouldKeepWithMaskSuffix() {
            // 用户名仅1位时直接保留 + ***@domain
            assertEquals("a***@example.com", DataMaskingUtil.maskEmail("a@example.com"));
        }

        @Test
        void maskEmail_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        void maskEmail_noAtSign_shouldReturnAsIs() {
            assertEquals("notanemail", DataMaskingUtil.maskEmail("notanemail"));
        }

        @Test
        void maskEmail_emptyUsername_shouldReturnAsIs() {
            // parts[0] 为空时返回原值，避免抛出索引异常
            assertEquals("@example.com", DataMaskingUtil.maskEmail("@example.com"));
        }

        @Test
        void maskEmail_twoCharUsername_shouldKeepBoth() {
            // 用户名长度=2：charAt(0) + *** + charAt(1)
            assertEquals("a***b@example.com", DataMaskingUtil.maskEmail("ab@example.com"));
        }

        @Test
        void maskEmail_multipleAtSign_shouldReturnAsIs() {
            // parts.length != 2 时直接返回，避免对含多个@的非法输入错误处理
            assertEquals("a@b@example.com", DataMaskingUtil.maskEmail("a@b@example.com"));
        }
    }

    @Nested
    @DisplayName("maskIdCard 身份证脱敏")
    class MaskIdCardTests {
        @Test
        void maskIdCard_standard18Digit_shouldMaskMiddle() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        void maskIdCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }

        @Test
        void maskIdCard_shorterThan10_shouldReturnAsIs() {
            // 长度<10时直接返回，避免 substring 越界（核心边界回归点）
            assertEquals("123456789", DataMaskingUtil.maskIdCard("123456789"));
        }

        @Test
        void maskIdCard_exactly10_shouldMask() {
            // 边界：长度=10时前3+***+后4
            String result = DataMaskingUtil.maskIdCard("0123456789");
            assertEquals("012***********6789", result);
        }

        @Test
        void maskIdCard_alwaysContains11Stars() {
            // 身份证脱敏固定使用11个*，回归点：确保未被误改为更少
            String result = DataMaskingUtil.maskIdCard("310101199001011234");
            assertEquals(11, countChar(result, '*'));
        }
    }

    @Nested
    @DisplayName("maskPassword 密码脱敏")
    class MaskPasswordTests {
        @Test
        void maskPassword_anyInput_shouldReturnFixedMask() {
            assertEquals("******", DataMaskingUtil.maskPassword("anyPassword123!"));
        }

        @Test
        void maskPassword_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }

        @Test
        void maskPassword_empty_shouldReturnFixedMask() {
            // 空字符串也应被替换为固定掩码，避免泄露"密码为空"信息
            assertEquals("******", DataMaskingUtil.maskPassword(""));
        }
    }

    @Nested
    @DisplayName("maskName 姓名脱敏")
    class MaskNameTests {
        @Test
        void maskName_twoChar_shouldKeepFirstOnly() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        void maskName_threeOrMoreChar_shouldKeepFirstAndLast() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
        }

        @Test
        void maskName_singleChar_shouldReturnAsIs() {
            assertEquals("张", DataMaskingUtil.maskName("张"));
        }

        @Test
        void maskName_empty_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskName(""));
        }

        @Test
        void maskName_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskName(null));
        }
    }

    @Nested
    @DisplayName("maskBankCard 银行卡脱敏")
    class MaskBankCardTests {
        @Test
        void maskBankCard_standard19Digit_shouldMaskMiddle() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        void maskBankCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }

        @Test
        void maskBankCard_shorterThan10_shouldReturnAsIs() {
            // 长度<10时直接返回，避免 substring 越界
            assertEquals("123456789", DataMaskingUtil.maskBankCard("123456789"));
        }

        @Test
        void maskBankCard_exactly10_shouldMask() {
            // 边界：长度=10时前4+**+后4
            assertEquals("6222**********3789", DataMaskingUtil.maskBankCard("6222123789"));
        }
    }

    @Nested
    @DisplayName("maskAddress 地址脱敏")
    class MaskAddressTests {
        @Test
        void maskAddress_withDistrictSeparator_shouldTruncateAfterSeparator() {
            // "区" 作为分隔符：保留至"区"后一位
            // indexOf("区")=6, keepIndex=min(6+2, length)=8, substring(0,8)="上海市浦东新区张"
            String result = DataMaskingUtil.maskAddress("上海市浦东新区张江路123号");
            assertEquals("上海市浦东新区张***", result);
        }

        @Test
        void maskAddress_withCountySeparator_shouldTruncateAfterSeparator() {
            // 没有区，找到"县"：indexOf("县")=5, keepIndex=7, substring(0,7)="河南省郑州县某"
            String result = DataMaskingUtil.maskAddress("河南省郑州县某镇某村");
            assertEquals("河南省郑州县某***", result);
        }

        @Test
        void maskAddress_districtHasPriorityOverCity_shouldUseDistrictFirst() {
            // 分隔符数组顺序为 {"区","县","市"}，先命中"区"再命中"市"
            // indexOf("区")=8 (北-京-市-北-京-市-朝-阳-区-某-街-道), keepIndex=10
            String result = DataMaskingUtil.maskAddress("北京市北京市朝阳区某街道");
            assertEquals("北京市北京市朝阳区某***", result);
        }

        @Test
        void maskAddress_noSeparatorLongerThan6_shouldKeepFirst6Chars() {
            // 没有任何分隔符时，仅保留前6位 + ***
            String result = DataMaskingUtil.maskAddress("ABCDEFGHJKLMN");
            assertEquals("ABCDEF***", result);
        }

        @Test
        void maskAddress_noSeparatorShorterThan6_shouldReturnAsIs() {
            // 长度<=6且无分隔符：原样返回，避免误截断
            assertEquals("ABC", DataMaskingUtil.maskAddress("ABC"));
        }

        @Test
        void maskAddress_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskAddress(null));
        }

        @Test
        void maskAddress_empty_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }
    }

    @Nested
    @DisplayName("Jackson 序列化器委托")
    class SerializerTests {
        /**
         * 使用真实 JsonGenerator 而非 Mockito mock：在 Java 25 上，Mockito 的 inline
         * mock maker 无法 instrument JsonGenerator 的类型层级。真实 JsonGenerator 还能
         * 验证序列化器实际产出的 JSON token，比 mock 验证更强。
         */
        private String serializeWithValue(JsonSerializer<String> serializer, String value) throws IOException {
            StringWriter stringWriter = new StringWriter();
            try (JsonGenerator gen = new JsonFactory().createGenerator(stringWriter)) {
                serializer.serialize(value, gen, null);
            }
            return stringWriter.toString();
        }

        @Test
        void phoneSerializer_shouldDelegateToMaskPhone() throws IOException {
            // writeString 产出一个 JSON 字符串 token，带双引号
            assertEquals("\"138****5678\"", serializeWithValue(new DataMaskingUtil.PhoneSerializer(), "13812345678"));
        }

        @Test
        void emailSerializer_shouldDelegateToMaskEmail() throws IOException {
            assertEquals("\"t***t@example.com\"", serializeWithValue(new DataMaskingUtil.EmailSerializer(), "test@example.com"));
        }

        @Test
        void idCardSerializer_shouldDelegateToMaskIdCard() throws IOException {
            assertEquals("\"310***********1234\"", serializeWithValue(new DataMaskingUtil.IdCardSerializer(), "310101199001011234"));
        }

        @Test
        void passwordSerializer_shouldAlwaysWriteFixedMask() throws IOException {
            assertEquals("\"******\"", serializeWithValue(new DataMaskingUtil.PasswordSerializer(), "super-secret-pw"));
        }
    }

    /** 计算字符串中某字符出现次数，用于断言脱敏后 * 的数量保持稳定 */
    private static int countChar(String s, char c) {
        int count = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == c) {
                count++;
            }
        }
        return count;
    }
}
