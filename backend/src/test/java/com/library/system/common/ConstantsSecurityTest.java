package com.library.system.common;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Constants.Security 共享安全工具测试
 *
 * 覆盖缺口: HIGH-4 修复将硬编码默认密码 "123456" 替换为
 * {@link Constants.Security#generateDefaultPassword(SecureRandom)} 随机强密码。
 * 该工具被 ReaderServiceImpl.resetPassword() 与 importReaders() 等下游模块复用，
 * 属于权限/数据验证相关的核心安全函数，此前无任何测试覆盖。
 */
@DisplayName("Constants.Security 安全工具测试")
class ConstantsSecurityTest extends BaseTest {

    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * 允许的字符集（与生产代码保持一致，排除易混淆字符 0/O/1/l/I）
     */
    private static final String ALLOWED_CHARS =
            "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789@#$%";

    /**
     * 易混淆字符，生成的密码中绝不允许出现
     */
    private static final String AMBIGUOUS_CHARS = "0O1lI";

    @Test
    @DisplayName("生成的密码长度应为默认长度 12")
    void generateDefaultPassword_shouldReturnExpectedLength() {
        String password = Constants.Security.generateDefaultPassword(RANDOM);

        assertEquals(Constants.Security.DEFAULT_PASSWORD_LENGTH, password.length());
    }

    @RepeatedTest(20)
    @DisplayName("生成的密码仅包含允许字符集，不含易混淆字符")
    void generateDefaultPassword_shouldOnlyUseAllowedCharset() {
        String password = Constants.Security.generateDefaultPassword(RANDOM);

        for (int i = 0; i < password.length(); i++) {
            char c = password.charAt(i);
            assertTrue(ALLOWED_CHARS.indexOf(c) >= 0,
                    "密码包含非法字符: " + c + " 密码: " + password);
            assertTrue(AMBIGUOUS_CHARS.indexOf(c) < 0,
                    "密码包含易混淆字符: " + c + " 密码: " + password);
        }
    }

    @Test
    @DisplayName("多次生成的密码应具备随机性（非恒定值）")
    void generateDefaultPassword_shouldBeRandomAcrossCalls() {
        Set<String> passwords = new HashSet<>();

        for (int i = 0; i < 200; i++) {
            passwords.add(Constants.Security.generateDefaultPassword(RANDOM));
        }

        // 200 次 12 位随机密码，唯一值应远大于 1，证明非恒定/非伪随机
        assertTrue(passwords.size() > 1,
                "多次生成的密码全部相同，随机性失效: " + passwords);
    }

    @Test
    @DisplayName("大样本下每个允许字符都应至少出现一次（字符集覆盖完整性）")
    void generateDefaultPassword_shouldCoverAllAllowedCharsOverLargeSample() {
        Set<Character> seen = new HashSet<>();
        // 生成足够大的样本以确保每个字符被采到
        for (int i = 0; i < 5000; i++) {
            String password = Constants.Security.generateDefaultPassword(RANDOM);
            for (int j = 0; j < password.length(); j++) {
                seen.add(password.charAt(j));
            }
        }

        for (int i = 0; i < ALLOWED_CHARS.length(); i++) {
            assertTrue(seen.contains(ALLOWED_CHARS.charAt(i)),
                    "字符未在样本中出现: " + ALLOWED_CHARS.charAt(i));
        }
    }
}
