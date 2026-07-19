package com.library.system.common;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.RepeatedTest;

import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Constants.Security 单元测试
 *
 * 覆盖缺口：SEC-HIGH 修复将硬编码默认密码 "123456" 替换为
 * {@link Constants.Security#generateDefaultPassword(SecureRandom)}。
 * 该方法被 ReaderServiceImpl.resetPassword / importReaders 调用，
 * 是密码安全的关键入口，此前无任何直接测试覆盖。
 */
@DisplayName("Constants.Security 安全常量单元测试")
class ConstantsSecurityTest extends BaseTest {

    private static final String AMBIGUOUS_CHARS = "0O1lI";

    @Nested
    @DisplayName("generateDefaultPassword 长度与字符集不变量")
    class GenerateDefaultPasswordTests {

        @Test
        @DisplayName("生成的密码长度应等于 DEFAULT_PASSWORD_LENGTH 常量")
        void generateDefaultPassword_shouldMatchDeclaredLengthConstant() {
            SecureRandom random = new SecureRandom();

            String password = Constants.Security.generateDefaultPassword(random);

            assertEquals(Constants.Security.DEFAULT_PASSWORD_LENGTH, password.length(),
                    "密码长度必须与 DEFAULT_PASSWORD_LENGTH 一致，否则下游ReaderServiceImpl重置密码长度会与文档不符");
        }

        @Test
        @DisplayName("密码长度应为 12 位（SEC-HIGH 修复硬性要求）")
        void generateDefaultPassword_shouldBeTwelveChars() {
            SecureRandom random = new SecureRandom();

            String password = Constants.Security.generateDefaultPassword(random);

            assertEquals(12, password.length(),
                    "密码长度退化将直接削弱 SEC-HIGH 修复，必须保持 12 位");
        }

        @Test
        @DisplayName("密码不得包含易混淆字符 0/O/1/l/I，避免口头传达时误读")
        void generateDefaultPassword_shouldExcludeAmbiguousChars() {
            SecureRandom random = new SecureRandom();

            for (int i = 0; i < 1000; i++) {
                String password = Constants.Security.generateDefaultPassword(random);
                for (char c : password.toCharArray()) {
                    assertFalse(AMBIGUOUS_CHARS.indexOf(c) >= 0,
                            "密码包含易混淆字符: '" + c + "' in \"" + password + "\"");
                }
            }
        }

        @Test
        @DisplayName("密码只允许字母+数字+@#$% 字符集（防止注入特殊字符破坏下游系统）")
        void generateDefaultPassword_shouldOnlyUseAllowedCharset() {
            SecureRandom random = new SecureRandom();
            String allowedPattern = "^[A-Za-z2-9@#$%]+$";

            for (int i = 0; i < 500; i++) {
                String password = Constants.Security.generateDefaultPassword(random);
                assertTrue(password.matches(allowedPattern),
                        "密码含非法字符: \"" + password + "\"");
            }
        }
    }

    @Nested
    @DisplayName("generateDefaultPassword 随机性不变量")
    class RandomnessTests {

        @Test
        @DisplayName("连续生成两次得到不同密码（防止伪随机退化）")
        void generateDefaultPassword_shouldProduceDifferentPasswordsAcrossCalls() {
            SecureRandom random = new SecureRandom();
            Set<String> seen = new HashSet<>();

            for (int i = 0; i < 100; i++) {
                String password = Constants.Security.generateDefaultPassword(random);
                seen.add(password);
            }

            assertTrue(seen.size() > 90,
                    "100次生成仅得到 " + seen.size() + " 个不同密码，随机性可能退化");
        }

        @RepeatedTest(20)
        @DisplayName("重复运行：密码长度恒为 12，恒无易混淆字符")
        void generateDefaultPassword_repeatedRun_invariantsHold() {
            SecureRandom random = new SecureRandom();
            String password = Constants.Security.generateDefaultPassword(random);

            assertEquals(12, password.length());
            for (char c : password.toCharArray()) {
                assertFalse(AMBIGUOUS_CHARS.indexOf(c) >= 0,
                        "重复测试中发现易混淆字符: " + c);
            }
        }
    }

    @Nested
    @DisplayName("SEC-HIGH 修复基线：不得回退为固定密码")
    class NoHardcodedPasswordRegressionTests {

        @Test
        @DisplayName("生成密码不得为历史硬编码值 \"123456\"")
        void generateDefaultPassword_shouldNeverReturnHistoricHardcodedValue() {
            SecureRandom random = new SecureRandom();

            for (int i = 0; i < 1000; i++) {
                String password = Constants.Security.generateDefaultPassword(random);
                assertNotEquals("123456", password,
                        "密码退化为历史硬编码 \"123456\"，SEC-HIGH 修复已回退");
                assertNotEquals("12345678", password);
            }
        }
    }
}
