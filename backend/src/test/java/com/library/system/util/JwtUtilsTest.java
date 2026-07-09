package com.library.system.util;

import com.library.system.base.BaseTest;
import com.library.system.common.Constants;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JwtUtils 单元测试
 * <p>
 * 该类承载 Access/Refresh 双 Token 生成、签名密钥派生与解析校验，是认证体系的核心。
 * 生产代码含 SEC-001 / CRITICAL-FIX 等 Bug 修复（移除硬编码密钥、SHA-256 密钥派生），
 * 属"修改了生产代码而未同步更新测试"的缺口。回归风险：密钥校验或派生回归会直接破坏鉴权。
 * </p>
 */
@DisplayName("JwtUtils 双Token工具测试")
class JwtUtilsTest extends BaseTest {

    private static final String STRONG_SECRET =
            "test-jwt-secret-key-for-unit-tests-at-least-32-characters";

    private JwtUtils jwtUtils;

    private JwtUtils newJwtUtils(String secret, long accessExp, long refreshExp) {
        JwtUtils j = new JwtUtils();
        ReflectionTestUtils.setField(j, "secret", secret);
        ReflectionTestUtils.setField(j, "accessTokenExpiration", accessExp);
        ReflectionTestUtils.setField(j, "refreshTokenExpiration", refreshExp);
        return j;
    }

    @BeforeEach
    void setUp() {
        jwtUtils = newJwtUtils(STRONG_SECRET, 3600000L, 7200000L);
        jwtUtils.validateConfiguration();
    }

    @Nested
    @DisplayName("启动配置校验 validateConfiguration (SEC-001 回归守护)")
    class ConfigurationValidationTests {
        @Test
        void validateConfiguration_blankSecret_shouldThrow() {
            JwtUtils j = newJwtUtils("   ", 3600000L, 7200000L);
            assertThrows(IllegalStateException.class, j::validateConfiguration);
        }

        @Test
        void validateConfiguration_nullSecret_shouldThrow() {
            JwtUtils j = newJwtUtils(null, 3600000L, 7200000L);
            assertThrows(IllegalStateException.class, j::validateConfiguration);
        }

        @Test
        void validateConfiguration_strongSecret_shouldPass() {
            JwtUtils j = newJwtUtils(STRONG_SECRET, 3600000L, 7200000L);
            assertDoesNotThrow(j::validateConfiguration);
        }
    }

    @Nested
    @DisplayName("Access Token 生成与解析往返")
    class AccessTokenRoundTripTests {
        @Test
        void generateAndParseAccessToken_shouldRoundTripClaims() {
            String token = jwtUtils.generateAccessToken(42L, "alice", Constants.Role.ADMIN);

            assertNotNull(token);
            assertTrue(jwtUtils.validateToken(token));

            Claims claims = jwtUtils.parseToken(token);
            assertNotNull(claims);
            assertEquals("42", claims.getSubject());
            assertEquals("alice", claims.get("username", String.class));
            assertEquals(Constants.Role.ADMIN, claims.get("role", String.class));
            assertEquals(Constants.Token.TOKEN_TYPE_ACCESS, claims.get("type", String.class));

            // 便捷读取方法
            assertEquals(42L, jwtUtils.getUserIdFromToken(token));
            assertEquals("alice", jwtUtils.getUsernameFromToken(token));
            assertEquals(Constants.Role.ADMIN, jwtUtils.getRoleFromToken(token));
            assertEquals(Constants.Token.TOKEN_TYPE_ACCESS, jwtUtils.getTokenType(token));
            assertNotNull(jwtUtils.getJtiFromToken(token));
            assertNotNull(jwtUtils.getExpirationDateFromToken(token));
        }
    }

    @Nested
    @DisplayName("Refresh Token 生成")
    class RefreshTokenTests {
        @Test
        void generateRefreshToken_shouldCarryRefreshTypeAndNoRole() {
            String token = jwtUtils.generateRefreshToken(7L, "bob");
            assertTrue(jwtUtils.validateToken(token));
            assertEquals(Constants.Token.TOKEN_TYPE_REFRESH, jwtUtils.getTokenType(token));
            assertEquals(7L, jwtUtils.getUserIdFromToken(token));
            assertEquals("bob", jwtUtils.getUsernameFromToken(token));
            // Refresh Token 不携带 role claim
            assertNull(jwtUtils.parseToken(token).get("role", String.class));
        }
    }

    @Nested
    @DisplayName("Token 校验 validateToken")
    class ValidateTokenTests {
        @Test
        void validateToken_valid_shouldReturnTrue() {
            String token = jwtUtils.generateAccessToken(1L, "u", Constants.Role.READER);
            assertTrue(jwtUtils.validateToken(token));
        }

        @Test
        void validateToken_tampered_shouldReturnFalse() {
            String token = jwtUtils.generateAccessToken(1L, "u", Constants.Role.READER);
            String tampered = token.substring(0, token.length() - 4) + "AAAA";
            assertFalse(jwtUtils.validateToken(tampered));
        }

        @Test
        void validateToken_nullOrEmpty_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken(null));
            assertFalse(jwtUtils.validateToken(""));
            assertFalse(jwtUtils.validateToken("not.a.jwt"));
        }

        @Test
        void validateToken_expired_shouldReturnFalse() {
            // 负过期时间生成已过期的 Token，覆盖 ExpiredJwtException 分支
            JwtUtils expired = newJwtUtils(STRONG_SECRET, -1000L, -1000L);
            String token = expired.generateAccessToken(1L, "u", Constants.Role.READER);
            assertFalse(jwtUtils.validateToken(token));
        }
    }

    @Nested
    @DisplayName("解析失败处理 parseToken")
    class ParseFailureTests {
        @Test
        void parseToken_invalid_shouldReturnNull() {
            assertNull(jwtUtils.parseToken("garbage"));
        }

        @Test
        void getUserIdFromToken_invalid_shouldThrowIllegalArgument() {
            assertThrows(IllegalArgumentException.class, () -> jwtUtils.getUserIdFromToken("garbage"));
        }
    }

    @Nested
    @DisplayName("密钥派生 getSigningKey (CRITICAL-FIX 回归守护)")
    class KeyDerivationTests {
        @Test
        void shortKeyBetween16And31Bytes_shouldDeriveViaSha256AndStillRoundTrip() {
            // 20 字节密钥：走 SHA-256 派生分支，生成与解析须一致
            JwtUtils j = newJwtUtils("0123456789abcdefghij", 3600000L, 7200000L);
            String token = j.generateAccessToken(9L, "carol", Constants.Role.LIBRARIAN);
            assertTrue(j.validateToken(token));
            assertEquals(9L, j.getUserIdFromToken(token));
        }

        @Test
        void keyShorterThan16Bytes_shouldThrowOnGenerate() {
            JwtUtils j = newJwtUtils("shortkey123", 3600000L, 7200000L); // 11 字节
            assertThrows(IllegalStateException.class,
                    () -> j.generateAccessToken(1L, "u", Constants.Role.READER));
        }
    }

    @Nested
    @DisplayName("过期时间访问器")
    class ExpirationAccessorTests {
        @Test
        void expirationAccessors_shouldReflectConfiguredValues() {
            assertEquals(3600000L, jwtUtils.getAccessTokenExpiration());
            assertEquals(7200000L, jwtUtils.getRefreshTokenExpiration());
            assertEquals(3600L, jwtUtils.getAccessExpirationSeconds());
        }
    }
}
