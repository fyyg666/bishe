package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link DataMaskingUtil} 单元测试
 * <p>
 * 该工具类通过 Jackson 序列化器在响应中广泛使用，负责对手机号、邮箱、身份证、姓名、
 * 银行卡、地址等敏感 PII 进行脱敏。任何边界条件回归都可能导致敏感信息泄露，
 * 因此针对每个掩码方法覆盖 null/空/过短/边界长度/正常长度 等场景。
 * </p>
 */
@DisplayName("DataMaskingUtil 脱敏工具测试")
class DataMaskingUtilTest extends BaseTest {

    // ==================== 手机号脱敏 ====================
    @Nested
    @DisplayName("maskPhone: 手机号脱敏")
    class MaskPhoneTest {

        @Test
        @DisplayName("null 输入原样返回 null")
        void maskPhone_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPhone(null));
        }

        @Test
        @DisplayName("长度小于7不进行脱敏（边界：6位）")
        void maskPhone_tooShort_shouldReturnAsIs() {
            String shortPhone = "123456";
            assertEquals(shortPhone, DataMaskingUtil.maskPhone(shortPhone));
        }

        @Test
        @DisplayName("标准11位手机号保留前3后4，中间4位替换为*")
        void maskPhone_standard11_shouldMaskMiddle() {
            assertEquals("138****5678", DataMaskingUtil.maskPhone("13812345678"));
        }

        @Test
        @DisplayName("带国际区号的手机号同样按前3后4脱敏")
        void maskPhone_withCountryCode_shouldMaskByPosition() {
            // 13位: +8613812345678 -> 前3 + **** + 后4
            assertEquals("+86****5678", DataMaskingUtil.maskPhone("+8613812345678"));
        }
    }

    // ==================== 邮箱脱敏 ====================
    @Nested
    @DisplayName("maskEmail: 邮箱脱敏")
    class MaskEmailTest {

        @Test
        @DisplayName("null 输入原样返回 null")
        void maskEmail_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskEmail(null));
        }

        @Test
        @DisplayName("不含@符号的字符串原样返回")
        void maskEmail_noAtSign_shouldReturnAsIs() {
            assertEquals("notanemail", DataMaskingUtil.maskEmail("notanemail"));
        }

        @Test
        @DisplayName("用户名为空（@在前）原样返回")
        void maskEmail_emptyUsername_shouldReturnAsIs() {
            assertEquals("@example.com", DataMaskingUtil.maskEmail("@example.com"));
        }

        @Test
        @DisplayName("单字符用户名保留并补***")
        void maskEmail_singleCharUsername_shouldKeepAndMask() {
            assertEquals("t***@example.com", DataMaskingUtil.maskEmail("t@example.com"));
        }

        @Test
        @DisplayName("多字符用户名保留首尾字符，中间替换为***")
        void maskEmail_multiCharUsername_shouldKeepFirstAndLast() {
            assertEquals("t***t@example.com", DataMaskingUtil.maskEmail("test@example.com"));
        }
    }

    // ==================== 身份证脱敏 ====================
    @Nested
    @DisplayName("maskIdCard: 身份证脱敏")
    class MaskIdCardTest {

        @Test
        @DisplayName("null 输入原样返回 null")
        void maskIdCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskIdCard(null));
        }

        @Test
        @DisplayName("长度小于10不脱敏（边界：9位）")
        void maskIdCard_tooShort_shouldReturnAsIs() {
            String shortId = "123456789";
            assertEquals(shortId, DataMaskingUtil.maskIdCard(shortId));
        }

        @Test
        @DisplayName("18位身份证保留前3后4，中间替换为11个*")
        void maskIdCard_18digits_shouldMaskMiddle() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("310101199001011234"));
        }

        @Test
        @DisplayName("15位老身份证同样保留前3后4")
        void maskIdCard_15digits_shouldMaskMiddle() {
            assertEquals("310***********1234", DataMaskingUtil.maskIdCard("3101019001011234"));
        }
    }

    // ==================== 密码脱敏 ====================
    @Nested
    @DisplayName("maskPassword: 密码脱敏")
    class MaskPasswordTest {

        @Test
        @DisplayName("null 输入原样返回 null")
        void maskPassword_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskPassword(null));
        }

        @Test
        @DisplayName("任意非空密码统一替换为******")
        void maskPassword_anyValue_shouldReturnFixedMask() {
            assertEquals("******", DataMaskingUtil.maskPassword("short"));
            assertEquals("******", DataMaskingUtil.maskPassword("a-very-long-and-complex-password-123!@#"));
        }
    }

    // ==================== 姓名脱敏 ====================
    @Nested
    @DisplayName("maskName: 姓名脱敏")
    class MaskNameTest {

        @Test
        @DisplayName("null 输入原样返回 null")
        void maskName_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskName(null));
        }

        @Test
        @DisplayName("空字符串原样返回")
        void maskName_empty_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskName(""));
        }

        @Test
        @DisplayName("单字姓名原样返回")
        void maskName_singleChar_shouldReturnAsIs() {
            assertEquals("张", DataMaskingUtil.maskName("张"));
        }

        @Test
        @DisplayName("两字姓名保留首字，第二字替换为*")
        void maskName_twoChars_shouldKeepFirstOnly() {
            assertEquals("张*", DataMaskingUtil.maskName("张三"));
        }

        @Test
        @DisplayName("三字以上姓名保留首尾，中间替换为*")
        void maskName_moreThanTwoChars_shouldKeepFirstAndLast() {
            assertEquals("欧*娜", DataMaskingUtil.maskName("欧阳娜娜"));
            assertEquals("张*三", DataMaskingUtil.maskName("张小三"));
        }
    }

    // ==================== 银行卡脱敏 ====================
    @Nested
    @DisplayName("maskBankCard: 银行卡脱敏")
    class MaskBankCardTest {

        @Test
        @DisplayName("null 输入原样返回 null")
        void maskBankCard_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskBankCard(null));
        }

        @Test
        @DisplayName("长度小于10不脱敏（边界：9位）")
        void maskBankCard_tooShort_shouldReturnAsIs() {
            String shortCard = "123456789";
            assertEquals(shortCard, DataMaskingUtil.maskBankCard(shortCard));
        }

        @Test
        @DisplayName("16位银行卡保留前4后4，中间替换为10个*")
        void maskBankCard_16digits_shouldMaskMiddle() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234560123"));
        }

        @Test
        @DisplayName("19位银行卡同样保留前4后4")
        void maskBankCard_19digits_shouldMaskMiddle() {
            assertEquals("6222**********0123", DataMaskingUtil.maskBankCard("6222021234567890123"));
        }
    }

    // ==================== 地址脱敏 ====================
    @Nested
    @DisplayName("maskAddress: 地址脱敏")
    class MaskAddressTest {

        @Test
        @DisplayName("null 输入原样返回 null")
        void maskAddress_null_shouldReturnNull() {
            assertNull(DataMaskingUtil.maskAddress(null));
        }

        @Test
        @DisplayName("空字符串原样返回")
        void maskAddress_empty_shouldReturnEmpty() {
            assertEquals("", DataMaskingUtil.maskAddress(""));
        }

        @Test
        @DisplayName("短地址（≤6字符）且无分隔符原样返回")
        void maskAddress_shortNoSeparator_shouldReturnAsIs() {
            assertEquals("abc", DataMaskingUtil.maskAddress("abc"));
        }

        @Test
        @DisplayName("长地址无分隔符仅保留前6字符并补***")
        void maskAddress_longNoSeparator_shouldTruncateToSixChars() {
            assertEquals("abcdef***", DataMaskingUtil.maskAddress("abcdefghijk"));
        }

        @Test
        @DisplayName("含'区'的地址优先按区分隔，保留到区后1字符")
        void maskAddress_withDistrict_shouldTruncateAfterDistrict() {
            // 北(0)京(1)市(2)朝(3)阳(4)区(5)建(6)国(7)路(8)1(9)号(10) -> 保留到 index+2=7
            assertEquals("北京市朝阳区建***", DataMaskingUtil.maskAddress("北京市朝阳区建国路1号"));
        }

        @Test
        @DisplayName("含'县'但不含'区'的地址按县分隔")
        void maskAddress_withCounty_shouldTruncateAfterCounty() {
            // 北(0)京(1)市(2)密(3)云(4)县(5)某(6)镇(7) -> 保留到 index+2=7
            assertEquals("北京市密云县某***", DataMaskingUtil.maskAddress("北京市密云县某镇"));
        }

        @Test
        @DisplayName("仅含'市'（且市后还有字符）的地址按市分隔，保留到市后1字符")
        void maskAddress_withCityOnly_shouldTruncateAfterCity() {
            // 上(0)海(1)市(2)浦(3)东(4) -> 市在 index=2，保留到 min(4,5)=4
            assertEquals("上海市浦***", DataMaskingUtil.maskAddress("上海市浦东"));
        }

        @Test
        @DisplayName("分隔符为地址末尾字符时（index+1 == length）原样返回")
        void maskAddress_separatorAtEnd_shouldReturnAsIs() {
            // 上(0)海(1)市(2) -> 市在 index=2，index+1=3 == length=3，条件不满足
            // 又 length(3) <= 6，因此原样返回
            assertEquals("上海市", DataMaskingUtil.maskAddress("上海市"));
        }

        @Test
        @DisplayName("同时含'区'和'市'时优先按'区'分隔（区在分隔符数组中靠前）")
        void maskAddress_withBothDistrictAndCity_shouldPreferDistrict() {
            // 上(0)海(1)市(2)浦(3)东(4)新(5)区(6)张(7)江(8)路(9) -> 保留到 index+2=8
            assertEquals("上海市浦东新区张***", DataMaskingUtil.maskAddress("上海市浦东新区张江路123号"));
        }
    }

    // ==================== Jackson 序列化器 ====================
    @Nested
    @DisplayName("Jackson 序列化器: 委托对应掩码方法")
    class SerializerTest {

        @Test
        @DisplayName("PhoneSerializer 委托 maskPhone 写入脱敏后的手机号")
        void phoneSerializer_delegatesToMaskPhone() throws Exception {
            java.io.StringWriter sw = new java.io.StringWriter();
            com.fasterxml.jackson.core.JsonGenerator gen =
                    new com.fasterxml.jackson.core.JsonFactory().createGenerator(sw);
            DataMaskingUtil.PhoneSerializer serializer = new DataMaskingUtil.PhoneSerializer();
            serializer.serialize("13812345678", gen, null);
            gen.flush();
            // writeString 输出 JSON 字符串字面量（含双引号）
            assertEquals("\"138****5678\"", sw.toString());
        }

        @Test
        @DisplayName("EmailSerializer 委托 maskEmail 写入脱敏后的邮箱")
        void emailSerializer_delegatesToMaskEmail() throws Exception {
            java.io.StringWriter sw = new java.io.StringWriter();
            com.fasterxml.jackson.core.JsonGenerator gen =
                    new com.fasterxml.jackson.core.JsonFactory().createGenerator(sw);
            DataMaskingUtil.EmailSerializer serializer = new DataMaskingUtil.EmailSerializer();
            serializer.serialize("test@example.com", gen, null);
            gen.flush();
            assertEquals("\"t***t@example.com\"", sw.toString());
        }

        @Test
        @DisplayName("PasswordSerializer 委托 maskPassword 写入固定掩码")
        void passwordSerializer_delegatesToMaskPassword() throws Exception {
            java.io.StringWriter sw = new java.io.StringWriter();
            com.fasterxml.jackson.core.JsonGenerator gen =
                    new com.fasterxml.jackson.core.JsonFactory().createGenerator(sw);
            DataMaskingUtil.PasswordSerializer serializer = new DataMaskingUtil.PasswordSerializer();
            serializer.serialize("anyPassword", gen, null);
            gen.flush();
            assertEquals("\"******\"", sw.toString());
        }
    }
}
