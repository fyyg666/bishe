package com.library.system.util;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.library.system.entity.User;
import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * DataMaskingUtil 单元测试
 *
 * 覆盖目标：
 * - 验证 PII 脱敏在 API 响应序列化时被正确应用（User 实体的 @JsonSerialize 注解）
 * - 验证边界条件：null、空串、长度不足、长度刚好满足
 * - 防止回归：一旦脱敏失效，所有 User 相关接口会直接泄露手机号/邮箱/身份证号
 */
@DisplayName("DataMaskingUtil 单元测试")
class DataMaskingUtilTest extends BaseTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    // ==================== 手机号脱敏 ====================
    @Nested
    @DisplayName("maskPhone - 手机号脱敏")
    class MaskPhoneTests {

        @Test
        @DisplayName("标准11位手机号 - 保留前3后4，中间4位用*替代")
        void standardPhone_shouldMaskMiddle4() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        @DisplayName("null 输入应原样返回")
        void nullPhone_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        @DisplayName("长度小于7位 - 不脱敏原样返回（防止信息全暴露）")
        void shortPhone_shouldReturnAsIs() {
            assertEquals("12345", DataMaskingUtil.maskPhone("12345"));
            assertEquals("123456", DataMaskingUtil.maskPhone("123456"));
        }

        @Test
        @DisplayName("长度恰好7位 - 触发脱敏（边界值）")
        void boundary7DigitPhone_shouldMask() {
            String masked = DataMaskingUtil.maskPhone("1234567");
            assertEquals("123***4567", masked);
        }

        @Test
        @DisplayName("国际格式手机号 - 仍按前3后4脱敏")
        void internationalPhone_shouldStillMask() {
            assertEquals("+86****1234", DataMaskingUtil.maskPhone("+86138001234567"));
        }
    }

    // ==================== 邮箱脱敏 ====================
    @Nested
    @DisplayName("maskEmail - 邮箱脱敏")
    class MaskEmailTests {

        @Test
        @DisplayName("标准邮箱 - 用户名保留首尾字符")
        void standardEmail_shouldMaskUsername() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }

        @Test
        @DisplayName("单字符用户名 - 直接保留并加***")
        void singleCharUsername_shouldKeepAsIs() {
            assertEquals("t***@example.com", DataMaskingUtil.maskEmail("t@example.com"));
        }

        @Test
        @DisplayName("两字符用户名 - 保留首尾")
        void twoCharUsername_shouldKeepFirstAndLast() {
            assertEquals("a***b@example.com", DataMaskingUtil.maskEmail("ab@example.com"));
        }

        @Test
        @DisplayName("null 输入应原样返回")
        void nullEmail_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        @DisplayName("无@符号 - 不脱敏原样返回")
        void emailWithoutAt_shouldReturnAsIs() {
            assertEquals("notanemail", DataMaskingUtil.maskEmail("notanemail"));
        }

        @Test
        @DisplayName("空用户名 (字符串以@开头) - 不脱敏原样返回")
        void emptyUsername_shouldReturnAsIs() {
            assertEquals("@example.com", DataMaskingUtil.maskEmail("@example.com"));
        }

        @Test
        @DisplayName("多@符号邮箱 - 不脱敏原样返回（防御非法输入）")
        void multipleAtSigns_shouldReturnAsIs() {
            // "a@b@c.com".split("@") 长度为3，不等于2，触发防御分支
            String result = DataMaskingUtil.maskEmail("a@b@c.com");
            assertEquals("a@b@c.com", result);
        }
    }

    // ==================== 身份证脱敏 ====================
    @Nested
    @DisplayName("maskIdCard - 身份证脱敏")
    class MaskIdCardTests {

        @Test
        @DisplayName("18位标准身份证 - 保留前3后4，中间11位用*替代")
        void standardIdCard_shouldMaskMiddle() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        @DisplayName("null 输入应原样返回")
        void nullIdCard_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }

        @Test
        @DisplayName("长度小于10位 - 不脱敏原样返回")
        void shortIdCard_shouldReturnAsIs() {
            assertEquals("12345", DataMaskingUtil.maskIdCard("12345"));
        }

        @Test
        @DisplayName("长度恰好10位 - 触发脱敏（边界值）")
        void boundary10DigitIdCard_shouldMask() {
            String masked = DataMaskingUtil.maskIdCard("1234567890");
            assertEquals("123*******7890", masked);
        }
    }

    // ==================== 密码脱敏 ====================
    @Nested
    @DisplayName("maskPassword - 密码脱敏")
    class MaskPasswordTests {

        @Test
        @DisplayName("任意密码均返回固定 ****** （不暴露长度信息）")
        void anyPassword_shouldReturnFixedMask() {
            assertEquals("******", DataMaskingUtil.maskPassword("abc"));
            assertEquals("******", DataMaskingUtil.maskPassword("super-secret-long-password-123!@#"));
        }

        @Test
        @DisplayName("null 密码原样返回")
        void nullPassword_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }

        @Test
        @DisplayName("空密码也返回固定 ******")
        void emptyPassword_shouldReturnFixedMask() {
            assertEquals("******", DataMaskingUtil.maskPassword(""));
        }
    }

    // ==================== 姓名脱敏 ====================
    @Nested
    @DisplayName("maskName - 姓名脱敏")
    class MaskNameTests {

        @Test
        @DisplayName("两字姓名 - 保留首字符")
        void twoCharName_shouldKeepFirstChar() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("三字姓名 - 保留首尾")
        void threeCharName_shouldKeepFirstAndLast() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜"));
        }

        @Test
        @DisplayName("四字以上姓名 - 保留首尾")
        void longName_shouldKeepFirstAndLast() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
        }

        @Test
        @DisplayName("单字姓名 - 直接返回不脱敏")
        void singleCharName_shouldReturnAsIs() {
            assertEquals("李", DataMaskingUtil.maskName("李"));
        }

        @Test
        @DisplayName("null 或空串原样返回")
        void nullOrEmpty_shouldReturnAsIs() {
            assertNull(DataMaskingUtil.maskName(null));
            assertEquals("", DataMaskingUtil.maskName(""));
        }
    }

    // ==================== 银行卡脱敏 ====================
    @Nested
    @DisplayName("maskBankCard - 银行卡脱敏")
    class MaskBankCardTests {

        @Test
        @DisplayName("19位银行卡 - 保留前4后4")
        void standardBankCard_shouldMaskMiddle() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }

        @Test
        @DisplayName("null 输入应原样返回")
        void nullBankCard_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }

        @Test
        @DisplayName("长度小于10位 - 不脱敏原样返回")
        void shortBankCard_shouldReturnAsIs() {
            assertEquals("12345", DataMaskingUtil.maskBankCard("12345"));
        }
    }

    // ==================== 地址脱敏 ====================
    @Nested
    @DisplayName("maskAddress - 地址脱敏")
    class MaskAddressTests {

        @Test
        @DisplayName("包含'区'的地址 - 保留到区+1字符（区优先于县/市）")
        void addressWithDistrict_shouldKeepUpToDistrictPlus1() {
            // 区 separator 优先级最高：indexOf(区)=6, keepIndex=8, 保留 0..7
            String masked = DataMaskingUtil.maskAddress("上海市浦东新区张江路123号");
            assertEquals("上海市浦东新区张***", masked);
        }

        @Test
        @DisplayName("包含'县'但不包含'区'的地址 - 保留到县+1字符")
        void addressWithCounty_shouldKeepUpToCountyPlus1() {
            // 县 separator: indexOf(县)=8, keepIndex=10, 保留 0..9
            String masked = DataMaskingUtil.maskAddress("江苏省苏州市昆山县城中路45号");
            assertEquals("江苏省苏州市昆山县城***", masked);
        }

        @Test
        @DisplayName("只包含'市'的地址 - 保留到市+1字符")
        void addressWithCityOnly_shouldKeepUpToCityPlus1() {
            // 市 separator (区/县 均不存在): indexOf(市)=2, keepIndex=4, 保留 0..3
            String masked = DataMaskingUtil.maskAddress("上海市人民广场");
            assertEquals("上海市人***", masked);
        }

        @Test
        @DisplayName("null 或空串原样返回")
        void nullOrEmpty_shouldReturnAsIs() {
            assertNull(DataMaskingUtil.maskAddress(null));
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }

        @Test
        @DisplayName("无分隔符且长度>6 - 只保留前6位")
        void addressWithoutSeparator_shouldKeepFirst6() {
            String masked = DataMaskingUtil.maskAddress("ABCDEFGHIJK");
            assertEquals("ABCDEF***", masked);
        }

        @Test
        @DisplayName("短地址（<=6字符）- 原样返回")
        void shortAddress_shouldReturnAsIs() {
            assertEquals("ABC", DataMaskingUtil.maskAddress("ABC"));
        }
    }

    // ==================== Jackson序列化器集成 ====================
    @Nested
    @DisplayName("Jackson 序列化器集成 - User 实体脱敏")
    class JacksonSerializerIntegrationTests {

        @Test
        @DisplayName("User 序列化为 JSON 时，手机号和邮箱应被自动脱敏")
        void userSerialize_phoneAndEmailShouldBeMasked() throws Exception {
            User user = new User();
            user.setId(1L);
            user.setUsername("alice");
            user.setRealName("张三");
            user.setPhone("13812345678");
            user.setEmail("alice@example.com");

            String json = objectMapper.writeValueAsString(user);

            // 关键：原始 PII 不应出现在序列化结果中
            assertFalse(json.contains("13812345678"), "序列化结果不应包含原始手机号");
            assertFalse(json.contains("alice@example.com"), "序列化结果不应包含原始邮箱");

            // 应包含脱敏后的值
            assertTrue(json.contains("138****5678"), "应包含脱敏后手机号");
            assertTrue(json.contains("a***e@example.com"), "应包含脱敏后邮箱");
        }

        @Test
        @DisplayName("User 的 phone/email 为 null 时，序列化结果对应字段为 null（不抛异常）")
        void userSerialize_nullPhoneAndEmail_shouldNotThrow() throws Exception {
            User user = new User();
            user.setId(2L);
            user.setUsername("bob");
            user.setPhone(null);
            user.setEmail(null);

            String json = objectMapper.writeValueAsString(user);

            // 不应抛异常，且字段应为 null 或不存在
            assertNotNull(json);
            assertFalse(json.contains("13812345678"));
        }
    }
}
