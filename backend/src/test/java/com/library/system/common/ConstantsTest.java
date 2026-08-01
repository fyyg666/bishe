package com.library.system.common;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Constants 安全常量测试
 * <p>
 * 覆盖 FIXED: SEC-HIGH 的随机默认密码生成逻辑，防止回退到硬编码弱密码 "123456"。
 */
@DisplayName("Constants 安全常量测试")
class ConstantsTest extends BaseTest {

    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * 易混淆字符集：0(零) / 1(壹) / O(大写欧) / I(大写艾) / l(小写艾欧) / i(小写艾) / o(小写欧)
     * 这些字符在等宽字体中容易混淆，PASSWORD_CHARS 已明确排除。
     */
    private static final String AMBIGUOUS_CHARS = "01OIl io";

    @Nested
    @DisplayName("generateDefaultPassword — FIXED: SEC-HIGH 默认密码随机化")
    class GenerateDefaultPasswordTests {

        @Test
        @DisplayName("生成密码长度应为 DEFAULT_PASSWORD_LENGTH (12位)")
        void shouldGeneratePasswordWithCorrectLength() {
            String password = Constants.Security.generateDefaultPassword(RANDOM);

            assertEquals(Constants.Security.DEFAULT_PASSWORD_LENGTH, password.length());
            assertEquals(12, password.length());
        }

        @Test
        @DisplayName("生成密码不应包含易混淆字符（0/1/O/I/l/i/o）")
        void shouldNotContainAmbiguousCharacters() {
            // 多次采样覆盖字符集，避免单次采样漏判
            for (int i = 0; i < 200; i++) {
                String password = Constants.Security.generateDefaultPassword(RANDOM);
                for (char c : password.toCharArray()) {
                    assertEquals(-1, AMBIGUOUS_CHARS.indexOf(c),
                            "密码包含易混淆字符 '" + c + "' (password=" + password + ")");
                }
            }
        }

        @Test
        @DisplayName("生成密码不应为旧的硬编码弱密码 123456")
        void shouldNotBeOldHardcodedValue() {
            for (int i = 0; i < 100; i++) {
                String password = Constants.Security.generateDefaultPassword(RANDOM);
                assertNotEquals("123456", password, "默认密码回退为硬编码弱密码");
                assertTrue(password.length() >= 8, "默认密码长度过短: " + password);
            }
        }

        @Test
        @DisplayName("连续两次生成应产生不同密码（证明非确定性）")
        void shouldProduceDifferentPasswordsOnConsecutiveCalls() {
            String pw1 = Constants.Security.generateDefaultPassword(RANDOM);
            String pw2 = Constants.Security.generateDefaultPassword(RANDOM);

            assertNotEquals(pw1, pw2, "两次生成相同密码，可能未使用随机源");
        }

        @Test
        @DisplayName("批量生成应产生高熵密码（100次至少95个唯一值）")
        void shouldProduceHighEntropyPasswords() {
            Set<String> passwords = new HashSet<>();
            for (int i = 0; i < 100; i++) {
                passwords.add(Constants.Security.generateDefaultPassword(RANDOM));
            }
            // 12位、~50字符集的理论空间约 2.4×10^20，100次采样碰撞概率极低
            // 阈值设为95以容忍极罕见的生日悖论碰撞，同时仍能可靠检测"返回常量"的回归
            assertTrue(passwords.size() >= 95,
                    "100次密码生成仅产生 " + passwords.size() + " 个唯一值，随机性不足");
        }

        @Test
        @DisplayName("仅使用 PASSWORD_CHARS 中的字符（字母+数字+特殊符号）")
        void shouldOnlyUseAllowedCharset() {
            // PASSWORD_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789@#$%"
            // 验证生成的密码只包含允许的字符类别
            for (int i = 0; i < 100; i++) {
                String password = Constants.Security.generateDefaultPassword(RANDOM);
                for (char c : password.toCharArray()) {
                    boolean isAllowed =
                            (c >= 'A' && c <= 'Z' && c != 'I' && c != 'O') ||  // 大写（排除 I/O）
                            (c >= 'a' && c <= 'z' && c != 'i' && c != 'l' && c != 'o') ||  // 小写（排除 i/l/o）
                            (c >= '2' && c <= '9') ||  // 数字（排除 0/1）
                            c == '@' || c == '#' || c == '$' || c == '%';  // 特殊符号
                    assertTrue(isAllowed, "密码包含非法字符 '" + c + "' (password=" + password + ")");
                }
            }
        }
    }
}
