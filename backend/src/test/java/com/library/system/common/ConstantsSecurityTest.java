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
 * Constants.Security.generateDefaultPassword 单元测试
 *
 * 覆盖 SEC-HIGH 修复：将硬编码 "123456" 默认密码替换为 12 位随机强密码。
 * 该方法是 ReaderServiceImpl.resetPassword 的下游依赖，被广泛用于密码重置流程，
 * 一旦回退或字符集被错误修改会直接导致弱密码回归风险，因此需要确定性回归测试。
 */
@DisplayName("Constants.Security 默认密码生成测试 — SEC-HIGH 修复覆盖")
class ConstantsSecurityTest extends BaseTest {

    private static final String SAFE_CHARSET =
            "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789@#$%";

    private final SecureRandom random = new SecureRandom();

    @Nested
    @DisplayName("长度与字符集不变量")
    class LengthAndCharsetTests {

        @Test
        @DisplayName("生成的密码长度必须为 12 位")
        void generateDefaultPassword_shouldHaveExpectedLength() {
            String pwd = Constants.Security.generateDefaultPassword(random);
            assertEquals(Constants.Security.DEFAULT_PASSWORD_LENGTH, pwd.length(),
                    "默认密码长度必须为 12 位，防止回退为短密码");
            assertEquals(12, pwd.length());
        }

        @RepeatedTest(20)
        @DisplayName("重复生成 20 次 - 每次长度均为 12 位")
        void generateDefaultPassword_repeated_shouldKeepLength() {
            assertEquals(12, Constants.Security.generateDefaultPassword(random).length());
        }

        @Test
        @DisplayName("生成的密码仅包含安全字符集（排除易混淆字符 0/O/1/l/I 等）")
        void generateDefaultPassword_shouldOnlyUseSafeCharset() {
            for (int i = 0; i < 50; i++) {
                String pwd = Constants.Security.generateDefaultPassword(random);
                for (char c : pwd.toCharArray()) {
                    assertTrue(SAFE_CHARSET.indexOf(c) >= 0,
                            "字符 '" + c + "' 不在安全字符集中，密码: " + pwd);
                }
            }
        }

        @Test
        @DisplayName("密码不得包含易混淆字符 0 O 1 l I — 防止人工录入错误")
        void generateDefaultPassword_shouldNotContainAmbiguousChars() {
            String ambiguous = "0O1lI";
            for (int i = 0; i < 100; i++) {
                String pwd = Constants.Security.generateDefaultPassword(random);
                for (char c : ambiguous.toCharArray()) {
                    assertTrue(pwd.indexOf(c) < 0,
                            "密码包含易混淆字符 '" + c + "'，密码: " + pwd);
                }
            }
        }
    }

    @Nested
    @DisplayName("随机性 — 防止回退为固定密码")
    class RandomnessTests {

        @Test
        @DisplayName("连续两次生成不应返回相同密码")
        void generateDefaultPassword_consecutiveCalls_shouldDiffer() {
            String pwd1 = Constants.Security.generateDefaultPassword(random);
            String pwd2 = Constants.Security.generateDefaultPassword(random);
            assertNotEquals(pwd1, pwd2,
                    "两次生成的默认密码相同，说明随机性失效，可能回退为固定密码");
        }

        @Test
        @DisplayName("生成 1000 个密码应全部唯一 — 防碰撞回归")
        void generateDefaultPassword_1000times_shouldAllBeUnique() {
            Set<String> seen = new HashSet<>();
            for (int i = 0; i < 1000; i++) {
                String pwd = Constants.Security.generateDefaultPassword(random);
                assertTrue(seen.add(pwd), "第 " + i + " 次生成出现重复密码: " + pwd);
            }
            assertEquals(1000, seen.size());
        }

        @Test
        @DisplayName("生成密码不得为历史漏洞值 '123456'")
        void generateDefaultPassword_shouldNeverBeHardcodedWeakValue() {
            for (int i = 0; i < 1000; i++) {
                String pwd = Constants.Security.generateDefaultPassword(random);
                assertNotEquals("123456", pwd, "默认密码回退为弱密码 '123456'");
                assertNotEquals("12345678", pwd);
            }
        }
    }
}
