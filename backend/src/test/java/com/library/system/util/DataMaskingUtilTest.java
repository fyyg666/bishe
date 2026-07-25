package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 数据脱敏工具类单元测试
 * <p>
 * 这些方法静默失败（返回原始输入），且通过 Jackson 序列化器作用于所有用户响应 DTO，
 * 一旦回归将直接导致 PII 泄露。锁定所有边界行为以加固隐私合规安全网。
 * </p>
 */
@DisplayName("DataMaskingUtil 单元测试")
class DataMaskingUtilTest extends BaseTest {

    @Nested
    @DisplayName("手机号脱敏")
    class MaskPhoneTests {
        @Test
        void maskPhone_standard11Digit_shouldMaskMiddle4() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        void maskPhone_exactly7Chars_shouldMask() {
            // length=7 >= 7: substring(0,3)="123" + "****" + substring(3)="4567"
            assertEquals("123****4567", DataMaskingUtil.maskPhone("1234567"));
        }

        @Test
        void maskPhone_shorterThan7_shouldReturnUnchanged() {
            assertEquals("123456", DataMaskingUtil.maskPhone("123456"));
        }

        @ParameterizedTest
        @NullAndEmptySource
        void maskPhone_nullOrEmpty_shouldReturnInput(String input) {
            assertEquals(input, DataMaskingUtil.maskPhone(input));
        }
    }

    @Nested
    @DisplayName("邮箱脱敏")
    class MaskEmailTests {
        @Test
        void maskEmail_multiCharUsername_shouldKeepFirstAndLast() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        void maskEmail_singleCharUsername_shouldKeepOnlyFirst() {
            assertEquals("a***@example.com", DataMaskingUtil.maskEmail("a@example.com"));
        }

        @Test
        void maskEmail_emptyUsername_shouldReturnUnchanged() {
            assertEquals("@example.com", DataMaskingUtil.maskEmail("@example.com"));
        }

        @Test
        void maskEmail_noAtSign_shouldReturnUnchanged() {
            assertEquals("notanemail", DataMaskingUtil.maskEmail("notanemail"));
        }

        @ParameterizedTest
        @NullAndEmptySource
        void maskEmail_nullOrEmpty_shouldReturnInput(String input) {
            assertEquals(input, DataMaskingUtil.maskEmail(input));
        }
    }

    @Nested
    @DisplayName("身份证脱敏")
    class MaskIdCardTests {
        @Test
        void maskIdCard_18Digit_shouldMaskMiddle11() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        void maskIdCard_shorterThan10_shouldReturnUnchanged() {
            assertEquals("123456789", DataMaskingUtil.maskIdCard("123456789"));
        }

        @ParameterizedTest
        @NullAndEmptySource
        void maskIdCard_nullOrEmpty_shouldReturnInput(String input) {
            assertEquals(input, DataMaskingUtil.maskIdCard(input));
        }
    }

    @Nested
    @DisplayName("密码脱敏")
    class MaskPasswordTests {
        @Test
        void maskPassword_anyValue_shouldReturnFixedMask() {
            assertEquals("******", DataMaskingUtil.maskPassword("superSecretPassword123!"));
        }

        @Test
        void maskPassword_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }
    }

    @Nested
    @DisplayName("姓名脱敏")
    class MaskNameTests {
        @Test
        void maskName_twoChar_shouldMaskLast() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        void maskName_threeChar_shouldKeepFirstAndLast() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜"));
        }

        @Test
        void maskName_fourChar_shouldKeepFirstAndLast() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
        }

        @Test
        void maskName_singleChar_shouldReturnUnchanged() {
            assertEquals("张", DataMaskingUtil.maskName("张"));
        }

        @ParameterizedTest
        @NullAndEmptySource
        void maskName_nullOrEmpty_shouldReturnInput(String input) {
            assertEquals(input, DataMaskingUtil.maskName(input));
        }
    }

    @Nested
    @DisplayName("银行卡号脱敏")
    class MaskBankCardTests {
        @Test
        void maskBankCard_19Digit_shouldMaskMiddle10() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        void maskBankCard_shorterThan10_shouldReturnUnchanged() {
            assertEquals("123456789", DataMaskingUtil.maskBankCard("123456789"));
        }

        @ParameterizedTest
        @NullAndEmptySource
        void maskBankCard_nullOrEmpty_shouldReturnInput(String input) {
            assertEquals(input, DataMaskingUtil.maskBankCard(input));
        }
    }

    @Nested
    @DisplayName("地址脱敏")
    class MaskAddressTests {
        @Test
        void maskAddress_withDistrict_shouldTruncateAfterDistrict() {
            // indexOf("区")=6, keepIndex=min(6+2, 13)=8, substring(0,8)="上海市浦东新区张"
            assertEquals("上海市浦东新区张***", DataMaskingUtil.maskAddress("上海市浦东新区张江路123号"));
        }

        @Test
        void maskAddress_withCounty_shouldTruncateAfterCounty() {
            // indexOf("县")=1, keepIndex=min(1+2, 9)=3, substring(0,3)="某县某"
            assertEquals("某县某***", DataMaskingUtil.maskAddress("某县某镇某村某组"));
        }

        @Test
        void maskAddress_withCityOnly_shouldTruncateAfterCity() {
            // 第一个匹配的分隔符是"市" (index=1), keepIndex=min(3, 10)=3, substring(0,3)="某市某"
            assertEquals("某市某***", DataMaskingUtil.maskAddress("某市某地方某条路某号"));
        }

        @Test
        void maskAddress_noSeparator_longerThan6_shouldKeepFirst6() {
            assertEquals("123456***", DataMaskingUtil.maskAddress("1234567890"));
        }

        @Test
        void maskAddress_noSeparator_shorterOrEqual6_shouldReturnUnchanged() {
            assertEquals("12345", DataMaskingUtil.maskAddress("12345"));
        }

        @ParameterizedTest
        @NullAndEmptySource
        void maskAddress_nullOrEmpty_shouldReturnInput(String input) {
            assertEquals(input, DataMaskingUtil.maskAddress(input));
        }
    }

    @Nested
    @DisplayName("Jackson序列化器委托")
    class SerializerTests {
        @ParameterizedTest
        @CsvSource({
                "Phone, 13812345678, 138****5678",
                "Email, test@example.com, t***t@example.com",
                "IdCard, 310101199001011234, 310***********1234",
                "Password, anything, ******",
                "Name, 欧阳娜, 欧*娜",
                "BankCard, 6222021234567890123, 6222**********0123"
        })
        void serializers_shouldDelegateToCorrespondingMaskMethod(
                String nestedClassName, String input, String expected) throws Exception {
            String serializerClassName =
                    "com.library.system.util.DataMaskingUtil$" + nestedClassName + "Serializer";
            Class<?> serializerClass = Class.forName(serializerClassName);
            var serializer = (com.fasterxml.jackson.databind.JsonSerializer<String>)
                    serializerClass.getDeclaredConstructor().newInstance();

            var jsonGenerator = org.mockito.Mockito.mock(
                    com.fasterxml.jackson.core.JsonGenerator.class);
            serializer.serialize(input, jsonGenerator, null);

            org.mockito.Mockito.verify(jsonGenerator).writeString(expected);
        }
    }
}
