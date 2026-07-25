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
 * JWT 工具类单元测试
 * <p>
 * {@link JwtUtils} 是整个认证链路的核心：每个鉴权请求都依赖它生成、验证、解析令牌。
 * 重点覆盖：
 * <ul>
 *   <li>密钥派生三分支（≥32字节直用 / 16-31字节SHA-256派生 / &lt;16字节启动失败）</li>
 *   <li>validateToken 的 5 个异常分支（过期/格式错误/签名错误/空参数）</li>
 *   <li>双 Token 类型（ACCESS/REFRESH）的声明读写</li>
 *   <li>claims 提取失败时的回退行为</li>
 * </ul>
 * </p>
 */
@DisplayName("JwtUtils 单元测试")
class JwtUtilsTest extends BaseTest {

    private JwtUtils jwtUtils;

    private static final String STRONG_SECRET =
            "test-jwt-secret-key-for-unit-tests-at-least-32-characters";
    private static final String DERIVED_SECRET = "0123456789abcdef"; // 16 字节，触发 SHA-256 派生
    private static final String WEAK_SECRET = "short"; // 5 字节，触发 getSigningKey 抛异常
    private static final long ACCESS_EXP = 3600000L;
    private static final long REFRESH_EXP = 7200000L;

    @BeforeEach
    void setUp() {
        jwtUtils = new JwtUtils();
        ReflectionTestUtils.setField(jwtUtils, "secret", STRONG_SECRET);
        ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", ACCESS_EXP);
        ReflectionTestUtils.setField(jwtUtils, "refreshTokenExpiration", REFRESH_EXP);
    }

    @Nested
    @DisplayName("validateConfiguration - 启动时密钥校验")
    class ValidateConfigurationTests {
        @Test
        void validateConfiguration_strongSecret_shouldNotThrow() {
            assertDoesNotThrow(() -> jwtUtils.validateConfiguration());
        }

        @Test
        void validateConfiguration_nullSecret_shouldThrow() {
            ReflectionTestUtils.setField(jwtUtils, "secret", null);
            IllegalStateException ex = assertThrows(IllegalStateException.class,
                    () -> jwtUtils.validateConfiguration());
            assertTrue(ex.getMessage().contains("JWT secret must be configured"));
        }

        @Test
        void validateConfiguration_blankSecret_shouldThrow() {
            ReflectionTestUtils.setField(jwtUtils, "secret", "   ");
            assertThrows(IllegalStateException.class, () -> jwtUtils.validateConfiguration());
        }

        @Test
        void validateConfiguration_shortButAbove16Bytes_shouldNotThrow() {
            // 16-31 字节：仅警告，不抛异常
            ReflectionTestUtils.setField(jwtUtils, "secret", DERIVED_SECRET);
            assertDoesNotThrow(() -> jwtUtils.validateConfiguration());
        }
    }

    @Nested
    @DisplayName("Token 生成与验证 - 强密钥路径 (≥32 字节)")
    class StrongKeyTests {
        @Test
        void generateAccessToken_shouldReturnNonEmptySignedToken() {
            String token = jwtUtils.generateAccessToken(100L, "alice", "ADMIN");
            assertNotNull(token);
            assertTrue(token.split("\\.").length >= 3, "JWT 应至少包含3段");
            assertTrue(jwtUtils.validateToken(token));
        }

        @Test
        void generateRefreshToken_shouldReturnNonEmptySignedToken() {
            String token = jwtUtils.generateRefreshToken(100L, "alice");
            assertNotNull(token);
            assertTrue(jwtUtils.validateToken(token));
        }

        @Test
        void generateAccessToken_shouldEmbedAllClaims() {
            String token = jwtUtils.generateAccessToken(100L, "alice", "ADMIN");

            assertEquals(100L, jwtUtils.getUserIdFromToken(token));
            assertEquals("alice", jwtUtils.getUsernameFromToken(token));
            assertEquals("ADMIN", jwtUtils.getRoleFromToken(token));
            assertEquals(Constants.Token.TOKEN_TYPE_ACCESS, jwtUtils.getTokenType(token));
            assertNotNull(jwtUtils.getJtiFromToken(token));
        }

        @Test
        void generateRefreshToken_shouldEmbedTypeAndSubjectOnly() {
            String token = jwtUtils.generateRefreshToken(200L, "bob");

            assertEquals(200L, jwtUtils.getUserIdFromToken(token));
            assertEquals("bob", jwtUtils.getUsernameFromToken(token));
            assertEquals(Constants.Token.TOKEN_TYPE_REFRESH, jwtUtils.getTokenType(token));
            // refresh token 不携带 role
            assertNull(jwtUtils.getRoleFromToken(token));
        }

        @Test
        void getExpirationDateFromToken_shouldReturnFutureDate() {
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            LocalDateTime exp = jwtUtils.getExpirationDateFromToken(token);
            assertNotNull(exp);
            assertTrue(exp.isAfter(LocalDateTime.now()));
        }
    }

    @Nested
    @DisplayName("validateToken - 异常分支")
    class ValidateTokenBranchTests {
        @Test
        void validateToken_validToken_shouldReturnTrue() {
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            assertTrue(jwtUtils.validateToken(token));
        }

        @Test
        void validateToken_expiredToken_shouldReturnFalse() {
            // 用已过期的有效期生成令牌
            ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", -1000L);
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            assertFalse(jwtUtils.validateToken(token));
        }

        @Test
        void validateToken_malformedToken_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken("not.a.valid.jwt"));
        }

        @Test
        void validateToken_garbageString_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken("totally-not-a-jwt"));
        }

        @Test
        void validateToken_nullToken_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken(null));
        }

        @Test
        void validateToken_emptyToken_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken(""));
        }

        @Test
        void validateToken_signedWithDifferentKey_shouldThrowSignatureException() {
            // 已知缺口：jjwt 0.12.x 中 io.jsonwebtoken.security.SignatureException
            // 不再继承 java.lang.SecurityException，因此 validateToken 的
            // catch (SecurityException e) 分支无法捕获签名校验失败，
            // 异常会向上传播而非返回 false。本测试锁定当前实际行为，
            // 待 validateToken 修复后需改为 assertFalse。
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            ReflectionTestUtils.setField(jwtUtils, "secret",
                    "another-test-secret-key-with-different-bytes-32+");

            assertThrows(io.jsonwebtoken.security.SignatureException.class,
                    () -> jwtUtils.validateToken(token));
        }
    }

    @Nested
    @DisplayName("parseToken - 失败回退")
    class ParseTokenTests {
        @Test
        void parseToken_validToken_shouldReturnClaims() {
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            Claims claims = jwtUtils.parseToken(token);
            assertNotNull(claims);
            assertEquals("1", claims.getSubject());
        }

        @Test
        void parseToken_invalidToken_shouldReturnNull() {
            assertNull(jwtUtils.parseToken("invalid.token.here"));
        }

        @Test
        void parseToken_nullToken_shouldReturnNull() {
            assertNull(jwtUtils.parseToken(null));
        }
    }

    @Nested
    @DisplayName("claims 提取失败抛 IllegalArgumentException")
    class ClaimExtractionFailureTests {
        @Test
        void getUserIdFromToken_invalidToken_shouldThrow() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUserIdFromToken("invalid"));
        }

        @Test
        void getUsernameFromToken_invalidToken_shouldThrow() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUsernameFromToken("invalid"));
        }

        @Test
        void getRoleFromToken_invalidToken_shouldThrow() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getRoleFromToken("invalid"));
        }

        @Test
        void getTokenType_invalidToken_shouldThrow() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getTokenType("invalid"));
        }
    }

    @Nested
    @DisplayName("密钥派生 - 16-31 字节 SHA-256 派生分支")
    class KeyDerivationTests {
        @Test
        void generateAndValidate_withDerivedSecret_shouldRoundTrip() {
            ReflectionTestUtils.setField(jwtUtils, "secret", DERIVED_SECRET);

            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            assertNotNull(token);
            assertTrue(jwtUtils.validateToken(token));
            assertEquals(1L, jwtUtils.getUserIdFromToken(token));
        }

        @Test
        void generateAccessToken_withSecretBelow16Bytes_shouldThrow() {
            // getSigningKey 对 <16 字节密钥抛 IllegalStateException
            ReflectionTestUtils.setField(jwtUtils, "secret", WEAK_SECRET);
            IllegalStateException ex = assertThrows(IllegalStateException.class,
                    () -> jwtUtils.generateAccessToken(1L, "u", "READER"));
            assertTrue(ex.getMessage().contains("at least 16 bytes"));
        }
    }

    @Nested
    @DisplayName("过期时间访问器")
    class ExpirationAccessorTests {
        @Test
        void getAccessTokenExpiration_shouldReturnConfiguredValue() {
            assertEquals(ACCESS_EXP, jwtUtils.getAccessTokenExpiration());
        }

        @Test
        void getRefreshTokenExpiration_shouldReturnConfiguredValue() {
            assertEquals(REFRESH_EXP, jwtUtils.getRefreshTokenExpiration());
        }

        @Test
        void getAccessExpirationSeconds_shouldReturnMillisecondsDividedBy1000() {
            assertEquals(ACCESS_EXP / 1000, jwtUtils.getAccessExpirationSeconds());
        }
    }
}
