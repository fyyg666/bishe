package com.library.system.util;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * {@link DataMaskingUtil} 单元测试。
 *
 * <p>覆盖理由：该工具类被 Jackson 序列化器（PhoneSerializer/EmailSerializer/...）广泛用于
 * 所有 API 响应中 PII 字段的脱敏。一旦边界条件（长度阈值、空值、非法格式）回归，
 * 将直接导致敏感信息泄露或正常数据被破坏，属核心共享工具、零现有覆盖。</p>
 */
@DisplayName("DataMaskingUtil 单元测试 — PII 脱敏边界与等价类")
class DataMaskingUtilTest {

    // =====================================================================
    // maskPhone: length < 7 边界
    // =====================================================================
    @Nested
    @DisplayName("maskPhone — 手机号脱敏")
    class MaskPhoneTests {

        @Test
        @DisplayName("null 输入应原样返回 null")
        void nullInput_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        @DisplayName("长度6（恰低于阈值7）应原样返回，避免截断出非法格式")
        void lengthSix_shouldReturnAsIs() {
            String input = "123456";
            assertEquals("123456", DataMaskingUtil.maskPhone(input));
        }

        @Test
        @DisplayName("长度7（最小可脱敏长度）应正确脱敏")
        void lengthSeven_minimumMaskable_shouldMask() {
            // 长度7: substring(0,3) + "****" + substring(3) -> 3+4+3=10 字符
            assertEquals("123****4567", DataMaskingUtil.maskPhone("1234567"));
        }

        @Test
        @DisplayName("标准11位手机号应脱敏为 138****5678")
        void standardPhone_shouldMaskMiddleFour() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        @DisplayName("含分隔符的长号码应仅按字符位置脱敏（不解析格式）")
        void phoneWithSeparators_treatedAsRawString() {
            // 国际格式 +86-138-1234-5678 长度16 > 7
            String result = DataMaskingUtil.maskPhone("+86-138-1234-5678");
            assertEquals("+86****5678", result);
        }
    }

    // =====================================================================
    // maskEmail: 含@判定 + 用户名长度等价类
    // =====================================================================
    @Nested
    @DisplayName("maskEmail — 邮箱脱敏")
    class MaskEmailTests {

        @Test
        @DisplayName("null 应原样返回")
        void nullInput_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        @DisplayName("不含@的字符串应原样返回（非邮箱格式）")
        void noAtSign_shouldReturnAsIs() {
            assertEquals("not-an-email", DataMaskingUtil.maskEmail("not-an-email"));
        }

        @Test
        @DisplayName("空用户名（@前为空）应原样返回，避免产生 ***@domain 的误导")
        void emptyLocalPart_shouldReturnAsIs() {
            assertEquals("@example.com", DataMaskingUtil.maskEmail("@example.com"));
        }

        @Test
        @DisplayName("多个@（非法邮箱）应原样返回，避免基于 split 误判")
        void multipleAtSigns_shouldReturnAsIs() {
            // split("@") 会得到 3 段，length != 2 → 原样返回
            assertEquals("a@b@c.com", DataMaskingUtil.maskEmail("a@b@c.com"));
        }

        @Test
        @DisplayName("单字符用户名应直接保留并补 ***@domain")
        void singleCharLocal_shouldKeepAndAppendMask() {
            assertEquals("a***@b.com", DataMaskingUtil.maskEmail("a@b.com"));
        }

        @Test
        @DisplayName("两字符用户名应保留首尾，中间用 *** 替代")
        void twoCharLocal_shouldKeepBothAndMaskMiddle() {
            assertEquals("a***b@b.com", DataMaskingUtil.maskEmail("ab@b.com"));
        }

        @Test
        @DisplayName("多字符用户名应保留首尾字符")
        void multiCharLocal_shouldKeepFirstAndLast() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }
    }

    // =====================================================================
    // maskIdCard: length < 10 边界
    // =====================================================================
    @Nested
    @DisplayName("maskIdCard — 身份证脱敏")
    class MaskIdCardTests {

        @Test
        @DisplayName("null 应原样返回")
        void nullInput_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }

        @Test
        @DisplayName("长度9（恰低于阈值10）应原样返回")
        void lengthNine_shouldReturnAsIs() {
            assertEquals("123456789", DataMaskingUtil.maskIdCard("123456789"));
        }

        @Test
        @DisplayName("长度10（最小可脱敏长度）应脱敏")
        void lengthTen_minimumMaskable_shouldMask() {
            // substring(0,3) + 11个* + substring(6) = 3+11+4=18 字符
            assertEquals("123***********7890", DataMaskingUtil.maskIdCard("1234567890"));
        }

        @Test
        @DisplayName("标准18位身份证应脱敏为 310***********1234")
        void standardIdCard_shouldMaskMiddle() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }
    }

    // =====================================================================
    // maskPassword: 永远返回固定占位
    // =====================================================================
    @Nested
    @DisplayName("maskPassword — 密码脱敏")
    class MaskPasswordTests {

        @Test
        @DisplayName("null 应原样返回 null")
        void nullInput_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }

        @Test
        @DisplayName("任意密码应统一返回 ****** 固定占位（不泄漏长度）")
        void anyPassword_shouldReturnFixedMask() {
            assertEquals("******", DataMaskingUtil.maskPassword("1"));
            assertEquals("******", DataMaskingUtil.maskPassword("aVeryLongAndComplexPassword!123"));
        }
    }

    // =====================================================================
    // maskName: 长度1/2/>2 三种等价类
    // =====================================================================
    @Nested
    @DisplayName("maskName — 姓名脱敏")
    class MaskNameTests {

        @Test
        @DisplayName("null 应原样返回")
        void nullInput_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskName(null));
        }

        @Test
        @DisplayName("空串应原样返回")
        void emptyString_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskName(""));
        }

        @Test
        @DisplayName("单字姓名应原样返回（无法脱敏）")
        void singleCharName_shouldReturnAsIs() {
            assertEquals("张", DataMaskingUtil.maskName("张"));
        }

        @Test
        @DisplayName("两字姓名应保留首字，末字替换为 *")
        void twoCharName_shouldMaskLast() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("多字姓名应保留首尾，中间替换为 *")
        void multiCharName_shouldKeepFirstAndLast() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
            assertEquals("诸*亮", DataMaskingUtil.maskName("诸葛亮"));
        }
    }

    // =====================================================================
    // maskBankCard: length < 10 边界
    // =====================================================================
    @Nested
    @DisplayName("maskBankCard — 银行卡脱敏")
    class MaskBankCardTests {

        @Test
        @DisplayName("null 应原样返回")
        void nullInput_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }

        @Test
        @DisplayName("长度9（恰低于阈值10）应原样返回")
        void lengthNine_shouldReturnAsIs() {
            assertEquals("123456789", DataMaskingUtil.maskBankCard("123456789"));
        }

        @Test
        @DisplayName("长度10（最小可脱敏长度）应脱敏")
        void lengthTen_minimumMaskable_shouldMask() {
            assertEquals("1234**********7890", DataMaskingUtil.maskBankCard("1234567890"));
        }

        @Test
        @DisplayName("标准19位卡号应脱敏为 6222**********0123")
        void standardBankCard_shouldMaskMiddle() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }
    }

    // =====================================================================
    // maskAddress: 分隔符优先级与无分隔符回退
    // =====================================================================
    @Nested
    @DisplayName("maskAddress — 地址脱敏")
    class MaskAddressTests {

        @Test
        @DisplayName("null 应原样返回")
        void nullInput_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskAddress(null));
        }

        @Test
        @DisplayName("空串应原样返回")
        void emptyString_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }

        @Test
        @DisplayName("短地址（≤6 字符）且无分隔符应原样返回")
        void shortAddressNoSeparator_shouldReturnAsIs() {
            assertEquals("短地址", DataMaskingUtil.maskAddress("短地址"));
        }

        @Test
        @DisplayName("长地址无分隔符应只保留前6字符 + ***")
        void longAddressNoSeparator_shouldKeepFirstSix() {
            // length=8 > 6, substring(0,6) = "无分隔符地址"（6 字符）
            assertEquals("无分隔符地址***", DataMaskingUtil.maskAddress("无分隔符地址测试"));
        }

        @Test
        @DisplayName("含'区'的地址应优先匹配区，保留到区后一位")
        void addressWithDistrict_shouldPreferDistrict() {
            // indexOf("区")=6, keepIndex=min(6+2, 14)=8 → substring(0,8) = "上海市浦东新区张"
            // 注：方法 javadoc 描述的 "上海市浦东新区" 与实际行为不一致，测试锁定实际行为
            String result = DataMaskingUtil.maskAddress("上海市浦东新区张江路123号");
            assertEquals("上海市浦东新区张***", result,
                    "锁定当前实现：保留至 '区' 后一位 + ***");
        }

        @Test
        @DisplayName("含'县'但无'区'的地址应使用县作为分隔")
        void addressWithCounty_shouldUseCountyWhenNoDistrict() {
            // indexOf("县")=2, keepIndex=min(2+2, 7)=4 → substring(0,4) = "密云县某"
            assertEquals("密云县某***", DataMaskingUtil.maskAddress("密云县某镇某村"));
        }

        @Test
        @DisplayName("分隔符位于末尾时不进入脱敏分支（index+1 不小于 length）")
        void separatorAtEnd_shouldFallBackToFirstSix() {
            // "北京市" 长度3，indexOf("市")=2，但 index+1=3 不 < length(3) → 不进入分支
            // 后续 length <= 6 → 原样返回
            assertEquals("北京市", DataMaskingUtil.maskAddress("北京市"));
        }
    }

    // =====================================================================
    // Jackson 序列化器委托验证：使用真实 JsonGenerator 验证写出内容
    // （避免 mock JsonGenerator：Mockito-inline 在新 JDK 上无法 instrument
    //   Jackson 抽象类的复杂类型层级）
    // =====================================================================
    @Nested
    @DisplayName("Jackson 序列化器应委托给对应静态方法")
    class SerializerDelegationTests {

        /**
         * 在数组上下文中调用 serializer.serialize(value, gen, null)，
         * 返回生成的 JSON 文本（形如 {@code ["masked"]}）。
         */
        private String serializeWithArray(DataMaskingUtil.PhoneSerializer proxy,
                                          String value) throws Exception {
            return serializeAny(proxy, value);
        }

        @SuppressWarnings("unchecked")
        private <T extends com.fasterxml.jackson.databind.JsonSerializer<String>>
            String serializeAny(T serializer, String value) throws Exception {
            StringWriter sw = new StringWriter();
            try (JsonGenerator gen = new JsonFactory().createGenerator(sw)) {
                gen.writeStartArray();
                serializer.serialize(value, gen, null);
                gen.writeEndArray();
            }
            return sw.toString();
        }

        @Test
        @DisplayName("PhoneSerializer 应将值委托给 maskPhone 写出")
        void phoneSerializer_shouldDelegateToMaskPhone() throws Exception {
            String json = serializeAny(new DataMaskingUtil.PhoneSerializer(), "13812345678");
            assertEquals("[\"138****5678\"]", json);
        }

        @Test
        @DisplayName("EmailSerializer 应将值委托给 maskEmail 写出")
        void emailSerializer_shouldDelegateToMaskEmail() throws Exception {
            String json = serializeAny(new DataMaskingUtil.EmailSerializer(), "test@example.com");
            assertEquals("[\"t***t@example.com\"]", json);
        }

        @Test
        @DisplayName("IdCardSerializer 应将值委托给 maskIdCard 写出")
        void idCardSerializer_shouldDelegateToMaskIdCard() throws Exception {
            String json = serializeAny(new DataMaskingUtil.IdCardSerializer(), "310101199001011234");
            assertEquals("[\"310***********1234\"]", json);
        }

        @Test
        @DisplayName("PasswordSerializer 应统一写出 ****** 占位")
        void passwordSerializer_shouldDelegateToMaskPassword() throws Exception {
            String json = serializeAny(new DataMaskingUtil.PasswordSerializer(), "anySecretPwd");
            assertEquals("[\"******\"]", json);
        }

        @Test
        @DisplayName("NameSerializer 应将值委托给 maskName 写出")
        void nameSerializer_shouldDelegateToMaskName() throws Exception {
            String json = serializeAny(new DataMaskingUtil.NameSerializer(), "张三");
            assertEquals("[\"张*\"]", json);
        }

        @Test
        @DisplayName("BankCardSerializer 应将值委托给 maskBankCard 写出")
        void bankCardSerializer_shouldDelegateToMaskBankCard() throws Exception {
            String json = serializeAny(new DataMaskingUtil.BankCardSerializer(), "6222021234567890123");
            assertEquals("[\"6222**********0123\"]", json);
        }
    }
}
