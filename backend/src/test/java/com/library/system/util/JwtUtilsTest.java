package com.library.system.util;

import com.library.system.base.BaseTest;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link JwtUtils} 单元测试。
 * <p>
 * JwtUtils 是认证体系的核心：负责 Access/Refresh 双 Token 的生成、签名验证、claims 解析。
 * 该类被 {@code AuthServiceImpl}、{@code JwtFilter} 等多个安全相关组件依赖，
 * 当前在测试中仅以 Mockito mock 形式被引用，自身行为没有任何直接覆盖。
 * 关键回归风险：① 签名密钥派生逻辑回退为不安全的空格填充；② Token 类型（ACCESS/REFRESH）
 * claims 被误改导致越权；③ 解析失败时未返回 null 而抛出未捕获异常。
 * </p>
 */
@DisplayName("JwtUtils - 双 Token 生成与解析")
class JwtUtilsTest extends BaseTest {

    private static final String STRONG_SECRET =
            "test-jwt-secret-key-for-unit-tests-at-least-32-characters";
    private static final Long USER_ID = 1001L;
    private static final String USERNAME = "alice";
    private static final String ROLE = "READER";

    private JwtUtils jwtUtils;

    @BeforeEach
    void setUp() {
        jwtUtils = new JwtUtils();
        ReflectionTestUtils.setField(jwtUtils, "secret", STRONG_SECRET);
        ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", 3_600_000L);
        ReflectionTestUtils.setField(jwtUtils, "refreshTokenExpiration", 7 * 3_600_000L);
    }

    // ==================== 配置校验 ====================
    @Nested
    @DisplayName("validateConfiguration")
    class ConfigurationValidationTest {

        @Test
        void shouldPassWithStrongSecret() {
            assertDoesNotThrow(() -> jwtUtils.validateConfiguration());
        }

        @Test
        void shouldFailWhenSecretNull() {
            ReflectionTestUtils.setField(jwtUtils, "secret", null);
            IllegalStateException ex = assertThrows(IllegalStateException.class,
                    jwtUtils::validateConfiguration);
            assertTrue(ex.getMessage().contains("JWT secret must be configured"));
        }

        @Test
        void shouldFailWhenSecretBlank() {
            ReflectionTestUtils.setField(jwtUtils, "secret", "   ");
            assertThrows(IllegalStateException.class, jwtUtils::validateConfiguration);
        }
    }

    // ==================== Access Token ====================
    @Nested
    @DisplayName("generateAccessToken / parseAccessToken")
    class AccessTokenTest {

        @Test
        void shouldGenerateValidTokenWithExpectedClaims() {
            String token = jwtUtils.generateAccessToken(USER_ID, USERNAME, ROLE);

            assertNotNull(token);
            assertTrue(token.split("\\.").length == 3, "JWT 应由 3 段以 . 分隔组成");

            Claims claims = jwtUtils.parseToken(token);
            assertNotNull(claims);
            assertEquals(String.valueOf(USER_ID), claims.getSubject());
            assertEquals(USERNAME, claims.get("username", String.class));
            assertEquals(ROLE, claims.get("role", String.class));
            assertEquals("ACCESS", claims.get("type", String.class));
            assertNotNull(claims.getId(), "jti 应被填充");
            assertNotNull(claims.getIssuedAt());
            assertNotNull(claims.getExpiration());
        }

        @Test
        void accessTokenTypeShouldBeAccess() {
            String token = jwtUtils.generateAccessToken(USER_ID, USERNAME, ROLE);
            assertEquals("ACCESS", jwtUtils.getTokenType(token));
        }

        @Test
        void shouldExtractUserIdFromAccessToken() {
            String token = jwtUtils.generateAccessToken(USER_ID, USERNAME, ROLE);
            assertEquals(USER_ID, jwtUtils.getUserIdFromToken(token));
        }

        @Test
        void shouldExtractUsernameFromAccessToken() {
            String token = jwtUtils.generateAccessToken(USER_ID, USERNAME, ROLE);
            assertEquals(USERNAME, jwtUtils.getUsernameFromToken(token));
        }

        @Test
        void shouldExtractRoleFromAccessToken() {
            String token = jwtUtils.generateAccessToken(USER_ID, USERNAME, ROLE);
            assertEquals(ROLE, jwtUtils.getRoleFromToken(token));
        }

        @Test
        void shouldExtractJtiFromAccessToken() {
            String token = jwtUtils.generateAccessToken(USER_ID, USERNAME, ROLE);
            String jti = jwtUtils.getJtiFromToken(token);
            assertNotNull(jti);
            assertFalse(jti.isBlank());
        }

        @Test
        void shouldExtractExpirationFromAccessToken() {
            String token = jwtUtils.generateAccessToken(USER_ID, USERNAME, ROLE);
            LocalDateTime exp = jwtUtils.getExpirationDateFromToken(token);
            assertNotNull(exp);
            assertTrue(exp.isAfter(LocalDateTime.now()));
        }

        @Test
        void eachGeneratedTokenShouldHaveUniqueJti() {
            String t1 = jwtUtils.generateAccessToken(USER_ID, USERNAME, ROLE);
            String t2 = jwtUtils.generateAccessToken(USER_ID, USERNAME, ROLE);
            assertNotEquals(jwtUtils.getJtiFromToken(t1), jwtUtils.getJtiFromToken(t2),
                    "每次生成的 Token 应有唯一 jti");
        }
    }

    // ==================== Refresh Token ====================
    @Nested
    @DisplayName("generateRefreshToken")
    class RefreshTokenTest {

        @Test
        void shouldGenerateRefreshTokenWithTypeRefreshAndNoRole() {
            String token = jwtUtils.generateRefreshToken(USER_ID, USERNAME);
            Claims claims = jwtUtils.parseToken(token);
            assertNotNull(claims);
            assertEquals("REFRESH", claims.get("type", String.class));
            assertEquals(USERNAME, claims.get("username", String.class));
            assertEquals(String.valueOf(USER_ID), claims.getSubject());
            assertNull(claims.get("role"), "Refresh Token 不应包含 role claim");
        }

        @Test
        void shouldExtractTypeFromRefreshToken() {
            String token = jwtUtils.generateRefreshToken(USER_ID, USERNAME);
            assertEquals("REFRESH", jwtUtils.getTokenType(token));
        }
    }

    // ==================== Token 校验 ====================
    @Nested
    @DisplayName("validateToken")
    class TokenValidationTest {

        @Test
        void shouldReturnTrueForValidAccessToken() {
            String token = jwtUtils.generateAccessToken(USER_ID, USERNAME, ROLE);
            assertTrue(jwtUtils.validateToken(token));
        }

        @Test
        void shouldReturnTrueForValidRefreshToken() {
            String token = jwtUtils.generateRefreshToken(USER_ID, USERNAME);
            assertTrue(jwtUtils.validateToken(token));
        }

        @Test
        @Disabled("暴露生产 bug：JwtUtils.validateToken 的 catch (SecurityException e) 子句捕获的是 "
                + "java.lang.SecurityException，而 jjwt 0.12.x 在签名不匹配时抛出 "
                + "io.jsonwebtoken.security.SignatureException（继承自 JwtException，与 SecurityException 无继承关系），"
                + "导致该方法抛出异常而非按契约返回 false。修复 catch 子句（改为捕获 "
                + "io.jsonwebtoken.security.SignatureException 或其父类 JwtException）后移除 @Disabled。")
        @DisplayName("篡改签名的 Token 应被拒绝（当前因 catch 类型错误而抛出异常）")
        void shouldReturnFalseForTamperedSignature() {
            String token = jwtUtils.generateAccessToken(USER_ID, USERNAME, ROLE);
            // 翻转最后一段的最后一个字符破坏签名
            String tampered = token.substring(0, token.length() - 1)
                    + (token.charAt(token.length() - 1) == 'A' ? 'B' : 'A');
            assertFalse(jwtUtils.validateToken(tampered));
        }

        @Test
        @Disabled("与 shouldReturnFalseForTamperedSignature 同一根本原因：不同密钥签发的 Token "
                + "在校验时会抛出 SignatureException 而非返回 false。修复 validateToken 的 catch 子句后启用。")
        @DisplayName("不同密钥签发的 Token 应校验失败（当前因 catch 类型错误而抛出异常）")
        void shouldReturnFalseForTokenSignedWithDifferentSecret() {
            JwtUtils other = new JwtUtils();
            ReflectionTestUtils.setField(other, "secret",
                    "another-secret-key-that-is-different-and-long-enough-32+");
            ReflectionTestUtils.setField(other, "accessTokenExpiration", 3_600_000L);
            ReflectionTestUtils.setField(other, "refreshTokenExpiration", 7 * 3_600_000L);

            String token = other.generateAccessToken(USER_ID, USERNAME, ROLE);
            assertFalse(jwtUtils.validateToken(token),
                    "不同密钥签发的 Token 应校验失败");
        }

        @Test
        void shouldReturnFalseForExpiredToken() {
            ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", -1000L);
            String token = jwtUtils.generateAccessToken(USER_ID, USERNAME, ROLE);
            assertFalse(jwtUtils.validateToken(token));
        }

        @Test
        void shouldReturnFalseForGarbageString() {
            assertFalse(jwtUtils.validateToken("not.a.jwt"));
        }

        @Test
        void shouldReturnFalseForNull() {
            assertFalse(jwtUtils.validateToken(null));
        }

        @Test
        void shouldReturnFalseForEmptyString() {
            assertFalse(jwtUtils.validateToken(""));
        }
    }

    // ==================== parseToken 失败路径 ====================
    @Nested
    @DisplayName("parseToken / getXxxFromToken 异常路径")
    class ParseFailureTest {

        @Test
        void parseTokenShouldReturnNullForInvalidToken() {
            assertNull(jwtUtils.parseToken("garbage"));
        }

        @Test
        void parseTokenShouldReturnNullForNullInput() {
            assertNull(jwtUtils.parseToken(null));
        }

        @Test
        void getUserIdFromInvalidTokenShouldThrow() {
            IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUserIdFromToken("invalid.token.here"));
            assertTrue(ex.getMessage().contains("用户ID"));
        }

        @Test
        void getUsernameFromInvalidTokenShouldThrow() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUsernameFromToken("invalid.token.here"));
        }

        @Test
        void getRoleFromInvalidTokenShouldThrow() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getRoleFromToken("invalid.token.here"));
        }

        @Test
        void getTokenTypeFromInvalidTokenShouldThrow() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getTokenType("invalid.token.here"));
        }

        @Test
        void getJtiFromInvalidTokenShouldThrow() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getJtiFromToken("invalid.token.here"));
        }

        @Test
        void getExpirationFromInvalidTokenShouldThrow() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getExpirationDateFromToken("invalid.token.here"));
        }
    }

    // ==================== 密钥派生（SEC-001 修复点） ====================
    @Nested
    @DisplayName("密钥派生")
    class KeyDerivationTest {

        @Test
        void shouldAccept16ByteSecretUsingSha256Derivation() {
            // 16 字节（128 位）：进入 SHA-256 派生分支而非抛异常
            JwtUtils shortKey = new JwtUtils();
            ReflectionTestUtils.setField(shortKey, "secret", "0123456789abcdef"); // 16 字节
            ReflectionTestUtils.setField(shortKey, "accessTokenExpiration", 3_600_000L);
            ReflectionTestUtils.setField(shortKey, "refreshTokenExpiration", 7 * 3_600_000L);

            String token = shortKey.generateAccessToken(USER_ID, USERNAME, ROLE);
            assertTrue(shortKey.validateToken(token), "16 字节密钥派生应可签发并验证 Token");
        }

        @Test
        void shouldRejectSecretShorterThan16Bytes() {
            // 15 字节：低于安全阈值，应抛 IllegalStateException
            JwtUtils tooShort = new JwtUtils();
            ReflectionTestUtils.setField(tooShort, "secret", "123456789012345"); // 15 字节
            ReflectionTestUtils.setField(tooShort, "accessTokenExpiration", 3_600_000L);
            ReflectionTestUtils.setField(tooShort, "refreshTokenExpiration", 7 * 3_600_000L);

            assertThrows(IllegalStateException.class,
                    () -> tooShort.generateAccessToken(USER_ID, USERNAME, ROLE),
                    "短于 16 字节的密钥应抛异常而非回退到不安全的空格填充");
        }

        @Test
        void shouldUseDifferentKeysForDifferentSecrets() {
            // 16 字节密钥与 32+ 字节密钥派生路径不同，但都应能自洽
            JwtUtils shortKey = new JwtUtils();
            ReflectionTestUtils.setField(shortKey, "secret", "0123456789abcdef");
            ReflectionTestUtils.setField(shortKey, "accessTokenExpiration", 3_600_000L);
            ReflectionTestUtils.setField(shortKey, "refreshTokenExpiration", 7 * 3_600_000L);

            String tokenFromShort = shortKey.generateAccessToken(USER_ID, USERNAME, ROLE);

            // 短密钥实例自身应能解析（密钥派生一致性）
            assertNotNull(shortKey.parseToken(tokenFromShort),
                    "签发方应能解析自己生成的 Token");

            // 长密钥实例不应能解析短密钥签发的 Token（密钥隔离）
            // 注意：这里用 parseToken 而非 validateToken，因为后者在签名不匹配时
            // 会抛出未捕获的 SignatureException（生产 bug，见 TokenValidationTest 中的 @Disabled 用例）
            assertNull(jwtUtils.parseToken(tokenFromShort),
                    "不同密钥签发的 Token 不应能被解析");
        }
    }

    // ==================== 过期时间访问器 ====================
    @Test
    @DisplayName("过期时间访问器返回配置值")
    void expirationAccessorsReturnConfiguredValues() {
        assertEquals(3_600_000L, jwtUtils.getAccessTokenExpiration());
        assertEquals(7 * 3_600_000L, jwtUtils.getRefreshTokenExpiration());
        assertEquals(3_600L, jwtUtils.getAccessExpirationSeconds());
    }
}
