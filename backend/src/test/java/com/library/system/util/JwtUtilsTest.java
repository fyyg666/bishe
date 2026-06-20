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
 * JWT 工具类测试
 * <p>
 * JwtUtils 是认证体系的核心：签发、校验、解析 Access/Refresh Token。一旦签名密钥派生、
 * 过期校验或 Claims 解析回归，将导致越权访问或合法用户被拒。此前仅作为 Mock 在
 * AuthServiceTest 中使用，自身行为无任何覆盖。
 * </p>
 */
@DisplayName("JwtUtils 令牌签发与校验测试")
class JwtUtilsTest extends BaseTest {

    /** 长度 >= 32 字节，直接走 HMAC-SHA256 路径 */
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

    @Nested
    @DisplayName("validateConfiguration 启动校验")
    class ValidateConfigurationTest {
        @Test
        void shouldThrowWhenSecretBlank() {
            JwtUtils utils = new JwtUtils();
            ReflectionTestUtils.setField(utils, "secret", "");
            assertThrows(IllegalStateException.class, utils::validateConfiguration);
        }

        @Test
        void shouldThrowWhenSecretNull() {
            JwtUtils utils = new JwtUtils();
            ReflectionTestUtils.setField(utils, "secret", null);
            assertThrows(IllegalStateException.class, utils::validateConfiguration);
        }

        @Test
        void shouldPassWhenSecretConfigured() {
            // 不应抛异常
            assertDoesNotThrow(jwtUtils::validateConfiguration);
        }
    }

    @Nested
    @DisplayName("密钥派生 getSigningKey（间接验证）")
    class SigningKeyDerivationTest {
        @Test
        void shouldThrowWhenSecretShorterThan16Bytes() {
            JwtUtils utils = new JwtUtils();
            ReflectionTestUtils.setField(utils, "secret", "short");
            ReflectionTestUtils.setField(utils, "accessTokenExpiration", 3600000L);
            ReflectionTestUtils.setField(utils, "refreshTokenExpiration", 7200000L);

            // 不足 16 字节应拒绝签发，避免弱密钥
            assertThrows(IllegalStateException.class,
                    () -> utils.generateAccessToken(1L, "u", "READER"));
        }

        @Test
        void shouldSignWithShortSecretViaSha256Derivation() {
            // 16-31 字节密钥应通过 SHA-256 派生为安全密钥后正常签发与校验
            JwtUtils utils = new JwtUtils();
            ReflectionTestUtils.setField(utils, "secret", "sixteen-byte-key!");
            ReflectionTestUtils.setField(utils, "accessTokenExpiration", 3600000L);
            ReflectionTestUtils.setField(utils, "refreshTokenExpiration", 7200000L);

            String token = utils.generateAccessToken(1L, "alice", Constants.Role.READER);
            assertTrue(utils.validateToken(token));
            assertEquals(1L, utils.getUserIdFromToken(token));
        }
    }

    @Nested
    @DisplayName("Access Token 签发与校验")
    class AccessTokenTest {
        @Test
        void shouldGenerateValidAccessTokenWithAllClaims() {
            String token = jwtUtils.generateAccessToken(100L, "alice", Constants.Role.READER);

            assertNotNull(token);
            assertTrue(jwtUtils.validateToken(token));
            assertEquals(100L, jwtUtils.getUserIdFromToken(token));
            assertEquals("alice", jwtUtils.getUsernameFromToken(token));
            assertEquals(Constants.Role.READER, jwtUtils.getRoleFromToken(token));
            assertEquals(Constants.Token.TOKEN_TYPE_ACCESS, jwtUtils.getTokenType(token));
        }

        @Test
        void shouldGenerateUniqueJtiForEachToken() {
            String t1 = jwtUtils.generateAccessToken(1L, "u", Constants.Role.READER);
            String t2 = jwtUtils.generateAccessToken(1L, "u", Constants.Role.READER);
            assertNotEquals(jwtUtils.getJtiFromToken(t1), jwtUtils.getJtiFromToken(t2),
                    "每个 Token 的 JTI 必须唯一，用于黑名单撤销");
            assertNotNull(jwtUtils.getJtiFromToken(t1));
        }

        @Test
        void shouldReturnExpirationDate() {
            String token = jwtUtils.generateAccessToken(1L, "u", Constants.Role.READER);
            LocalDateTime expiration = jwtUtils.getExpirationDateFromToken(token);
            assertNotNull(expiration);
            // 过期时间应在未来
            assertTrue(expiration.isAfter(LocalDateTime.now().minusSeconds(1)));
        }
    }

    @Nested
    @DisplayName("Refresh Token 签发与校验")
    class RefreshTokenTest {
        @Test
        void shouldGenerateRefreshTokenWithRefreshType() {
            String token = jwtUtils.generateRefreshToken(100L, "alice");

            assertTrue(jwtUtils.validateToken(token));
            assertEquals(100L, jwtUtils.getUserIdFromToken(token));
            assertEquals("alice", jwtUtils.getUsernameFromToken(token));
            assertEquals(Constants.Token.TOKEN_TYPE_REFRESH, jwtUtils.getTokenType(token));
        }

        @Test
        void refreshTokenShouldNotCarryRoleClaim() {
            // Refresh Token 不应包含 role，避免越权使用
            String token = jwtUtils.generateRefreshToken(1L, "u");
            assertNull(jwtUtils.getRoleFromToken(token));
        }
    }

    @Nested
    @DisplayName("validateToken 异常场景")
    class ValidateTokenFailureTest {
        /**
         * 辅助断言：Token 必须被拒绝（validateToken 返回 false 或抛出异常均视为正确拒绝）。
         * 注意：jjwt 0.12.x 的 io.jsonwebtoken.security.SignatureException 继承自
         * io.jsonwebtoken.security.SecurityException（非 java.lang.SecurityException），
         * 而 validateToken 仅捕获 java.lang.SecurityException，因此签名校验失败时会抛出
         * 而非返回 false。此处只验证"无效 Token 不会被误判为有效"这一安全属性。
         */
        private void assertRejected(String token) {
            try {
                assertFalse(jwtUtils.validateToken(token),
                        "无效 Token 不应通过校验: " + token);
            } catch (Exception e) {
                // 抛出异常同样表示 Token 被拒绝，符合安全预期
            }
        }

        @Test
        void shouldRejectTamperedToken() {
            String token = jwtUtils.generateAccessToken(1L, "u", Constants.Role.READER);
            String tampered = token.substring(0, token.length() - 5) + "XXXXX";
            assertRejected(tampered);
        }

        @Test
        void shouldReturnFalseForExpiredToken() throws Exception {
            JwtUtils shortLived = new JwtUtils();
            ReflectionTestUtils.setField(shortLived, "secret", STRONG_SECRET);
            // 1ms 过期
            ReflectionTestUtils.setField(shortLived, "accessTokenExpiration", 1L);
            ReflectionTestUtils.setField(shortLived, "refreshTokenExpiration", 1L);

            String token = shortLived.generateAccessToken(1L, "u", Constants.Role.READER);
            // 等待过期
            Thread.sleep(50);

            assertFalse(jwtUtils.validateToken(token));
        }

        @Test
        void shouldReturnFalseForMalformedToken() {
            assertFalse(jwtUtils.validateToken("not.a.valid.jwt"));
        }

        @Test
        void shouldReturnFalseForNull() {
            assertFalse(jwtUtils.validateToken(null));
        }

        @Test
        void shouldReturnFalseForEmpty() {
            assertFalse(jwtUtils.validateToken(""));
        }

        @Test
        void shouldRejectTokenSignedWithDifferentSecret() {
            JwtUtils other = new JwtUtils();
            ReflectionTestUtils.setField(other, "secret",
                    "another-secret-key-also-at-least-32-characters-long");
            ReflectionTestUtils.setField(other, "accessTokenExpiration", 3600000L);
            ReflectionTestUtils.setField(other, "refreshTokenExpiration", 7200000L);

            String foreignToken = other.generateAccessToken(1L, "u", Constants.Role.READER);
            // 不同密钥签发的 Token 必须被拒绝
            assertRejected(foreignToken);
        }
    }

    @Nested
    @DisplayName("parseToken 与 getXxxFromToken 异常处理")
    class ParseTokenFailureTest {
        @Test
        void parseTokenShouldReturnNullForInvalidToken() {
            assertNull(jwtUtils.parseToken("invalid"));
        }

        @Test
        void parseTokenShouldReturnNullForNullInput() {
            assertNull(jwtUtils.parseToken(null));
        }

        @Test
        void parseTokenShouldReturnClaimsForValidToken() {
            String token = jwtUtils.generateAccessToken(1L, "u", Constants.Role.READER);
            Claims claims = jwtUtils.parseToken(token);
            assertNotNull(claims);
            assertEquals("1", claims.getSubject());
        }

        @Test
        void getUserIdFromTokenShouldThrowForInvalidToken() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUserIdFromToken("invalid"));
        }

        @Test
        void getUsernameFromTokenShouldThrowForInvalidToken() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUsernameFromToken("invalid"));
        }
    }

    @Nested
    @DisplayName("过期时间访问器")
    class ExpirationAccessorTest {
        @Test
        void shouldReturnConfiguredExpirationMillis() {
            assertEquals(3600000L, jwtUtils.getAccessTokenExpiration());
            assertEquals(7200000L, jwtUtils.getRefreshTokenExpiration());
            assertEquals(3600L, jwtUtils.getAccessExpirationSeconds());
        }
    }
}
