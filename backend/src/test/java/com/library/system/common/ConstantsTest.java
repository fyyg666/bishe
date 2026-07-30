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
 * Constants.Security 单元测试
 *
 * 重点验证 SEC-HIGH 修复：默认密码从硬编码 "123456" 替换为随机强密码。
 * 该密码用于 ReaderServiceImpl.resetPassword()，是账户安全的关键路径。
 */
@DisplayName("Constants.Security 安全常量测试")
class ConstantsTest extends BaseTest {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private static final String ALLOWED_PASSWORD_CHARS =
            "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789@#$%";

    @Nested
    @DisplayName("generateDefaultPassword - SEC-HIGH 随机默认密码生成")
    class GenerateDefaultPasswordTests {

        @Test
        @DisplayName("生成的密码长度应为12位(DEFAULT_PASSWORD_LENGTH)")
        void generateDefaultPassword_shouldReturnCorrectLength() {
            String password = Constants.Security.generateDefaultPassword(SECURE_RANDOM);
            assertEquals(Constants.Security.DEFAULT_PASSWORD_LENGTH, password.length());
        }

        @Test
        @DisplayName("生成的密码不应为硬编码的弱密码 123456")
        void generateDefaultPassword_shouldNotBeHardcodedWeakPassword() {
            String password = Constants.Security.generateDefaultPassword(SECURE_RANDOM);
            assertNotEquals("123456", password, "默认密码已被修复为随机强密码，不应再为硬编码 123456");
            assertTrue(password.length() > 6, "随机密码长度应远大于旧硬编码密码");
        }

        @Test
        @DisplayName("生成的密码只应包含允许的字符集(排除易混淆字符 0/O/1/l/I)")
        void generateDefaultPassword_shouldOnlyUseAllowedCharset() {
            String password = Constants.Security.generateDefaultPassword(SECURE_RANDOM);
            for (char c : password.toCharArray()) {
                assertTrue(ALLOWED_PASSWORD_CHARS.indexOf(c) >= 0,
                        "密码包含不允许的字符: " + c);
            }
            // 明确验证不包含易混淆字符
            assertFalse(password.contains("0"), "不应包含数字0(与字母O易混淆)");
            assertFalse(password.contains("O"), "不应包含字母O(与数字0易混淆)");
            assertFalse(password.contains("1"), "不应包含数字1(与字母l/I易混淆)");
            assertFalse(password.contains("l"), "不应包含小写字母l(与数字1易混淆)");
            assertFalse(password.contains("I"), "不应包含大写字母I(与数字1易混淆)");
        }

        @Test
        @DisplayName("连续多次调用应生成不同的密码(随机性)")
        void generateDefaultPassword_shouldBeRandom() {
            Set<String> passwords = new HashSet<>();
            for (int i = 0; i < 20; i++) {
                passwords.add(Constants.Security.generateDefaultPassword(SECURE_RANDOM));
            }
            // 20次调用中至少应有18个不同的密码(允许极小概率碰撞)
            assertTrue(passwords.size() >= 18,
                    "20次随机生成的密码应几乎全部不同，实际不同数量: " + passwords.size());
        }

        @RepeatedTest(10)
        @DisplayName("重复执行: 每次生成的密码都满足长度和字符集要求")
        void generateDefaultPassword_repeated_shouldAlwaysSatisfyConstraints() {
            String password = Constants.Security.generateDefaultPassword(SECURE_RANDOM);
            assertEquals(Constants.Security.DEFAULT_PASSWORD_LENGTH, password.length());
            for (char c : password.toCharArray()) {
                assertTrue(ALLOWED_PASSWORD_CHARS.indexOf(c) >= 0,
                        "密码包含不允许的字符: " + c);
            }
        }
    }
}
