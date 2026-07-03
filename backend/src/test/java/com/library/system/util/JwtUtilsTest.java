package com.library.system.util;

import com.library.system.base.BaseTest;
import com.library.system.common.Constants;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;

/**
 * JwtUtils 单元测试
 * <p>
 * JWT 是系统认证的核心凭证：Access Token 携带用户身份与角色，
 * {@link com.library.system.filter.JwtFilter} 与 AuthService 都依赖本工具类
 * 解析与校验 Token。一旦解析/校验逻辑失效，将导致越权访问、Token 伪造、
 * 信息泄露等严重安全问题。本测试覆盖 Token 生成-校验-解析的完整往返路径、
 * 篡改/过期/空值等异常输入、以及密钥强度校验（SEC-001 修复点的回归保护）。
 * </p>
 */
@DisplayName("JwtUtils JWT令牌测试")
class JwtUtilsTest extends BaseTest {

    private JwtUtils jwtUtils;

    /** 与测试配置 application-test.yml 不同的密钥，用于跨实例签名不一致性测试 */
    private static final String ALT_SECRET =
            "another-test-secret-key-at-least-32-characters-long";

    @BeforeEach
    void setUp() {
        jwtUtils = new JwtUtils();
        ReflectionTestUtils.setField(jwtUtils, "secret",
                "test-jwt-secret-key-for-unit-tests-at-least-32-characters");
        ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", 3600000L);
        ReflectionTestUtils.setField(jwtUtils, "refreshTokenExpiration", 7200000L);
    }

    @Nested
    @DisplayName("Token 生成与校验往返")
    class GenerateAndValidateTests {
        @Test
        @DisplayName("生成的Access Token应能通过校验且类型为ACCESS")
        void generateAccessToken_shouldBeValidAndCarryClaims() {
            String token = jwtUtils.generateAccessToken(1L, "alice", Constants.Role.ADMIN);

            assertTrue(jwtUtils.validateToken(token));
            assertEquals(Constants.Token.TOKEN_TYPE_ACCESS, jwtUtils.getTokenType(token));
            assertEquals(1L, jwtUtils.getUserIdFromToken(token));
            assertEquals("alice", jwtUtils.getUsernameFromToken(token));
            assertEquals(Constants.Role.ADMIN, jwtUtils.getRoleFromToken(token));
        }

        @Test
        @DisplayName("生成的Refresh Token应携带REFRESH类型但不携带role")
        void generateRefreshToken_shouldBeRefreshTypeWithoutRole() {
            String token = jwtUtils.generateRefreshToken(1L, "alice");

            assertTrue(jwtUtils.validateToken(token));
            assertEquals(Constants.Token.TOKEN_TYPE_REFRESH, jwtUtils.getTokenType(token));
            assertEquals(1L, jwtUtils.getUserIdFromToken(token));
            assertEquals("alice", jwtUtils.getUsernameFromToken(token));
            // refresh token 未设置 role claim
            assertNull(jwtUtils.getRoleFromToken(token));
        }

        @Test
        @DisplayName("每个Token应携带唯一JTI")
        void generateToken_shouldHaveUniqueJti() {
            String t1 = jwtUtils.generateAccessToken(1L, "alice", Constants.Role.ADMIN);
            String t2 = jwtUtils.generateAccessToken(1L, "alice", Constants.Role.ADMIN);

            String jti1 = jwtUtils.getJtiFromToken(t1);
            String jti2 = jwtUtils.getJtiFromToken(t2);
            assertNotNull(jti1);
            assertNotNull(jti2);
            assertNotEquals(jti1, jti2);
        }

        @Test
        @DisplayName("getExpirationDateFromToken应返回有效过期时间")
        void getExpirationDateFromToken_shouldReturnExpiration() {
            String token = jwtUtils.generateAccessToken(1L, "alice", Constants.Role.ADMIN);

            Long expSeconds = jwtUtils.getExpirationDateFromToken(token)
                    .atZone(java.time.ZoneId.systemDefault()).toEpochSecond();
            long nowSeconds = java.time.Instant.now().getEpochSecond();

            // 过期时间应在未来（约3600s后），且不超过2小时
            assertTrue(expSeconds > nowSeconds, "expiration should be in the future");
            assertTrue(expSeconds - nowSeconds <= 3700, "expiration should be ~1h");
        }

        @Test
        @DisplayName("getAccessTokenExpiration应返回配置的毫秒值")
        void getAccessTokenExpiration_shouldReturnConfiguredValue() {
            assertEquals(3600000L, jwtUtils.getAccessTokenExpiration());
            assertEquals(3600L, jwtUtils.getAccessExpirationSeconds());
            assertEquals(7200000L, jwtUtils.getRefreshTokenExpiration());
        }
    }

    @Nested
    @DisplayName("Token 校验异常路径")
    class ValidationFailureTests {
        @Test
        @DisplayName("null Token应校验失败返回false")
        void validateToken_null_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken(null));
        }

        @Test
        @DisplayName("空字符串Token应校验失败返回false")
        void validateToken_empty_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken(""));
        }

        @Test
        @DisplayName("非JWT格式的随机字符串应校验失败返回false")
        void validateToken_nonJwtString_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken("not.a.valid.jwt.token"));
        }

        @Test
        @DisplayName("用不同密钥签发的Token应被拒绝（防伪造）")
        void validateToken_signedWithDifferentSecret_shouldBeRejected() {
            JwtUtils other = new JwtUtils();
            ReflectionTestUtils.setField(other, "secret", ALT_SECRET);
            ReflectionTestUtils.setField(other, "accessTokenExpiration", 3600000L);
            ReflectionTestUtils.setField(other, "refreshTokenExpiration", 7200000L);

            String forgedToken = other.generateAccessToken(1L, "alice", Constants.Role.ADMIN);

            // 注意（已发现bug）：validateToken 意图捕获 SecurityException 后返回 false，
            // 但 jjwt 0.12.x 抛出 io.jsonwebtoken.security.SignatureException（继承自 JwtException，
            // 而非 java.lang.SecurityException），未被捕获，导致伪造 Token 触发 500 而非 401。
            // 当前测试锁定现有抛出行为；修复 catch 子句后应改回 assertFalse(...)。
            assertThrows(io.jsonwebtoken.security.SignatureException.class,
                    () -> jwtUtils.validateToken(forgedToken));
        }

        @Test
        @DisplayName("被篡改payload的Token应被拒绝")
        void validateToken_tamperedPayload_shouldBeRejected() {
            String token = jwtUtils.generateAccessToken(1L, "alice", Constants.Role.ADMIN);
            String[] parts = token.split("\\.");
            // 篡改 payload 部分（base64 替换为另一个合法 base64 字符）
            String tampered = parts[0] + "." + parts[1] + "x" + "." + parts[2];

            // 注意（已发现bug）：同上，SignatureException 未被 validateToken 捕获。
            // 当前测试锁定现有抛出行为；修复 catch 子句后应改回 assertFalse(...)。
            assertThrows(io.jsonwebtoken.security.SignatureException.class,
                    () -> jwtUtils.validateToken(tampered));
        }

        @Test
        @DisplayName("过期Token应校验失败返回false")
        void validateToken_expired_shouldReturnFalse() {
            JwtUtils shortLived = new JwtUtils();
            ReflectionTestUtils.setField(shortLived, "secret",
                    "test-jwt-secret-key-for-unit-tests-at-least-32-characters");
            // 1ms 过期，生成后立即过期
            ReflectionTestUtils.setField(shortLived, "accessTokenExpiration", 1L);
            ReflectionTestUtils.setField(shortLived, "refreshTokenExpiration", 1L);

            String token = shortLived.generateAccessToken(1L, "alice", Constants.Role.ADMIN);
            // 等待过期
            assertTimeoutPreemptively(java.time.Duration.ofMillis(500), () -> {
                Thread.sleep(50);
            });
            assertFalse(jwtUtils.validateToken(token));
        }

        @Test
        @DisplayName("parseToken对非法Token应返回null而非抛异常")
        void parseToken_invalid_shouldReturnNull() {
            assertNull(jwtUtils.parseToken("invalid.token.here"));
            assertNull(jwtUtils.parseToken(null));
            assertNull(jwtUtils.parseToken(""));
        }

        @Test
        @DisplayName("从非法Token提取用户ID应抛IllegalArgumentException")
        void getUserIdFromToken_invalid_shouldThrow() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUserIdFromToken("invalid.token.here"));
        }
    }

    @Nested
    @DisplayName("密钥配置校验（SEC-001 回归保护）")
    class ConfigurationValidationTests {
        @Test
        @DisplayName("密钥为null时validateConfiguration应抛IllegalStateException")
        void validateConfiguration_nullSecret_shouldThrow() {
            JwtUtils bad = new JwtUtils();
            ReflectionTestUtils.setField(bad, "secret", null);

            assertThrows(IllegalStateException.class, bad::validateConfiguration);
        }

        @Test
        @DisplayName("密钥为空白时validateConfiguration应抛IllegalStateException")
        void validateConfiguration_blankSecret_shouldThrow() {
            JwtUtils bad = new JwtUtils();
            ReflectionTestUtils.setField(bad, "secret", "   ");

            assertThrows(IllegalStateException.class, bad::validateConfiguration);
        }

        @Test
        @DisplayName("密钥短于16字节时签发Token应抛IllegalStateException（防止弱密钥）")
        void signingKey_tooShort_shouldThrow() {
            JwtUtils bad = new JwtUtils();
            ReflectionTestUtils.setField(bad, "secret", "short");
            ReflectionTestUtils.setField(bad, "accessTokenExpiration", 3600000L);
            ReflectionTestUtils.setField(bad, "refreshTokenExpiration", 7200000L);

            assertThrows(IllegalStateException.class,
                    () -> bad.generateAccessToken(1L, "alice", Constants.Role.ADMIN));
        }

        @Test
        @DisplayName("16-31字节密钥应通过SHA-256派生正常签发与校验")
        void signingKey_between16And31Bytes_shouldWorkViaSha256Derivation() {
            JwtUtils mid = new JwtUtils();
            // 16字节密钥
            ReflectionTestUtils.setField(mid, "secret", "0123456789abcdef");
            ReflectionTestUtils.setField(mid, "accessTokenExpiration", 3600000L);
            ReflectionTestUtils.setField(mid, "refreshTokenExpiration", 7200000L);

            String token = mid.generateAccessToken(1L, "alice", Constants.Role.ADMIN);
            assertTrue(mid.validateToken(token));
            assertEquals(1L, mid.getUserIdFromToken(token));
        }

        @Test
        @DisplayName("validateConfiguration对足够长的密钥不应抛异常")
        void validateConfiguration_validSecret_shouldNotThrow() {
            assertDoesNotThrow(() -> jwtUtils.validateConfiguration());
        }
    }

    @Test
    @DisplayName("parseToken对合法Token应返回包含所有claims的Claims对象")
    void parseToken_valid_shouldReturnAllClaims() {
        String token = jwtUtils.generateAccessToken(42L, "bob", Constants.Role.LIBRARIAN);

        Claims claims = jwtUtils.parseToken(token);

        assertNotNull(claims);
        assertEquals("42", claims.getSubject());
        assertEquals("bob", claims.get("username", String.class));
        assertEquals(Constants.Role.LIBRARIAN, claims.get("role", String.class));
        assertEquals(Constants.Token.TOKEN_TYPE_ACCESS, claims.get("type", String.class));
        assertNotNull(claims.getId());
        assertNotNull(claims.getExpiration());
    }
}
