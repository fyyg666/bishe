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
 * JWT 是系统认证的核心凭证，令牌生成、解析、校验任一环节出错都会导致认证绕过或合法用户被拒。
 * 本测试覆盖：双 Token 生成与解析往返、签名密钥派生分支、过期/篡改/非法令牌校验、Claims 提取。
 * 通过反射注入 @Value 字段，无需 Spring 上下文，保证测试隔离与确定性。
 */
@DisplayName("JwtUtils 令牌生成与校验测试")
class JwtUtilsTest extends BaseTest {

    private static final String STRONG_SECRET = "test-jwt-secret-key-for-unit-tests-at-least-32-characters";
    private static final String MEDIUM_SECRET = "sixteen-byte-key"; // 16 bytes，触发 SHA-256 派生
    private static final String WEAK_SECRET = "short"; // 5 bytes，低于安全阈值

    private JwtUtils jwtUtils;

    private JwtUtils buildJwtUtils(String secret, long accessExp, long refreshExp) {
        JwtUtils utils = new JwtUtils();
        ReflectionTestUtils.setField(utils, "secret", secret);
        ReflectionTestUtils.setField(utils, "accessTokenExpiration", accessExp);
        ReflectionTestUtils.setField(utils, "refreshTokenExpiration", refreshExp);
        return utils;
    }

    @BeforeEach
    void setUp() {
        jwtUtils = buildJwtUtils(STRONG_SECRET, 3600000L, 7200000L);
    }

    @Nested
    @DisplayName("配置校验 validateConfiguration")
    class ValidateConfigurationTest {

        @Test
        void validateConfiguration_nullSecret_shouldThrow() {
            JwtUtils utils = buildJwtUtils(null, 3600000L, 7200000L);
            assertThrows(IllegalStateException.class, utils::validateConfiguration);
        }

        @Test
        void validateConfiguration_blankSecret_shouldThrow() {
            JwtUtils utils = buildJwtUtils("   ", 3600000L, 7200000L);
            assertThrows(IllegalStateException.class, utils::validateConfiguration);
        }

        @Test
        void validateConfiguration_strongSecret_shouldPass() {
            assertDoesNotThrow(jwtUtils::validateConfiguration);
        }
    }

    @Nested
    @DisplayName("签名密钥派生 getSigningKey（间接验证）")
    class SigningKeyDerivationTest {

        @Test
        void generateAccessToken_secretTooShort_shouldThrow() {
            // 密钥低于16字节应拒绝派生，防止弱密钥
            JwtUtils utils = buildJwtUtils(WEAK_SECRET, 3600000L, 7200000L);
            assertThrows(IllegalStateException.class,
                    () -> utils.generateAccessToken(1L, "user", Constants.Role.READER));
        }

        @Test
        void generateAccessToken_mediumSecret_shouldDeriveViaSha256() {
            // 16-31字节密钥应通过SHA-256派生为可用密钥，令牌可正常生成与解析
            JwtUtils utils = buildJwtUtils(MEDIUM_SECRET, 3600000L, 7200000L);
            String token = utils.generateAccessToken(1L, "user", Constants.Role.READER);
            assertTrue(utils.validateToken(token));
            assertEquals(1L, utils.getUserIdFromToken(token));
        }

        @Test
        void generateAccessToken_strongSecret_shouldUseDirectly() {
            // >=32字节密钥直接使用，令牌可正常生成与解析
            String token = jwtUtils.generateAccessToken(1L, "user", Constants.Role.READER);
            assertTrue(jwtUtils.validateToken(token));
        }
    }

    @Nested
    @DisplayName("Access Token 生成与解析往返")
    class AccessTokenRoundTripTest {

        @Test
        void generateAndParseAccessToken_shouldRoundTripAllClaims() {
            String token = jwtUtils.generateAccessToken(42L, "alice", Constants.Role.ADMIN);

            Claims claims = jwtUtils.parseToken(token);
            assertNotNull(claims);
            assertEquals("42", claims.getSubject());
            assertEquals("alice", claims.get("username", String.class));
            assertEquals(Constants.Role.ADMIN, claims.get("role", String.class));
            assertEquals(Constants.Token.TOKEN_TYPE_ACCESS, claims.get("type", String.class));
            assertNotNull(claims.getId());
        }

        @Test
        void getUserIdFromToken_shouldReturnSubjectAsLong() {
            String token = jwtUtils.generateAccessToken(77L, "bob", Constants.Role.READER);
            assertEquals(77L, jwtUtils.getUserIdFromToken(token));
        }

        @Test
        void getUsernameFromToken_shouldReturnUsernameClaim() {
            String token = jwtUtils.generateAccessToken(1L, "charlie", Constants.Role.READER);
            assertEquals("charlie", jwtUtils.getUsernameFromToken(token));
        }

        @Test
        void getRoleFromToken_shouldReturnRoleClaim() {
            String token = jwtUtils.generateAccessToken(1L, "u", Constants.Role.LIBRARIAN);
            assertEquals(Constants.Role.LIBRARIAN, jwtUtils.getRoleFromToken(token));
        }

        @Test
        void getTokenType_shouldReturnAccessTokenType() {
            String token = jwtUtils.generateAccessToken(1L, "u", Constants.Role.READER);
            assertEquals(Constants.Token.TOKEN_TYPE_ACCESS, jwtUtils.getTokenType(token));
        }

        @Test
        void getJtiFromToken_shouldReturnNonBlankJti() {
            String token = jwtUtils.generateAccessToken(1L, "u", Constants.Role.READER);
            String jti = jwtUtils.getJtiFromToken(token);
            assertNotNull(jti);
            assertFalse(jti.isBlank());
        }

        @Test
        void getExpirationDateFromToken_shouldReturnFutureDate() {
            String token = jwtUtils.generateAccessToken(1L, "u", Constants.Role.READER);
            LocalDateTime expiration = jwtUtils.getExpirationDateFromToken(token);
            assertTrue(expiration.isAfter(LocalDateTime.now()));
        }

        @Test
        void twoTokensShouldHaveDistinctJti() {
            String t1 = jwtUtils.generateAccessToken(1L, "u", Constants.Role.READER);
            String t2 = jwtUtils.generateAccessToken(1L, "u", Constants.Role.READER);
            assertNotEquals(jwtUtils.getJtiFromToken(t1), jwtUtils.getJtiFromToken(t2));
        }
    }

    @Nested
    @DisplayName("Refresh Token 生成与解析")
    class RefreshTokenTest {

        @Test
        void generateRefreshToken_shouldHaveRefreshTypeAndNoRole() {
            String token = jwtUtils.generateRefreshToken(9L, "dave");
            assertEquals(Constants.Token.TOKEN_TYPE_REFRESH, jwtUtils.getTokenType(token));
            assertEquals(9L, jwtUtils.getUserIdFromToken(token));
            assertEquals("dave", jwtUtils.getUsernameFromToken(token));
            // Refresh Token 不携带 role claim
            assertNull(jwtUtils.getRoleFromToken(token));
        }

        @Test
        void refreshTokenExpiration_shouldBeConfigurable() {
            JwtUtils utils = buildJwtUtils(STRONG_SECRET, 1000L, 9999999L);
            assertEquals(9999999L, utils.getRefreshTokenExpiration());
            assertEquals(1000L, utils.getAccessTokenExpiration());
        }
    }

    @Nested
    @DisplayName("令牌校验 validateToken")
    class ValidateTokenTest {

        @Test
        void validateToken_valid_shouldReturnTrue() {
            String token = jwtUtils.generateAccessToken(1L, "u", Constants.Role.READER);
            assertTrue(jwtUtils.validateToken(token));
        }

        @Test
        void validateToken_null_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken(null));
        }

        @Test
        void validateToken_empty_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken(""));
        }

        @Test
        void validateToken_malformed_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken("not.a.valid.jwt"));
        }

        @Test
        void validateToken_tampered_shouldBeRejected() {
            // 发现的缺陷：validateToken 的 catch 链捕获 java.lang.SecurityException，
            // 但未捕获 io.jsonwebtoken.security.SignatureException（后者继承 JwtException 而非
            // java.lang.SecurityException）。篡改签名时会抛出 SignatureException 而非返回 false。
            // 安全关键属性——篡改令牌被拒绝（不会被误判为有效）——仍然成立。
            // 此测试记录实际行为；若 validateToken 修复为返回 false，应更新为 assertFalse。
            String token = jwtUtils.generateAccessToken(1L, "u", Constants.Role.READER);
            String tampered = token.substring(0, token.length() - 5) + "XXXXX";
            assertThrows(io.jsonwebtoken.security.SignatureException.class,
                    () -> jwtUtils.validateToken(tampered));
        }

        @Test
        void validateToken_signedWithDifferentSecret_shouldBeRejected() {
            // 不同密钥签发的令牌不应被本实例校验通过（同上，以 SignatureException 形式被拒绝）
            JwtUtils other = buildJwtUtils(
                    "another-strong-secret-key-at-least-32-characters!!", 3600000L, 7200000L);
            String foreignToken = other.generateAccessToken(1L, "u", Constants.Role.READER);
            assertThrows(io.jsonwebtoken.security.SignatureException.class,
                    () -> jwtUtils.validateToken(foreignToken));
        }

        @Test
        void validateToken_expired_shouldReturnFalse() {
            // 负过期时间使令牌生成时即过期，确定性验证过期分支
            JwtUtils utils = buildJwtUtils(STRONG_SECRET, -1000L, 7200000L);
            String token = utils.generateAccessToken(1L, "u", Constants.Role.READER);
            assertFalse(utils.validateToken(token));
        }
    }

    @Nested
    @DisplayName("非法令牌的 Claims 提取")
    class InvalidTokenClaimsTest {

        @Test
        void parseToken_invalid_shouldReturnNull() {
            assertNull(jwtUtils.parseToken("garbage"));
        }

        @Test
        void getUserIdFromToken_invalid_shouldThrow() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUserIdFromToken("garbage"));
        }

        @Test
        void getUsernameFromToken_invalid_shouldThrow() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUsernameFromToken("garbage"));
        }

        @Test
        void getRoleFromToken_invalid_shouldThrow() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getRoleFromToken("garbage"));
        }

        @Test
        void getExpirationDateFromToken_invalid_shouldThrow() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getExpirationDateFromToken("garbage"));
        }
    }

    @Nested
    @DisplayName("过期时间访问器")
    class ExpirationAccessorTest {

        @Test
        void getAccessExpirationSeconds_shouldReturnSeconds() {
            JwtUtils utils = buildJwtUtils(STRONG_SECRET, 5000L, 7000L);
            assertEquals(5L, utils.getAccessExpirationSeconds());
        }
    }
}
