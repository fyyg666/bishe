package com.library.system.util;

import com.library.system.base.BaseTest;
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
 * 该工具类是认证模块的核心，负责 Access/Refresh Token 的生成、解析与校验。
 * 任何回归（密钥派生、Claim 提取、过期判定）都会直接导致用户掉登录或权限错乱。
 * 此前仅在 AuthServiceTest 中以 Mock 形式出现，无对真实逻辑的覆盖。
 * </p>
 */
@DisplayName("JwtUtils 单元测试")
class JwtUtilsTest extends BaseTest {

    private static final String STRONG_SECRET_32 = "test-jwt-secret-key-for-unit-tests-at-least-32-characters";
    private static final String MID_SECRET_24 = "mid-length-secret-24by"; // 16~31 字节
    private static final String WEAK_SECRET_8 = "short8by"; // < 16 字节
    private static final String BLANK_SECRET = "   ";

    private JwtUtils jwtUtils;

    @BeforeEach
    void setUp() {
        jwtUtils = new JwtUtils();
        // 与 application-test.yml 保持一致
        ReflectionTestUtils.setField(jwtUtils, "secret", STRONG_SECRET_32);
        ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", 3_600_000L);
        ReflectionTestUtils.setField(jwtUtils, "refreshTokenExpiration", 7_200_000L);
    }

    // ==================== 配置校验 ====================

    @Nested
    @DisplayName("validateConfiguration 启动配置校验")
    class ConfigurationValidationTests {

        @Test
        void validateConfiguration_nullSecret_shouldThrow() {
            ReflectionTestUtils.setField(jwtUtils, "secret", null);
            IllegalStateException ex = assertThrows(IllegalStateException.class,
                    jwtUtils::validateConfiguration);
            assertTrue(ex.getMessage().contains("JWT secret"));
        }

        @Test
        void validateConfiguration_blankSecret_shouldThrow() {
            ReflectionTestUtils.setField(jwtUtils, "secret", BLANK_SECRET);
            assertThrows(IllegalStateException.class, jwtUtils::validateConfiguration);
        }

        @Test
        void validateConfiguration_shortSecret_shouldNotThrow_butWarn() {
            // 当前实现仅在密钥 < 32 字节时打 warn 日志，不抛异常
            ReflectionTestUtils.setField(jwtUtils, "secret", MID_SECRET_24);
            assertDoesNotThrow(jwtUtils::validateConfiguration);
        }

        @Test
        void validateConfiguration_strongSecret_shouldNotThrow() {
            jwtUtils.validateConfiguration();
        }
    }

    // ==================== 密钥派生（通过 generate/parse 间接验证）====================

    @Nested
    @DisplayName("密钥派生逻辑")
    class SigningKeyDerivationTests {

        @Test
        void signingKey_withStrongSecret_shouldRoundTripToken() {
            String token = jwtUtils.generateAccessToken(1L, "alice", "ADMIN");
            assertTrue(jwtUtils.validateToken(token));
            assertEquals("alice", jwtUtils.getUsernameFromToken(token));
        }

        @Test
        void signingKey_withMidLengthSecret_shouldUseSha256DerivationAndRoundTrip() {
            // 16~31 字节密钥走 SHA-256 派生分支，必须能正常签发与验证
            ReflectionTestUtils.setField(jwtUtils, "secret", MID_SECRET_24);
            String token = jwtUtils.generateAccessToken(99L, "mid", "LIBRARIAN");
            assertTrue(jwtUtils.validateToken(token));
            assertEquals(99L, jwtUtils.getUserIdFromToken(token));
        }

        @Test
        void signingKey_withTooShortSecret_shouldThrowOnSign() {
            // < 16 字节密钥应在 getSigningKey() 时直接抛出（防止弱密钥）
            ReflectionTestUtils.setField(jwtUtils, "secret", WEAK_SECRET_8);
            IllegalStateException ex = assertThrows(IllegalStateException.class,
                    () -> jwtUtils.generateAccessToken(1L, "weak", "READER"));
            assertTrue(ex.getMessage().contains("at least 16 bytes"));
        }

        @Test
        void signingKey_secretChangedAfterGeneration_shouldFailValidation() {
            // 不同密钥签发的 token 应无法通过校验（防止密钥泄露后旧 token 仍有效）
            String token = jwtUtils.generateAccessToken(1L, "alice", "ADMIN");
            ReflectionTestUtils.setField(jwtUtils, "secret", "another-strong-secret-key-for-test-1234567890");
            assertFalse(jwtUtils.validateToken(token));
        }
    }

    // ==================== Token 生成与 Claim 提取 ====================

    @Nested
    @DisplayName("Access Token 生成与解析")
    class AccessTokenTests {

        @Test
        void generateAccessToken_shouldContainAllExpectedClaims() {
            String token = jwtUtils.generateAccessToken(123L, "alice", "ADMIN");

            Claims claims = jwtUtils.parseToken(token);
            assertNotNull(claims);
            assertEquals("123", claims.getSubject());
            assertEquals("alice", claims.get("username"));
            assertEquals("ADMIN", claims.get("role"));
            assertEquals("ACCESS", claims.get("type"));
            assertNotNull(claims.getId());
            assertNotNull(claims.getIssuedAt());
            assertNotNull(claims.getExpiration());
        }

        @Test
        void getUserIdFromToken_shouldReturnLongId() {
            String token = jwtUtils.generateAccessToken(456L, "bob", "READER");
            assertEquals(456L, jwtUtils.getUserIdFromToken(token));
        }

        @Test
        void getUsernameFromToken_shouldReturnUsername() {
            String token = jwtUtils.generateAccessToken(1L, "charlie", "LIBRARIAN");
            assertEquals("charlie", jwtUtils.getUsernameFromToken(token));
        }

        @Test
        void getRoleFromToken_shouldReturnRole() {
            String token = jwtUtils.generateAccessToken(1L, "u", "VOLUNTEER");
            assertEquals("VOLUNTEER", jwtUtils.getRoleFromToken(token));
        }

        @Test
        void getTokenType_forAccessToken_shouldReturnAccess() {
            String token = jwtUtils.generateAccessToken(1L, "u", "R");
            assertEquals("ACCESS", jwtUtils.getTokenType(token));
        }

        @Test
        void getJtiFromToken_shouldReturnUniqueNonBlankId() {
            String token1 = jwtUtils.generateAccessToken(1L, "u", "R");
            String token2 = jwtUtils.generateAccessToken(1L, "u", "R");
            String jti1 = jwtUtils.getJtiFromToken(token1);
            String jti2 = jwtUtils.getJtiFromToken(token2);
            assertNotNull(jti1);
            assertNotEquals(jti1, jti2, "JTI 必须每次签发唯一");
        }

        @Test
        void getExpirationDateFromToken_shouldBeAfterNow() {
            String token = jwtUtils.generateAccessToken(1L, "u", "R");
            LocalDateTime exp = jwtUtils.getExpirationDateFromToken(token);
            assertTrue(exp.isAfter(LocalDateTime.now().plusMinutes(50)));
        }
    }

    @Nested
    @DisplayName("Refresh Token 生成与解析")
    class RefreshTokenTests {

        @Test
        void generateRefreshToken_shouldContainRefreshTypeClaim() {
            String token = jwtUtils.generateRefreshToken(1L, "alice");
            assertEquals("REFRESH", jwtUtils.getTokenType(token));
        }

        @Test
        void getRoleFromToken_refreshToken_shouldReturnNull() {
            // Refresh Token 不包含 role claim
            String token = jwtUtils.generateRefreshToken(1L, "alice");
            assertNull(jwtUtils.getRoleFromToken(token));
        }

        @Test
        void refreshExpirationLongerThanAccess_shouldHold() {
            assertTrue(jwtUtils.getRefreshTokenExpiration() > jwtUtils.getAccessTokenExpiration());
        }
    }

    // ==================== Token 校验 ====================

    @Nested
    @DisplayName("validateToken 校验逻辑")
    class ValidateTokenTests {

        @Test
        void validateToken_validToken_shouldReturnTrue() {
            String token = jwtUtils.generateAccessToken(1L, "u", "R");
            assertTrue(jwtUtils.validateToken(token));
        }

        @Test
        void validateToken_null_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken(null));
        }

        @Test
        void validateToken_emptyString_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken(""));
        }

        @Test
        void validateToken_garbageString_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken("not.a.jwt"));
        }

        @Test
        void validateToken_expiredToken_shouldReturnFalse() {
            ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", -1000L);
            String expired = jwtUtils.generateAccessToken(1L, "u", "R");
            assertFalse(jwtUtils.validateToken(expired));
        }
    }

    // ==================== parseToken 异常处理 ====================

    @Nested
    @DisplayName("parseToken / 提取方法异常路径")
    class ParseTokenErrorTests {

        @Test
        void parseToken_invalidToken_shouldReturnNullNotThrow() {
            assertNull(jwtUtils.parseToken("invalid.token.value"));
        }

        @Test
        void parseToken_null_shouldReturnNullNotThrow() {
            assertNull(jwtUtils.parseToken(null));
        }

        @Test
        void getUserIdFromToken_invalidToken_shouldThrowIllegalArg() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUserIdFromToken("invalid"));
        }

        @Test
        void getUsernameFromToken_invalidToken_shouldThrowIllegalArg() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUsernameFromToken("invalid"));
        }

        @Test
        void getTokenType_invalidToken_shouldThrowIllegalArg() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getTokenType("invalid"));
        }

        @Test
        void getJtiFromToken_invalidToken_shouldThrowIllegalArg() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getJtiFromToken("invalid"));
        }

        @Test
        void getExpirationDateFromToken_invalidToken_shouldThrowIllegalArg() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getExpirationDateFromToken("invalid"));
        }
    }

    // ==================== 配置访问器 ====================

    @Nested
    @DisplayName("过期时间访问器")
    class ExpirationAccessorTests {

        @Test
        void getAccessTokenExpiration_shouldReturnConfiguredValue() {
            assertEquals(3_600_000L, jwtUtils.getAccessTokenExpiration());
        }

        @Test
        void getRefreshTokenExpiration_shouldReturnConfiguredValue() {
            assertEquals(7_200_000L, jwtUtils.getRefreshTokenExpiration());
        }

        @Test
        void getAccessExpirationSeconds_shouldConvertMillisToSeconds() {
            assertEquals(3_600L, jwtUtils.getAccessExpirationSeconds());
        }
    }
}
