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
 * Constants.Security 安全常量与默认密码生成器测试
 * <p>
 * 覆盖 HIGH-4 修复：将硬编码的弱默认密码 "123456" 替换为
 * {@link Constants.Security#generateDefaultPassword(SecureRandom)} 生成的 12 位随机强密码。
 * <p>
 * 该方法被 {@code ReaderServiceImpl.resetPassword()} 和
 * {@code ReaderServiceImpl.importReaders()} 调用，是账户安全的最后一道防线——
 * 一旦退化回固定值，攻击者仅需用户名即可重置并接管任意账户。
 */
@DisplayName("Constants.Security 安全常量测试")
class ConstantsSecurityTest extends BaseTest {

    /** 与源码 PASSWORD_CHARS 保持一致的预期字符集（排除易混淆字符 0/O/1/I/l） */
    private static final String EXPECTED_CHARSET =
            "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789@#$%";

    private static final String LEGACY_WEAK_PASSWORD = "123456";

    @Nested
    @DisplayName("默认密码长度契约")
    class LengthContract {

        @Test
        @DisplayName("生成的密码长度应为 DEFAULT_PASSWORD_LENGTH (12)")
        void generateDefaultPassword_shouldHaveExpectedLength() {
            SecureRandom random = new SecureRandom();

            String password = Constants.Security.generateDefaultPassword(random);

            assertEquals(Constants.Security.DEFAULT_PASSWORD_LENGTH, password.length(),
                    "默认密码长度必须等于 DEFAULT_PASSWORD_LENGTH");
        }

        @RepeatedTest(20)
        @DisplayName("连续多次生成密码长度稳定为 12（防止 off-by-one）")
        void generateDefaultPassword_lengthStableAcrossCalls() {
            SecureRandom random = new SecureRandom();

            String password = Constants.Security.generateDefaultPassword(random);

            assertEquals(12, password.length());
        }
    }

    @Nested
    @DisplayName("字符集契约")
    class CharsetContract {

        @Test
        @DisplayName("生成的密码仅包含允许的字符集")
        void generateDefaultPassword_shouldOnlyContainAllowedChars() {
            SecureRandom random = new SecureRandom();
            Set<Character> allowed = new HashSet<>();
            for (char c : EXPECTED_CHARSET.toCharArray()) {
                allowed.add(c);
            }

            // 多次生成以提升字符覆盖概率
            for (int i = 0; i < 100; i++) {
                String password = Constants.Security.generateDefaultPassword(random);

                for (char c : password.toCharArray()) {
                    assertTrue(allowed.contains(c),
                            () -> "密码包含非法字符 '" + c + "'，密码: " + password);
                }
            }
        }

        @Test
        @DisplayName("密码不应包含易混淆字符 0/O/1/I/l")
        void generateDefaultPassword_shouldNotContainAmbiguousChars() {
            SecureRandom random = new SecureRandom();
            String ambiguous = "0O1Il";

            for (int i = 0; i < 100; i++) {
                String password = Constants.Security.generateDefaultPassword(random);

                for (char c : ambiguous.toCharArray()) {
                    assertEquals(-1, password.indexOf(c),
                            () -> "密码包含易混淆字符 '" + c + "'，密码: " + password);
                }
            }
        }
    }

    @Nested
    @DisplayName("弱密码回归防护")
    class WeakPasswordRegressionGuard {

        @Test
        @DisplayName("生成密码绝不应等于历史硬编码弱密码 '123456'")
        void generateDefaultPassword_shouldNeverReturnLegacyWeakValue() {
            SecureRandom random = new SecureRandom();

            for (int i = 0; i < 1000; i++) {
                String password = Constants.Security.generateDefaultPassword(random);
                assertNotEquals(LEGACY_WEAK_PASSWORD, password,
                        "默认密码退化为 '123456' 是严重安全回归");
                // 长度本身就不同，但显式断言以锁定契约
                assertNotEquals(LEGACY_WEAK_PASSWORD.length(), password.length());
            }
        }

        @Test
        @DisplayName("生成密码不应为空或 null")
        void generateDefaultPassword_shouldNeverBeEmptyOrNull() {
            SecureRandom random = new SecureRandom();

            String password = Constants.Security.generateDefaultPassword(random);

            assertNotNull(password);
            assertFalse(password.isEmpty());
        }
    }

    @Nested
    @DisplayName("随机性契约")
    class RandomnessContract {

        @Test
        @DisplayName("同一 SecureRandom 连续两次生成应得到不同密码（非确定性回退）")
        void generateDefaultPassword_consecutiveCallsShouldDiffer() {
            SecureRandom random = new SecureRandom();

            String first = Constants.Security.generateDefaultPassword(random);
            String second = Constants.Security.generateDefaultPassword(random);

            assertNotEquals(first, second,
                    "连续生成的密码相同，说明未真正使用 SecureRandom，存在可预测风险");
        }

        @Test
        @DisplayName("相同种子的 SecureRandom 应产生相同序列（验证方法使用了传入的 random）")
        void generateDefaultPassword_shouldRespectProvidedRandom() {
            // 用固定种子保证可重复，验证方法确实消费了传入的 SecureRandom
            // 而非内部缓存或固定值
            byte[] seed = "test-seed-for-determinism".getBytes();
            SecureRandom random1 = new SecureRandom(seed);
            SecureRandom random2 = new SecureRandom(seed);

            String fromRandom1 = Constants.Security.generateDefaultPassword(random1);
            String fromRandom2 = Constants.Security.generateDefaultPassword(random2);

            assertEquals(fromRandom1, fromRandom2,
                    "相同种子的 SecureRandom 应产生相同密码，验证方法使用了传入 random");
        }

        @Test
        @DisplayName("大批量生成应产生高熵分布（至少 50 个不同密码 / 100 次生成）")
        void generateDefaultPassword_shouldHaveHighEntropy() {
            SecureRandom random = new SecureRandom();
            Set<String> unique = new HashSet<>();

            for (int i = 0; i < 100; i++) {
                unique.add(Constants.Security.generateDefaultPassword(random));
            }

            assertTrue(unique.size() >= 50,
                    "100 次生成仅得到 " + unique.size() + " 个不同密码，随机性不足");
        }
    }
}
