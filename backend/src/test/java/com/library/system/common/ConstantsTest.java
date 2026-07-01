package com.library.system.common;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Constants 安全常量回归测试
 *
 * <p>覆盖范围：{@link Constants.Security#generateDefaultPassword(java.security.SecureRandom)}
 * 该方法由 HIGH-4 修复引入，替换原硬编码弱密码 "123456"，被 {@code ReaderServiceImpl.resetPassword}
 * 下游调用。修复前无任何测试覆盖，若回退为常量或放宽字符集将静默 reintroduce 安全漏洞。</p>
 */
@DisplayName("Constants 安全常量测试")
class ConstantsTest extends BaseTest {

    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * 易混淆字符集 — generateDefaultPassword 的安全设计明确排除这些字符（0/O、1/I/l 等），
     * 防止用户阅读/输入密码时产生歧义。此常量用于回归断言：字符集若被意外放宽包含这些字符，测试应失败。
     * 与 Constants.Security.PASSWORD_CHARS 的设计意图保持一致。
     */
    private static final String AMBIGUOUS_CHARS = "0O1Iilo";

    @Nested
    @DisplayName("generateDefaultPassword 随机默认密码生成")
    class GenerateDefaultPasswordTests {

        @Test
        @DisplayName("生成的密码长度应为 12 位（DEFAULT_PASSWORD_LENGTH）")
        void generateDefaultPassword_shouldReturnConfiguredLength() {
            String password = Constants.Security.generateDefaultPassword(RANDOM);
            assertEquals(Constants.Security.DEFAULT_PASSWORD_LENGTH, password.length(),
                    "默认密码长度必须为 12 位");
        }

        @Test
        @DisplayName("密码不得为硬编码的弱密码 123456")
        void generateDefaultPassword_shouldNotBeHardcodedWeakPassword() {
            String password = Constants.Security.generateDefaultPassword(RANDOM);
            assertNotEquals("123456", password, "不得回退到硬编码弱密码");
            assertTrue(password.length() >= 8, "密码不得短于 8 位");
        }

        @Test
        @DisplayName("多次生成应产生不同结果（随机性，防止退化为常量）")
        void generateDefaultPassword_shouldProduceDifferentValuesAcrossCalls() {
            Set<String> generated = new HashSet<>();
            for (int i = 0; i < 50; i++) {
                generated.add(Constants.Security.generateDefaultPassword(RANDOM));
            }
            assertTrue(generated.size() > 1,
                    "50 次生成应产生不止一个不同结果，实际不同值数量: " + generated.size());
        }

        @RepeatedTest(20)
        @DisplayName("密码不得包含易混淆字符 0/O/1/I/i/l/o")
        void generateDefaultPassword_shouldExcludeAmbiguousCharacters() {
            String password = Constants.Security.generateDefaultPassword(RANDOM);
            for (char c : AMBIGUOUS_CHARS.toCharArray()) {
                assertFalse(password.indexOf(c) >= 0,
                        "密码不得包含易混淆字符 '" + c + "'，实际密码: " + password);
            }
        }

        @RepeatedTest(20)
        @DisplayName("密码每个字符均应来自安全字符集（字母+数字 2-9+受限符号 @#$%）")
        void generateDefaultPassword_shouldOnlyUseSafeCharset() {
            String password = Constants.Security.generateDefaultPassword(RANDOM);
            for (char c : password.toCharArray()) {
                boolean isUpper = c >= 'A' && c <= 'Z';
                boolean isLower = c >= 'a' && c <= 'z';
                boolean isDigit = c >= '2' && c <= '9';
                boolean isSymbol = c == '@' || c == '#' || c == '$' || c == '%';
                assertTrue(isUpper || isLower || isDigit || isSymbol,
                        "密码包含非安全字符集字符 '" + c + "'，实际密码: " + password);
            }
        }
    }
}
