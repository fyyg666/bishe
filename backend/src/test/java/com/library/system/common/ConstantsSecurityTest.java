package com.library.system.common;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Constants.Security 默认密码生成器单元测试
 *
 * <p>HIGH-4 修复将硬编码 "123456" 替换为 {@link Constants.Security#generateDefaultPassword}。
 * 该方法被 {@code ReaderServiceImpl.resetPassword} 与 {@code ReaderServiceImpl.importReaders}
 * 共用，属下游使用广泛的核心安全工具。修复前无任何测试断言其安全不变量，
 * 一旦回归为弱密码将直接危及所有读者账户。</p>
 */
@DisplayName("Constants.Security 默认密码生成器测试")
class ConstantsSecurityTest extends BaseTest {

    private static final String ALLOWED_CHARS =
            "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789@#$%";

    private final SecureRandom random = new SecureRandom();

    private static String generate() {
        return Constants.Security.generateDefaultPassword(new SecureRandom());
    }

    @Test
    @DisplayName("生成的密码长度应为 12 位")
    void generateDefaultPassword_shouldHaveExpectedLength() {
        assertEquals(Constants.Security.DEFAULT_PASSWORD_LENGTH,
                generate().length(),
                "默认密码长度必须等于 DEFAULT_PASSWORD_LENGTH");
    }

    @Test
    @DisplayName("密码应仅包含安全字符集内的字符（排除易混淆字符）")
    void generateDefaultPassword_shouldUseAllowedCharsetOnly() {
        String password = generate();
        for (char c : password.toCharArray()) {
            assertTrue(ALLOWED_CHARS.indexOf(c) >= 0,
                    "密码包含非法字符: " + c + "，密码=" + password);
        }
    }

    @Test
    @DisplayName("密码不得为硬编码弱密码 123456")
    void generateDefaultPassword_shouldNotBeHardcodedWeakPassword() {
        for (int i = 0; i < 50; i++) {
            assertNotEquals("123456", generate(), "默认密码不得退化为硬编码弱密码");
        }
    }

    @RepeatedTest(20)
    @DisplayName("多次生成应具备随机性（两次相邻调用结果不同）")
    void generateDefaultPassword_shouldBeRandom() {
        String p1 = generate();
        String p2 = generate();
        assertNotEquals(p1, p2, "两次生成的默认密码不应相同");
    }

    @Test
    @DisplayName("大量生成的密码应具有较高唯一性（无碰撞）")
    void generateDefaultPassword_shouldProduceManyUniqueValues() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            assertTrue(seen.add(generate()), "1000 次生成出现碰撞，随机性不足");
        }
    }
}
