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
 * Constants 常量类单元测试
 *
 * <p>覆盖重点：FIXED: SEC-HIGH 将硬编码默认密码 "123456" 替换为
 * {@link Constants.Security#generateDefaultPassword(SecureRandom)}。
 * 该方法被 {@code ReaderServiceImpl.resetPassword} 调用，是账户恢复入口的关键安全逻辑，
 * 必须有测试覆盖以防止回退到弱密码。</p>
 */
@DisplayName("Constants 常量类测试")
class ConstantsTest extends BaseTest {

    @Nested
    @DisplayName("Security.generateDefaultPassword 用例 (SEC-HIGH: 替换硬编码 123456)")
    class GenerateDefaultPasswordTests {

        @Test
        @DisplayName("生成的密码长度应为 DEFAULT_PASSWORD_LENGTH (12位)")
        void generateDefaultPassword_shouldHaveExpectedLength() {
            SecureRandom random = new SecureRandom();

            String password = Constants.Security.generateDefaultPassword(random);

            assertEquals(Constants.Security.DEFAULT_PASSWORD_LENGTH, password.length(),
                    "默认密码长度必须为 " + Constants.Security.DEFAULT_PASSWORD_LENGTH);
        }

        @Test
        @DisplayName("生成的密码不应包含易混淆字符 (0/1/I/O/l)，避免人工辨识错误")
        void generateDefaultPassword_shouldExcludeAmbiguousCharacters() {
            SecureRandom random = new SecureRandom();
            // 易混淆字符集 — 必须在生成的密码中永不出现
            String ambiguous = "0O1lI";

            // 多次抽样以提升覆盖率（PASSWORD_CHARS 共约 60 个字符，12 位密码有 60^12 种组合）
            for (int i = 0; i < 200; i++) {
                String password = Constants.Security.generateDefaultPassword(random);
                for (char c : password.toCharArray()) {
                    assertFalse(ambiguous.indexOf(c) >= 0,
                            "密码包含易混淆字符: '" + c + "' in " + password);
                }
            }
        }

        @Test
        @DisplayName("生成的密码必须仅包含允许的字符集（字母/数字/特殊符号）")
        void generateDefaultPassword_shouldOnlyUseAllowedCharset() {
            SecureRandom random = new SecureRandom();
            // 与 Constants.Security 中 PASSWORD_CHARS 保持一致（排除易混淆字符）
            String allowed = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789@#$%";

            String password = Constants.Security.generateDefaultPassword(random);
            for (char c : password.toCharArray()) {
                assertTrue(allowed.indexOf(c) >= 0,
                        "密码包含非法字符: '" + c + "' in " + password);
            }
        }

        @Test
        @DisplayName("连续生成的两个密码应几乎必然不同（随机性 sanity check）")
        void generateDefaultPassword_shouldProduceDifferentValues() {
            SecureRandom random = new SecureRandom();

            Set<String> seen = new HashSet<>();
            for (int i = 0; i < 50; i++) {
                seen.add(Constants.Security.generateDefaultPassword(random));
            }
            // 50 次生成应至少产生 >1 个不同密码；用 >1 而非 50 是为了避免极端随机性 flakiness
            assertTrue(seen.size() > 1,
                    "随机密码生成器产生重复密码过多，可能未真正随机: " + seen.size());
        }

        @Test
        @DisplayName("传入固定种子的 SecureRandom 应产生可预测的密码（确定性测试）")
        void generateDefaultPassword_withSeededRandom_shouldBeDeterministic() {
            // 注意：SecureRandom 不支持直接 setSeed，但构造时种子的可重现性依赖 JVM 实现；
            // 此处用自定义 SecureRandom 子类强制确定性，验证方法对入参 random 的依赖契约
            DeterministicSecureRandom deterministic = new DeterministicSecureRandom();

            String p1 = Constants.Security.generateDefaultPassword(deterministic);
            deterministic.reset();
            String p2 = Constants.Security.generateDefaultPassword(deterministic);

            assertEquals(p1, p2, "相同序列的 random 应生成相同密码");
            assertEquals(Constants.Security.DEFAULT_PASSWORD_LENGTH, p1.length());
        }

        @RepeatedTest(5)
        @DisplayName("反复运行应始终生成有效长度且非空的密码（稳定性）")
        void generateDefaultPassword_repeated_shouldAlwaysBeValid() {
            SecureRandom random = new SecureRandom();
            String password = Constants.Security.generateDefaultPassword(random);
            assertNotNull(password);
            assertEquals(Constants.Security.DEFAULT_PASSWORD_LENGTH, password.length());
        }
    }

    /**
     * 确定性 SecureRandom — 始终返回固定序列，用于验证 generateDefaultPassword
     * 对入参 {@link SecureRandom} 的依赖契约（而非内部硬编码随机源）。
     */
    private static class DeterministicSecureRandom extends SecureRandom {
        private final int[] sequence = {3, 7, 11, 15, 19, 23, 27, 31, 35, 39, 43, 47};
        private int cursor = 0;

        @Override
        public int nextInt(int bound) {
            int v = sequence[cursor % sequence.length] % bound;
            cursor++;
            return v;
        }

        void reset() {
            cursor = 0;
        }
    }
}
