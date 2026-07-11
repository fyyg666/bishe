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
 * Constants.Security.generateDefaultPassword 单元测试
 *
 * 锁定 HIGH-4 修复：默认密码由硬编码 "123456" 改为 12 位随机强密码。
 * 该方法被 ReaderServiceImpl.resetPassword 调用，是账户安全的关键路径，
 * 一旦退化为固定值将直接导致账户可被接管，必须有回归测试守护。
 */
@DisplayName("Constants.Security 默认密码生成测试 (HIGH-4)")
class ConstantsTest extends BaseTest {

    private static final SecureRandom RANDOM = new SecureRandom();

    /** 与 Constants.Security.PASSWORD_CHARS 保持一致的字符集（排除易混淆字符） */
    private static final String EXPECTED_CHARS =
            "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789@#$%";

    @Test
    @DisplayName("生成的密码长度应为 12 位")
    void generateDefaultPassword_shouldHaveExpectedLength() {
        String password = Constants.Security.generateDefaultPassword(RANDOM);
        assertEquals(Constants.Security.DEFAULT_PASSWORD_LENGTH, password.length(),
                "默认密码长度必须为 " + Constants.Security.DEFAULT_PASSWORD_LENGTH);
    }

    @Test
    @DisplayName("密码只能由安全字符集内的字符组成")
    void generateDefaultPassword_shouldOnlyUseSafeCharset() {
        for (int i = 0; i < 200; i++) {
            String password = Constants.Security.generateDefaultPassword(RANDOM);
            for (char c : password.toCharArray()) {
                assertTrue(EXPECTED_CHARS.indexOf(c) >= 0,
                        "密码包含非法字符: " + c + " (password=" + password + ")");
            }
        }
    }

    @Test
    @DisplayName("密码不得为硬编码的弱密码 123456")
    void generateDefaultPassword_shouldNotBeHardcodedWeakPassword() {
        for (int i = 0; i < 50; i++) {
            String password = Constants.Security.generateDefaultPassword(RANDOM);
            assertNotEquals("123456", password, "默认密码不得退化为硬编码弱密码");
            assertTrue(password.length() >= 12, "默认密码不得为短密码");
        }
    }

    /**
     * 多次生成应产生不同结果，证明使用的是随机源而非固定值。
     * 使用 RepeatedTest 增强对随机性的信心，但断言本身确定性：
     * 50 次生成至少应出现 >1 种结果。
     */
    @RepeatedTest(5)
    @DisplayName("多次生成的密码应具备随机性")
    void generateDefaultPassword_shouldBeRandom() {
        Set<String> generated = new HashSet<>();
        for (int i = 0; i < 50; i++) {
            generated.add(Constants.Security.generateDefaultPassword(RANDOM));
        }
        assertTrue(generated.size() > 1,
                "50 次生成仅得到 " + generated.size() + " 种结果，随机性可疑");
    }
}
