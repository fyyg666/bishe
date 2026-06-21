package com.library.system.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Constants.Security 随机密码生成器测试
 *
 * 覆盖 2026-06-01 修复的 SEC-HIGH 缺陷：硬编码 "123456" 替换为随机强密码。
 * 验证生成的密码满足长度、字符集、随机性与不可预测性约束，防止回归到弱默认密码。
 */
@DisplayName("Constants.Security 单元测试")
class ConstantsTest {

    private static final String PASSWORD_CHARS =
            "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789@#$%";

    private final SecureRandom random = new SecureRandom();

    @Nested
    @DisplayName("generateDefaultPassword 行为验证")
    class GenerateDefaultPasswordTests {

        @Test
        @DisplayName("生成的密码长度应为 DEFAULT_PASSWORD_LENGTH (12位)")
        void shouldReturnPasswordOfConfiguredLength() {
            String password = Constants.Security.generateDefaultPassword(random);

            assertNotNull(password);
            assertEquals(Constants.Security.DEFAULT_PASSWORD_LENGTH, password.length(),
                    "默认密码长度必须等于 DEFAULT_PASSWORD_LENGTH 常量");
        }

        @Test
        @DisplayName("密码不应为历史弱密码 '123456'")
        void shouldNotReturnLegacyWeakPassword() {
            String password = Constants.Security.generateDefaultPassword(random);

            assertFalse("123456".equals(password),
                    "默认密码不应回归到硬编码的弱密码 '123456'");
            assertTrue(password.length() >= 8,
                    "默认密码长度必须满足最小安全长度");
        }

        @RepeatedTest(20)
        @DisplayName("重复生成 - 每次密码都仅包含允许的字符集")
        void shouldOnlyUseAllowedCharset() {
            String password = Constants.Security.generateDefaultPassword(random);

            for (int i = 0; i < password.length(); i++) {
                char c = password.charAt(i);
                assertTrue(PASSWORD_CHARS.indexOf(c) >= 0,
                        "字符 '" + c + "' 不在允许的字符集中，密码: " + password);
            }
        }

        @RepeatedTest(20)
        @DisplayName("重复生成 - 不应包含易混淆字符 (0/O/1/l/I)")
        void shouldNotContainAmbiguousCharacters() {
            String password = Constants.Security.generateDefaultPassword(random);

            for (int i = 0; i < password.length(); i++) {
                char c = password.charAt(i);
                assertFalse(c == '0' || c == 'O' || c == '1' || c == 'l' || c == 'I',
                        "密码包含易混淆字符 '" + c + "'，密码: " + password);
            }
        }

        @Test
        @DisplayName("随机性 - 连续生成 100 个密码应至少有 95 个不同值")
        void shouldProduceHighEntropyPasswords() {
            Set<String> uniquePasswords = new HashSet<>();
            for (int i = 0; i < 100; i++) {
                uniquePasswords.add(Constants.Security.generateDefaultPassword(random));
            }
            assertTrue(uniquePasswords.size() >= 95,
                    "100 次生成仅得到 " + uniquePasswords.size() + " 个唯一密码，随机性不足");
        }

        @Test
        @DisplayName("随机性 - 两次连续调用不应返回相同密码")
        void twoConsecutiveCallsShouldDiffer() {
            String first = Constants.Security.generateDefaultPassword(random);
            String second = Constants.Security.generateDefaultPassword(random);

            assertFalse(first.equals(second),
                    "两次连续调用生成了相同密码，随机数源可能未正确使用");
        }
    }
}
