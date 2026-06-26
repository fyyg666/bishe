package com.library.system.util;

import com.library.system.base.BaseTest;
import com.library.system.common.Constants;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JwtUtils 单元测试
 * <p>
 * JwtUtils 是认证体系的核心：负责双 Token 的签发、校验、解析与过期处理，
 * 被 AuthService / JwtFilter 下游共享。既有测试中 JwtUtils 始终被 Mock，
 * 真实的签发-校验-解析-过期-防篡改逻辑此前无任何直接覆盖。
 * </p>
 */
@DisplayName("JwtUtils 令牌工具测试")
class JwtUtilsTest extends BaseTest {

    private static final String STRONG_SECRET =
            "test-jwt-secret-key-for-unit-tests-at-least-32-characters"; // 56 bytes -> HMAC-SHA256 原生路径
    private static final long ACCESS_EXPIRATION = 3_600_000L;   // 1 小时
    private static final long REFRESH_EXPIRATION = 72_000_000L; // 20 小时

    private JwtUtils newJwtUtils(String secret, long accessExp, long refreshExp) {
        JwtUtils jwtUtils = new JwtUtils();
        ReflectionTestUtils.setField(jwtUtils, "secret", secret);
        ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", accessExp);
        ReflectionTestUtils.setField(jwtUtils, "refreshTokenExpiration", refreshExp);
        return jwtUtils;
    }

    @Nested
    @DisplayName("validateConfiguration: 启动期密钥校验")
    class ConfigurationValidationTests {

        @Test
        @DisplayName("密钥为空 - 抛 IllegalStateException 阻止启动")
        void blankSecret_shouldThrow() {
            JwtUtils jwtUtils = newJwtUtils("", ACCESS_EXPIRATION, REFRESH_EXPIRATION);
            assertThrows(IllegalStateException.class, jwtUtils::validateConfiguration);
        }

        @Test
        @DisplayName("密钥为 null - 抛 IllegalStateException 阻止启动")
        void nullSecret_shouldThrow() {
            JwtUtils jwtUtils = new JwtUtils();
            ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", ACCESS_EXPIRATION);
            ReflectionTestUtils.setField(jwtUtils, "refreshTokenExpiration", REFRESH_EXPIRATION);
            assertThrows(IllegalStateException.class, jwtUtils::validateConfiguration);
        }

        @Test
        @DisplayName("合法强密钥 - 校验通过不抛异常")
        void strongSecret_shouldPass() {
            JwtUtils jwtUtils = newJwtUtils(STRONG_SECRET, ACCESS_EXPIRATION, REFRESH_EXPIRATION);
            jwtUtils.validateConfiguration();
        }
    }

    @Nested
    @DisplayName("Access Token 签发与解析")
    class AccessTokenTests {

        @Test
        @DisplayName("签发后可被校验通过，且声明可正确解析")
        void generateAndParseAccessToken() {
            JwtUtils jwtUtils = newJwtUtils(STRONG_SECRET, ACCESS_EXPIRATION, REFRESH_EXPIRATION);
            String token = jwtUtils.generateAccessToken(42L, "alice", Constants.Role.ADMIN);

            assertNotNull(token);
            assertTrue(jwtUtils.validateToken(token));

            assertEquals(42L, jwtUtils.getUserIdFromToken(token));
            assertEquals("alice", jwtUtils.getUsernameFromToken(token));
            assertEquals(Constants.Role.ADMIN, jwtUtils.getRoleFromToken(token));
            assertEquals(Constants.Token.TOKEN_TYPE_ACCESS, jwtUtils.getTokenType(token));

            String jti = jwtUtils.getJtiFromToken(token);
            assertNotNull(jti);
            // jti 应为合法 UUID（不抛异常即合法）
            UUID.fromString(jti);
        }

        @Test
        @DisplayName("过期时间为未来且不超过 access 过期窗口")
        void expirationIsInFuture() {
            JwtUtils jwtUtils = newJwtUtils(STRONG_SECRET, ACCESS_EXPIRATION, REFRESH_EXPIRATION);
            LocalDateTime before = LocalDateTime.now();
            String token = jwtUtils.generateAccessToken(1L, "u", Constants.Role.READER);
            LocalDateTime after = LocalDateTime.now();

            LocalDateTime expiration = jwtUtils.getExpirationDateFromToken(token);

            assertNotNull(expiration);
            assertTrue(expiration.isAfter(before));
            // 过期时间应在 [before, after + 过期窗口] 内
            assertTrue(expiration.isBefore(after.plusNanos(ACCESS_EXPIRATION * 1_000_000L + 1_000_000_000L)));
        }

        @Test
        @DisplayName("每次签发的 jti 不同")
        void jtiIsUnique() {
            JwtUtils jwtUtils = newJwtUtils(STRONG_SECRET, ACCESS_EXPIRATION, REFRESH_EXPIRATION);
            String t1 = jwtUtils.generateAccessToken(1L, "u", Constants.Role.READER);
            String t2 = jwtUtils.generateAccessToken(1L, "u", Constants.Role.READER);

            assertNotEquals(jwtUtils.getJtiFromToken(t1), jwtUtils.getJtiFromToken(t2));
        }
    }

    @Nested
    @DisplayName("Refresh Token 签发与解析")
    class RefreshTokenTests {

        @Test
        @DisplayName("Refresh Token 类型为 REFRESH 且可解析用户信息")
        void generateAndParseRefreshToken() {
            JwtUtils jwtUtils = newJwtUtils(STRONG_SECRET, ACCESS_EXPIRATION, REFRESH_EXPIRATION);
            String token = jwtUtils.generateRefreshToken(7L, "bob");

            assertNotNull(token);
            assertTrue(jwtUtils.validateToken(token));
            assertEquals(Constants.Token.TOKEN_TYPE_REFRESH, jwtUtils.getTokenType(token));
            assertEquals(7L, jwtUtils.getUserIdFromToken(token));
            assertEquals("bob", jwtUtils.getUsernameFromToken(token));
        }

        @Test
        @DisplayName("Refresh Token 不携带 role 声明 - getRoleFromToken 返回 null")
        void refreshTokenHasNoRoleClaim() {
            JwtUtils jwtUtils = newJwtUtils(STRONG_SECRET, ACCESS_EXPIRATION, REFRESH_EXPIRATION);
            String token = jwtUtils.generateRefreshToken(7L, "bob");

            assertNull(jwtUtils.getRoleFromToken(token));
        }
    }

    @Nested
    @DisplayName("validateToken: 令牌校验")
    class ValidateTokenTests {

        @Test
        @DisplayName("有效令牌 - 返回 true")
        void validToken_returnsTrue() {
            JwtUtils jwtUtils = newJwtUtils(STRONG_SECRET, ACCESS_EXPIRATION, REFRESH_EXPIRATION);
            String token = jwtUtils.generateAccessToken(1L, "u", Constants.Role.READER);
            assertTrue(jwtUtils.validateToken(token));
        }

        @Test
        @DisplayName("null 令牌 - 返回 false（不抛异常）")
        void nullToken_returnsFalse() {
            JwtUtils jwtUtils = newJwtUtils(STRONG_SECRET, ACCESS_EXPIRATION, REFRESH_EXPIRATION);
            assertFalse(jwtUtils.validateToken(null));
        }

        @Test
        @DisplayName("空串令牌 - 返回 false")
        void emptyToken_returnsFalse() {
            JwtUtils jwtUtils = newJwtUtils(STRONG_SECRET, ACCESS_EXPIRATION, REFRESH_EXPIRATION);
            assertFalse(jwtUtils.validateToken(""));
        }

        @Test
        @DisplayName("格式非法的随机串 - 返回 false")
        void malformedToken_returnsFalse() {
            JwtUtils jwtUtils = newJwtUtils(STRONG_SECRET, ACCESS_EXPIRATION, REFRESH_EXPIRATION);
            assertFalse(jwtUtils.validateToken("not.a.valid.jwt"));
        }

        @Test
        @DisplayName("用其它密钥签发的令牌 - 校验失败返回 false（防篡改/防伪造）")
        void foreignSecretToken_returnsFalse() {
            JwtUtils issuer = newJwtUtils(STRONG_SECRET, ACCESS_EXPIRATION, REFRESH_EXPIRATION);
            JwtUtils verifier = newJwtUtils(
                    "another-32+-byte-secret-key-for-verifier-tests!!", ACCESS_EXPIRATION, REFRESH_EXPIRATION);

            String token = issuer.generateAccessToken(1L, "u", Constants.Role.READER);
            assertFalse(verifier.validateToken(token));
        }

        @Test
        @DisplayName("已过期令牌 - 返回 false（确定性：负过期时间）")
        void expiredToken_returnsFalse() {
            JwtUtils jwtUtils = newJwtUtils(STRONG_SECRET, -10_000L, REFRESH_EXPIRATION);
            String token = jwtUtils.generateAccessToken(1L, "u", Constants.Role.READER);

            assertFalse(jwtUtils.validateToken(token));
            assertNull(jwtUtils.parseToken(token));
        }
    }

    @Nested
    @DisplayName("parseToken / claim 提取异常路径")
    class ParseFailureTests {

        @Test
        @DisplayName("非法令牌 - parseToken 返回 null")
        void invalidToken_parseReturnsNull() {
            JwtUtils jwtUtils = newJwtUtils(STRONG_SECRET, ACCESS_EXPIRATION, REFRESH_EXPIRATION);
            assertNull(jwtUtils.parseToken("garbage"));
        }

        @Test
        @DisplayName("解析失败的令牌 - getUserIdFromToken 抛 IllegalArgumentException")
        void invalidToken_getUserIdThrows() {
            JwtUtils jwtUtils = newJwtUtils(STRONG_SECRET, ACCESS_EXPIRATION, REFRESH_EXPIRATION);
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUserIdFromToken("garbage"));
        }

        @Test
        @DisplayName("解析失败的令牌 - getExpirationDateFromToken 抛 IllegalArgumentException")
        void invalidToken_getExpirationThrows() {
            JwtUtils jwtUtils = newJwtUtils(STRONG_SECRET, ACCESS_EXPIRATION, REFRESH_EXPIRATION);
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getExpirationDateFromToken("garbage"));
        }
    }

    @Nested
    @DisplayName("密钥派生与过期配置访问器")
    class KeyDerivationAndAccessorTests {

        @Test
        @DisplayName("16-31 字节密钥 - 走 SHA-256 派生路径，签发后仍可校验")
        void shortSecretDerivedViaSha256_stillWorks() {
            // 20 字节：触发 getSigningKey 中的 SHA-256 派生分支
            JwtUtils jwtUtils = newJwtUtils("abcdefghijklmnopqrst", ACCESS_EXPIRATION, REFRESH_EXPIRATION);
            String token = jwtUtils.generateAccessToken(1L, "u", Constants.Role.READER);

            assertTrue(jwtUtils.validateToken(token));
            assertEquals(1L, jwtUtils.getUserIdFromToken(token));
        }

        @Test
        @DisplayName("不足16字节密钥 - 签发时抛 IllegalStateException（拒绝弱密钥）")
        void tooShortSecret_shouldThrow() {
            JwtUtils jwtUtils = newJwtUtils("short", ACCESS_EXPIRATION, REFRESH_EXPIRATION);
            assertThrows(IllegalStateException.class,
                    () -> jwtUtils.generateAccessToken(1L, "u", Constants.Role.READER));
        }

        @Test
        @DisplayName("过期时间访问器返回配置值")
        void expirationAccessors() {
            JwtUtils jwtUtils = newJwtUtils(STRONG_SECRET, ACCESS_EXPIRATION, REFRESH_EXPIRATION);

            assertEquals(ACCESS_EXPIRATION, jwtUtils.getAccessTokenExpiration());
            assertEquals(REFRESH_EXPIRATION, jwtUtils.getRefreshTokenExpiration());
            assertEquals(ACCESS_EXPIRATION / 1000, jwtUtils.getAccessExpirationSeconds());
        }

        @Test
        @DisplayName("parseToken 返回的 Claims 包含 subject 与 type")
        void parseTokenReturnsClaims() {
            JwtUtils jwtUtils = newJwtUtils(STRONG_SECRET, ACCESS_EXPIRATION, REFRESH_EXPIRATION);
            String token = jwtUtils.generateAccessToken(99L, "u", Constants.Role.LIBRARIAN);

            Claims claims = jwtUtils.parseToken(token);
            assertNotNull(claims);
            assertEquals("99", claims.getSubject());
            assertEquals(Constants.Token.TOKEN_TYPE_ACCESS, claims.get("type", String.class));
        }
    }
}
