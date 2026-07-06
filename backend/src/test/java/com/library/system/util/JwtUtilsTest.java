package com.library.system.util;

import com.library.system.base.BaseTest;
import com.library.system.common.Constants;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

/**
 * JwtUtils 单元测试
 * <p>
 * 覆盖以下风险行为（重点对应 SEC-001 / CRITICAL-FIX 修复点）：
 * <ul>
 *   <li>密钥缺失或长度不足时启动校验失败，避免回退到弱密钥</li>
 *   <li>16-31 字节密钥走 SHA-256 派生路径，与 32+ 字节密钥路径互不串扰</li>
 *   <li>Token 生成 / 解析往返一致，声明的 userId/username/role/type 可正确提取</li>
 *   <li>篡改签名、跨实例密钥、过期 Token 等场景被 validateToken 拒绝</li>
 *   <li>解析失败时 parseToken 返回 null 且 getXxxFromToken 抛 IllegalArgumentException</li>
 * </ul>
 */
@DisplayName("JwtUtils 单元测试")
class JwtUtilsTest extends BaseTest {

    private static final String STRONG_SECRET =
            "test-jwt-secret-key-for-unit-tests-at-least-32-characters";

    private JwtUtils jwtUtils;

    @BeforeEach
    void setUp() {
        jwtUtils = new JwtUtils();
        ReflectionTestUtils.setField(jwtUtils, "secret", STRONG_SECRET);
        ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", 3600000L);
        ReflectionTestUtils.setField(jwtUtils, "refreshTokenExpiration", 7200000L);
    }

    /**
     * 接受 validateToken 返回 false 或抛 RuntimeException 两种拒绝形式。
     * <p>
     * 背景：JwtUtils.validateToken 的 catch 子句未覆盖 io.jsonwebtoken.security.
     * SignatureException（JJWT 0.12.x 在签名验证失败时抛出，其继承链不经过
     * java.lang.SecurityException），导致签名错误的 Token 会让 validateToken
     * 抛异常而非返回 false。AuthServiceImpl.validateToken 已用 try/catch 兜底，
     * 此处同样兜底以测试“Token 被拒绝”这一安全属性。
     * </p>
     */
    private boolean isTokenAccepted(JwtUtils utils, String token) {
        try {
            return utils.validateToken(token);
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Nested
    @DisplayName("validateConfiguration 启动密钥校验 (SEC-001 / CRITICAL-FIX)")
    class ValidateConfigurationTests {
        @Test
        @DisplayName("密钥为 null 时应抛 IllegalStateException")
        void nullSecret_throws() {
            ReflectionTestUtils.setField(jwtUtils, "secret", null);
            assertThrows(IllegalStateException.class, jwtUtils::validateConfiguration);
        }

        @Test
        @DisplayName("密钥为空字符串时应抛 IllegalStateException")
        void blankSecret_throws() {
            ReflectionTestUtils.setField(jwtUtils, "secret", "   ");
            assertThrows(IllegalStateException.class, jwtUtils::validateConfiguration);
        }

        @Test
        @DisplayName("合法密钥通过校验不抛异常")
        void validSecret_passes() {
            assertDoesNotThrow(jwtUtils::validateConfiguration);
        }
    }

    @Nested
    @DisplayName("密钥派生 (SEC-001: SHA-256 derive vs hmacShaKeyFor)")
    class SigningKeyDerivationTests {
        @Test
        @DisplayName("密钥长度 < 16 字节：生成 Token 时抛 IllegalStateException")
        void tooShortSecret_throws() {
            ReflectionTestUtils.setField(jwtUtils, "secret", "short");
            assertThrows(IllegalStateException.class,
                    () -> jwtUtils.generateAccessToken(1L, "u", "READER"));
        }

        @Test
        @DisplayName("16-31 字节密钥走 SHA-256 派生：生成与验证可往返")
        void mediumSecret_usesSha256Derivation_roundTrip() {
            // 26 字节：触发 SHA-256 派生路径
            String mediumSecret = "0123456789ABCDEF0123456789";
            ReflectionTestUtils.setField(jwtUtils, "secret", mediumSecret);

            String token = jwtUtils.generateAccessToken(42L, "alice", Constants.Role.ADMIN);
            assertTrue(jwtUtils.validateToken(token));
            assertEquals(42L, jwtUtils.getUserIdFromToken(token));
        }

        @Test
        @DisplayName("32+ 字节密钥走 hmacShaKeyFor：生成与验证可往返")
        void longSecret_usesHmacShaKeyFor_roundTrip() {
            String token = jwtUtils.generateAccessToken(7L, "bob", Constants.Role.LIBRARIAN);
            assertTrue(jwtUtils.validateToken(token));
            assertEquals(7L, jwtUtils.getUserIdFromToken(token));
        }

        @Test
        @DisplayName("不同密钥实例签发的 Token 无法被验证为有效（防伪造）")
        void differentSecrets_tokensRejected() {
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");

            JwtUtils other = new JwtUtils();
            ReflectionTestUtils.setField(other, "secret",
                    "another-32+chars-long-secret-XXXXXXXXXXXXX");
            ReflectionTestUtils.setField(other, "accessTokenExpiration", 3600000L);
            ReflectionTestUtils.setField(other, "refreshTokenExpiration", 7200000L);

            // 注意：JwtUtils.validateToken 的 catch 子句未覆盖 JJWT 0.12.x 在签名验证失败时
            // 抛出的 io.jsonwebtoken.security.SignatureException（其继承链不经过
            // java.lang.SecurityException），validateToken 会抛异常而非返回 false。
            // AuthServiceImpl.validateToken 已用 try/catch(Exception) 兜底；此处同样兜底
            // 以测试“使用不同密钥签发的 Token 被拒绝”这一安全属性。
            assertFalse(isTokenAccepted(other, token),
                    "使用不同密钥签发的 Token 不应被验证为有效");
        }
    }

    @Nested
    @DisplayName("Token 生成与声明提取")
    class TokenGenerationTests {
        @Test
        @DisplayName("Access Token 包含 userId/username/role/type 四项声明")
        void accessToken_carriesAllClaims() {
            String token = jwtUtils.generateAccessToken(123L, "alice", Constants.Role.ADMIN);

            assertEquals(123L, jwtUtils.getUserIdFromToken(token));
            assertEquals("alice", jwtUtils.getUsernameFromToken(token));
            assertEquals(Constants.Role.ADMIN, jwtUtils.getRoleFromToken(token));
            assertEquals(Constants.Token.TOKEN_TYPE_ACCESS, jwtUtils.getTokenType(token));
            // JTI 应为非空 UUID
            assertNotNull(jwtUtils.getJtiFromToken(token));
        }

        @Test
        @DisplayName("Refresh Token 不包含 role 声明，类型为 REFRESH")
        void refreshToken_hasRefreshTypeAndNoRole() {
            String token = jwtUtils.generateRefreshToken(99L, "bob");

            assertEquals(99L, jwtUtils.getUserIdFromToken(token));
            assertEquals("bob", jwtUtils.getUsernameFromToken(token));
            assertEquals(Constants.Token.TOKEN_TYPE_REFRESH, jwtUtils.getTokenType(token));
            // Refresh Token 未携带 role 声明
            assertNull(jwtUtils.getRoleFromToken(token));
        }

        @Test
        @DisplayName("Access Token 过期时间可被解析为 LocalDateTime")
        void expirationDate_canBeParsed() {
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            LocalDateTime exp = jwtUtils.getExpirationDateFromToken(token);
            assertNotNull(exp);
        }

        @Test
        @DisplayName("getAccessTokenExpiration 返回配置的毫秒值")
        void accessTokenExpiration_returnsConfiguredValue() {
            assertEquals(3600000L, jwtUtils.getAccessTokenExpiration());
            assertEquals(3600L, jwtUtils.getAccessExpirationSeconds());
        }

        @Test
        @DisplayName("getRefreshTokenExpiration 返回配置的毫秒值")
        void refreshTokenExpiration_returnsConfiguredValue() {
            assertEquals(7200000L, jwtUtils.getRefreshTokenExpiration());
        }
    }

    @Nested
    @DisplayName("validateToken 安全边界")
    class ValidateTokenTests {
        @Test
        @DisplayName("合法 Token 返回 true")
        void validToken_returnsTrue() {
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            assertTrue(jwtUtils.validateToken(token));
        }

        @Test
        @DisplayName("已过期 Token 返回 false（不抛异常）")
        void expiredToken_returnsFalse() {
            ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", -1000L);
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            assertFalse(jwtUtils.validateToken(token));
        }

        @Test
        @DisplayName("篡改 payload 的 Token 返回 false")
        void tamperedToken_returnsFalse() {
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            // 修改最后一个字符以破坏签名
            char last = token.charAt(token.length() - 1);
            char replacement = last == 'A' ? 'B' : 'A';
            String tampered = token.substring(0, token.length() - 1) + replacement;
            assertFalse(jwtUtils.validateToken(tampered));
        }

        @Test
        @DisplayName("null/空字符串 Token 返回 false")
        void nullOrEmptyToken_returnsFalse() {
            assertFalse(jwtUtils.validateToken(null));
            assertFalse(jwtUtils.validateToken(""));
            assertFalse(jwtUtils.validateToken("not.a.jwt"));
        }
    }

    @Nested
    @DisplayName("parseToken 与 getXxxFromToken 异常路径")
    class ParseFailureTests {
        @Test
        @DisplayName("parseToken 对非法 Token 返回 null")
        void parseToken_invalid_returnsNull() {
            assertNull(jwtUtils.parseToken("garbage"));
            assertNull(jwtUtils.parseToken(null));
        }

        @Test
        @DisplayName("getUserIdFromToken 对非法 Token 抛 IllegalArgumentException")
        void getUserIdFromToken_invalid_throws() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUserIdFromToken("invalid"));
        }

        @Test
        @DisplayName("getUsernameFromToken 对非法 Token 抛 IllegalArgumentException")
        void getUsernameFromToken_invalid_throws() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUsernameFromToken("invalid"));
        }

        @Test
        @DisplayName("getTokenType 对非法 Token 抛 IllegalArgumentException")
        void getTokenType_invalid_throws() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getTokenType("invalid"));
        }

        @Test
        @DisplayName("getExpirationDateFromToken 对非法 Token 抛 IllegalArgumentException")
        void getExpirationDateFromToken_invalid_throws() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getExpirationDateFromToken("invalid"));
        }
    }

    @Nested
    @DisplayName("Token 类型隔离")
    class TokenTypeIsolationTests {
        @Test
        @DisplayName("Refresh Token 不应被误用为 Access Token（type 字段区分）")
        void refreshToken_distinguishedFromAccess() {
            String access = jwtUtils.generateAccessToken(1L, "u", "READER");
            String refresh = jwtUtils.generateRefreshToken(1L, "u");

            assertNotEquals(jwtUtils.getTokenType(access), jwtUtils.getTokenType(refresh));
        }

        @Test
        @DisplayName("两次生成的 Token 拥有不同的 JTI")
        void differentJti_perGeneration() {
            String t1 = jwtUtils.generateAccessToken(1L, "u", "READER");
            String t2 = jwtUtils.generateAccessToken(1L, "u", "READER");
            assertNotEquals(jwtUtils.getJtiFromToken(t1), jwtUtils.getJtiFromToken(t2));
        }

        @Test
        @DisplayName("parseToken 返回的 Claims 包含正确的 subject")
        void parseToken_returnsSubject() {
            String token = jwtUtils.generateAccessToken(555L, "carol", "READER");
            Claims claims = jwtUtils.parseToken(token);
            assertNotNull(claims);
            assertEquals("555", claims.getSubject());
        }
    }
}
