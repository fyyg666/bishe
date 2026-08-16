package com.library.system.common;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

// 注：SecureRandom 即便以相同种子构造也不保证跨实例可复现（会重读 OS 熵），
// 因此此处不验证“同种子同序列”，仅验证长度/字符集/随机性/非弱密码等安全契约。

/**
 * {@link Constants} 单元测试。
 * <p>
 * 重点覆盖 {@link Constants.Security#generateDefaultPassword(SecureRandom)}：
 * 该方法替代了原先硬编码的 {@code "123456"} 默认密码（HIGH-4 安全修复），
 * 被读者重置密码流程广泛使用。一旦回归（长度不足、字符集收窄、退化为常量），
 * 将直接削弱账户初始安全。此前该方法无任何测试覆盖。
 * </p>
 */
@DisplayName("Constants 常量测试")
class ConstantsTest extends BaseTest {

    private static final SecureRandom RANDOM = new SecureRandom();

    @Nested
    @DisplayName("generateDefaultPassword 随机默认密码")
    class GenerateDefaultPasswordTests {

        @Test
        @DisplayName("长度应为 DEFAULT_PASSWORD_LENGTH (12)")
        void length_shouldMatchConstant() {
            String pwd = Constants.Security.generateDefaultPassword(RANDOM);
            assertEquals(Constants.Security.DEFAULT_PASSWORD_LENGTH, pwd.length());
        }

        @Test
        @DisplayName("不应使用历史硬编码的弱密码 123456")
        void shouldNeverReturnHardcodedWeakPassword() {
            // 直接回归断言：默认密码不得退化为硬编码弱密码
            for (int i = 0; i < 1000; i++) {
                assertNotEquals("123456",
                        Constants.Security.generateDefaultPassword(RANDOM),
                        "默认密码不得退化为硬编码弱密码 123456");
            }
        }

        @Test
        @DisplayName("字符集应排除易混淆字符 (0/O/1/I/l)")
        void shouldExcludeConfusableCharacters() {
            // 排除易混淆字符防止口述/手抄歧义 — 字符集契约回归
            String forbidden = "0O1Il";
            for (int i = 0; i < 500; i++) {
                String pwd = Constants.Security.generateDefaultPassword(RANDOM);
                for (char c : forbidden.toCharArray()) {
                    assertEquals(-1, pwd.indexOf(c),
                            "密码 " + pwd + " 不应包含易混淆字符 " + c);
                }
            }
        }

        @Test
        @DisplayName("批量生成应产生高度分散的密码（随机性有效，非退化为常量）")
        void batchGenerate_shouldProduceHighlyDistinctPasswords() {
            Set<String> distinct = new HashSet<>();
            for (int i = 0; i < 1000; i++) {
                distinct.add(Constants.Security.generateDefaultPassword(RANDOM));
            }
            // 12位、字符集约58种，碰撞概率极低；>990 阈值留出充足余量，确保非退化为常量
            assertTrue(distinct.size() > 990,
                    "1000次生成的密码应有 >990 个不同值，实际: " + distinct.size());
        }
    }
}
