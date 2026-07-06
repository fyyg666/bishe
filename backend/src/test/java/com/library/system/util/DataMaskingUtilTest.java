package com.library.system.util;

import com.library.system.base.BaseTest;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * DataMaskingUtil 单元测试
 * <p>
 * 该工具被 {@link com.library.system.entity.User} 的 JSON 序列化器（手机号/邮箱）使用，
 * 任何回归都会直接泄露全量 PII。覆盖以下风险行为：
 * <ul>
 *   <li>各类敏感字段的脱敏规则正确性</li>
 *   <li>边界条件（null、空、过短输入）保持原值不抛异常</li>
 *   <li>Jackson 序列化器委托到工具方法，确保序列化路径不会绕过脱敏</li>
 * </ul>
 */
@DisplayName("DataMaskingUtil 数据脱敏工具测试")
class DataMaskingUtilTest extends BaseTest {

    @Nested
    @DisplayName("maskPhone 手机号脱敏")
    class MaskPhoneTests {
        @Test
        @DisplayName("标准11位手机号脱敏为 138****5678")
        void maskPhone_standard11Digits() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        @DisplayName("恰好7位 - 边界脱敏（长度 < 7 才短路）")
        void maskPhone_exactly7Chars_isMasked() {
            // 长度 < 7 触发短路；恰好7位按公式截取
            String seven = "1234567";
            assertEquals("123****4567", DataMaskingUtil.maskPhone(seven));
        }

        @Test
        @DisplayName("短于7位 - 保留原值不抛异常")
        void maskPhone_shorterThan7_returnedAsIs() {
            assertEquals("123456", DataMaskingUtil.maskPhone("123456"));
        }

        @Test
        @DisplayName("null 入参返回 null")
        void maskPhone_null_returnedAsIs() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        @DisplayName("空字符串保留原值")
        void maskPhone_empty_returnedAsIs() {
            assertEquals("", DataMaskingUtil.maskPhone(""));
        }
    }

    @Nested
    @DisplayName("maskEmail 邮箱脱敏")
    class MaskEmailTests {
        @Test
        @DisplayName("标准邮箱脱敏为 t***e@example.com")
        void maskEmail_standard() {
            assertEquals("t***e@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        @DisplayName("单字符用户名保留并追加 ***")
        void maskEmail_singleCharUser() {
            assertEquals("a***@example.com", DataMaskingUtil.maskEmail("a@example.com"));
        }

        @Test
        @DisplayName("无 @ 符号的字符串原样返回")
        void maskEmail_noAtSign_returnedAsIs() {
            assertEquals("not-an-email", DataMaskingUtil.maskEmail("not-an-email"));
        }

        @Test
        @DisplayName("null 入参返回 null")
        void maskEmail_null_returnedAsIs() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        @DisplayName("空用户名部分原样返回")
        void maskEmail_emptyUser_returnedAsIs() {
            // split("@") 在前导 @ 时会得到空字符串用户名
            assertEquals("@example.com", DataMaskingUtil.maskEmail("@example.com"));
        }
    }

    @Nested
    @DisplayName("maskIdCard 身份证脱敏")
    class MaskIdCardTests {
        @Test
        @DisplayName("18位身份证脱敏保留首3尾4")
        void maskIdCard_standard18() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        @DisplayName("短于10位 - 保留原值")
        void maskIdCard_short_returnedAsIs() {
            assertEquals("12345", DataMaskingUtil.maskIdCard("12345"));
        }

        @Test
        @DisplayName("null 入参返回 null")
        void maskIdCard_null_returnedAsIs() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }

        @Test
        @DisplayName("恰好10位 - 边界脱敏")
        void maskIdCard_exactly10() {
            assertEquals("123***********6789", DataMaskingUtil.maskIdCard("1234567890"));
        }
    }

    @Nested
    @DisplayName("maskPassword 密码脱敏")
    class MaskPasswordTests {
        @Test
        @DisplayName("任意非空密码统一返回 ******")
        void maskPassword_anyNonEmpty() {
            assertEquals("******", DataMaskingUtil.maskPassword("anyPassword123!"));
            assertEquals("******", DataMaskingUtil.maskPassword("a"));
            assertEquals("******", DataMaskingUtil.maskPassword("超长密码".repeat(50)));
        }

        @Test
        @DisplayName("null 密码返回 null")
        void maskPassword_null_returnedAsIs() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }
    }

    @Nested
    @DisplayName("maskName 姓名脱敏")
    class MaskNameTests {
        @Test
        @DisplayName("两字姓名脱敏为 张*")
        void maskName_twoChars() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("三字及以上姓名保留首尾")
        void maskName_threeOrMoreChars() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
            assertEquals("张*娜", DataMaskingUtil.maskName("张三娜娜"));
        }

        @Test
        @DisplayName("单字姓名原样返回")
        void maskName_singleChar() {
            assertEquals("张", DataMaskingUtil.maskName("张"));
        }

        @Test
        @DisplayName("空字符串原样返回")
        void maskName_empty() {
            assertEquals("", DataMaskingUtil.maskName(""));
        }

        @Test
        @DisplayName("null 入参返回 null")
        void maskName_null() {
            assertNull(DataMaskingUtil.maskName(null));
        }
    }

    @Nested
    @DisplayName("maskBankCard 银行卡脱敏")
    class MaskBankCardTests {
        @Test
        @DisplayName("19位卡号脱敏保留首4尾4")
        void maskBankCard_standard() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        @DisplayName("短于10位原样返回")
        void maskBankCard_short() {
            assertEquals("12345", DataMaskingUtil.maskBankCard("12345"));
        }

        @Test
        @DisplayName("null 入参返回 null")
        void maskBankCard_null() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }
    }

    @Nested
    @DisplayName("maskAddress 地址脱敏")
    class MaskAddressTests {
        @Test
        @DisplayName("包含 区 的地址保留到区后一位（区优先于市）")
        void maskAddress_withDistrict() {
            // 区在 separators 数组中优先级最高；keepIndex = indexOf("区") + 2
            assertEquals("上海市浦东新区张***", DataMaskingUtil.maskAddress("上海市浦东新区张江路123号"));
        }

        @Test
        @DisplayName("仅有 市 的地址保留到市后一位")
        void maskAddress_withCityOnly() {
            // 不含 区/县，命中 市：keepIndex = indexOf("市") + 2
            assertEquals("上海市人***", DataMaskingUtil.maskAddress("上海市人民广场"));
        }

        @Test
        @DisplayName("无分隔符的长地址保留前6位")
        void maskAddress_noSeparator() {
            String addr = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
            assertEquals("ABCDEF***", DataMaskingUtil.maskAddress(addr));
        }

        @Test
        @DisplayName("null 入参返回 null")
        void maskAddress_null() {
            assertNull(DataMaskingUtil.maskAddress(null));
        }

        @Test
        @DisplayName("空字符串原样返回")
        void maskAddress_empty() {
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }
    }

    @Nested
    @DisplayName("Jackson 序列化器委托")
    class SerializerTests {
        private final ObjectMapper mapper = new ObjectMapper();

        @Test
        @DisplayName("PhoneSerializer 委托到 maskPhone")
        void phoneSerializer_delegates() throws Exception {
            SimpleModule module = new SimpleModule();
            module.addSerializer(String.class, new DataMaskingUtil.PhoneSerializer());
            mapper.registerModule(module);

            String json = mapper.writeValueAsString("13812345678");
            // JSON 字符串带引号
            assertEquals("\"138****5678\"", json);
        }

        @Test
        @DisplayName("PasswordSerializer 始终输出 ******，避免泄露密码长度")
        void passwordSerializer_fixedOutput() throws Exception {
            SimpleModule module = new SimpleModule();
            module.addSerializer(String.class, new DataMaskingUtil.PasswordSerializer());
            mapper.registerModule(module);

            assertEquals("\"******\"", mapper.writeValueAsString("any-password-value"));
        }

        @Test
        @DisplayName("IdCardSerializer 委托到 maskIdCard")
        void idCardSerializer_delegates() throws Exception {
            SimpleModule module = new SimpleModule();
            module.addSerializer(String.class, new DataMaskingUtil.IdCardSerializer());
            mapper.registerModule(module);

            assertEquals("\"310***********1234\"",
                    mapper.writeValueAsString("310101199001011234"));
        }
    }
}
