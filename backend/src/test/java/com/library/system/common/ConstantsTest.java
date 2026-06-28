package com.library.system.common;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Constants.Security.generateDefaultPassword 单元测试
 *
 * 覆盖 SEC-HIGH 修复：硬编码默认密码 "123456" 被替换为随机强密码生成器。
 * 该方法被 ReaderServiceImpl.resetPassword 调用，是下游广泛使用的安全工具函数，
 * 必须保证：长度固定、字符集不含易混淆字符、具备随机性、绝不回退到弱密码。
 */
@DisplayName("Constants.Security 默认密码生成器测试")
class ConstantsTest extends BaseTest {

    /** 易混淆字符集 —— 生成器必须排除这些字符（0/O/1/I/l/o） */
    private static final String AMBIGUOUS_CHARS = "0O1Ilo";

    /** 生成器实际使用的允许字符集（与生产代码保持同步） */
    private static final String ALLOWED_CHARS =
            "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789@#$%";

    private static String generate(SecureRandom random) {
        return Constants.Security.generateDefaultPassword(random);
    }

    private static boolean allCharsAllowed(String password) {
        for (char c : password.toCharArray()) {
            if (ALLOWED_CHARS.indexOf(c) < 0) {
                return false;
            }
        }
        return true;
    }

    private static boolean containsAmbiguous(String password) {
        for (char c : password.toCharArray()) {
            if (AMBIGUOUS_CHARS.indexOf(c) >= 0) {
                return true;
            }
        }
        return false;
    }

    @Nested
    @DisplayName("密码长度与字符集约束")
    class LengthAndCharsetTests {

        @Test
        @DisplayName("生成的密码长度应固定为 DEFAULT_PASSWORD_LENGTH(12)")
        void generateDefaultPassword_shouldHaveFixedLength() {
            SecureRandom random = new SecureRandom();
            String password = generate(random);

            assertNotNull(password);
            assertEquals(Constants.Security.DEFAULT_PASSWORD_LENGTH, password.length());
        }

        @Test
        @DisplayName("生成的密码绝不能是旧的硬编码弱密码 123456")
        void generateDefaultPassword_shouldNotBeLegacyWeakPassword() {
            String password = generate(new SecureRandom());

            assertTrue(password.length() > 6, "随机密码长度必须大于旧的弱密码长度");
            assertNotEquals("123456", password, "不得回退到被移除的硬编码默认密码");
        }

        @RepeatedTest(20)
        @DisplayName("重复生成 —— 每次长度均为 12 且字符均来自允许字符集")
        void generateDefaultPassword_repeated_shouldAlwaysMeetConstraints() {
            String password = generate(new SecureRandom());

            assertEquals(Constants.Security.DEFAULT_PASSWORD_LENGTH, password.length());
            assertTrue(allCharsAllowed(password),
                    "密码包含非允许字符: " + password);
            assertFalseContainsAmbiguous(password);
        }

        @Test
        @DisplayName("大批量采样 —— 不应出现任何易混淆字符（0/O/1/I/l/o）")
        void generateDefaultPassword_largeSample_shouldExcludeAmbiguousChars() {
            SecureRandom random = new SecureRandom();
            // 采样 2000 个密码（共 24000 个字符），足够覆盖字符集分布
            for (int i = 0; i < 2000; i++) {
                String password = generate(random);
                if (containsAmbiguous(password)) {
                    throw new AssertionError("第 " + i + " 个密码包含易混淆字符: " + password);
                }
                assertTrue(allCharsAllowed(password));
            }
        }

        @Test
        @DisplayName("大批量采样 —— 允许字符集内每个字符都应可被生成（覆盖完整字符域）")
        void generateDefaultPassword_largeSample_shouldCoverAllAllowedChars() {
            SecureRandom random = new SecureRandom();
            Set<Character> seen = new HashSet<>();
            // 采样 3000 个密码，期望每个允许字符出现多次（概率上几乎不可能遗漏）
            for (int i = 0; i < 3000; i++) {
                for (char c : generate(random).toCharArray()) {
                    seen.add(c);
                }
            }
            for (char allowed : ALLOWED_CHARS.toCharArray()) {
                assertTrue(seen.contains(allowed),
                        "允许字符 '" + allowed + "' 在大批量采样中从未出现，生成器可能存在缺陷");
            }
            // 反向校验：易混淆字符绝不应出现
            for (char ambiguous : AMBIGUOUS_CHARS.toCharArray()) {
                assertTrue(!seen.contains(ambiguous),
                        "易混淆字符 '" + ambiguous + "' 不应被生成");
            }
        }
    }

    @Nested
    @DisplayName("随机性约束")
    class RandomnessTests {

        @Test
        @DisplayName("同一 SecureRandom 连续生成两次应得到不同密码（状态推进）")
        void generateDefaultPassword_consecutiveCalls_shouldDiffer() {
            SecureRandom random = new SecureRandom();
            String first = generate(random);
            String second = generate(random);

            assertNotEquals(first, second, "连续两次生成不应返回相同密码");
        }

        @Test
        @DisplayName("不同种子的 SecureRandom 应生成不同密码")
        void generateDefaultPassword_differentSeeds_shouldDiffer() {
            SecureRandom randomA = new SecureRandom(new byte[]{1, 2, 3});
            SecureRandom randomB = new SecureRandom(new byte[]{9, 8, 7});

            String passwordA = generate(randomA);
            String passwordB = generate(randomB);

            assertNotEquals(passwordA, passwordB, "不同随机源应产生不同密码");
        }

        @Test
        @DisplayName("批量生成 —— 不应出现明显重复（去重率应为 100%）")
        void generateDefaultPassword_batch_shouldBeUnique() {
            SecureRandom random = new SecureRandom();
            Set<String> passwords = new HashSet<>();
            int sampleSize = 500;

            for (int i = 0; i < sampleSize; i++) {
                passwords.add(generate(random));
            }

            assertEquals(sampleSize, passwords.size(),
                    "500 次生成的密码应全部唯一，实际唯一数量: " + passwords.size());
        }
    }

    private static void assertFalseContainsAmbiguous(String password) {
        assertTrue(!containsAmbiguous(password),
                "密码包含易混淆字符(0/O/1/I/l/o): " + password);
    }
}
