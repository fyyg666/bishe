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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JWT 工具单元测试
 *
 * 覆盖风险：JwtUtils 是 AuthService、JwtFilter、TokenBlacklist 等下游模块依赖的鉴权基础组件，
 * 负责签发/校验所有访问令牌。其密钥派生（短密钥 SHA-256 派生）、过期判定、异常分支此前完全无覆盖，
 * 任何回归都可能导致令牌被误判有效（越权）或令牌签发失败（全站登录不可用）。
 */
@DisplayName("JwtUtils 单元测试")
class JwtUtilsTest extends BaseTest {

    private JwtUtils jwtUtils;

    // 32+ 字节密钥（走 hmacShaKeyFor 路径）
    private static final String STRONG_SECRET = "this-is-a-strong-secret-key-for-tests-32+";
    // 16 字节密钥（走 SHA-256 派生路径）
    private static final String SHORT_SECRET = "0123456789abcdef";
    // 不足16字节密钥
    private static final String TOO_SHORT_SECRET = "tiny";

    @BeforeEach
    void setUp() {
        jwtUtils = new JwtUtils();
        ReflectionTestUtils.setField(jwtUtils, "secret", STRONG_SECRET);
        ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", 7200000L);
        ReflectionTestUtils.setField(jwtUtils, "refreshTokenExpiration", 604800000L);
    }

    @Nested
    @DisplayName("配置校验")
    class ValidateConfigurationTests {

        @Test
        @DisplayName("密钥为 null - 启动应失败")
        void validateConfiguration_nullSecret_shouldThrow() {
            JwtUtils utils = new JwtUtils();
            ReflectionTestUtils.setField(utils, "secret", null);
            assertThrows(IllegalStateException.class, utils::validateConfiguration);
        }

        @Test
        @DisplayName("密钥为空白 - 启动应失败")
        void validateConfiguration_blankSecret_shouldThrow() {
            JwtUtils utils = new JwtUtils();
            ReflectionTestUtils.setField(utils, "secret", "   ");
            assertThrows(IllegalStateException.class, utils::validateConfiguration);
        }

        @Test
        @DisplayName("密钥已配置且长度充足 - 启动通过")
        void validateConfiguration_validSecret_shouldNotThrow() {
            jwtUtils.validateConfiguration();
        }
    }

    @Nested
    @DisplayName("Token 生成与解析")
    class GenerateAndParseTests {

        @Test
        @DisplayName("Access Token - 应能解析回正确的 claims")
        void generateAccessToken_shouldRoundTripClaims() {
            String token = jwtUtils.generateAccessToken(123L, "alice", Constants.Role.ADMIN);

            Claims claims = jwtUtils.parseToken(token);
            assertNotNull(claims);
            assertEquals("123", claims.getSubject());
            assertEquals("alice", claims.get("username", String.class));
            assertEquals(Constants.Role.ADMIN, claims.get("role", String.class));
            assertEquals(Constants.Token.TOKEN_TYPE_ACCESS, claims.get("type", String.class));
            assertNotNull(claims.getId());
        }

        @Test
        @DisplayName("Refresh Token - 类型应为 REFRESH 且不含 role claim")
        void generateRefreshToken_shouldHaveRefreshTypeAndNoRole() {
            String token = jwtUtils.generateRefreshToken(456L, "bob");

            Claims claims = jwtUtils.parseToken(token);
            assertNotNull(claims);
            assertEquals("456", claims.getSubject());
            assertEquals("bob", claims.get("username", String.class));
            assertEquals(Constants.Token.TOKEN_TYPE_REFRESH, claims.get("type", String.class));
            // Refresh Token 不应携带 role
            assertNull(claims.get("role"));
        }

        @Test
        @DisplayName("两次签发 - jti 应不同")
        void generateAccessToken_twice_shouldProduceDifferentJti() {
            String t1 = jwtUtils.generateAccessToken(1L, "u", "READER");
            String t2 = jwtUtils.generateAccessToken(1L, "u", "READER");
            assertNotEquals(jwtUtils.getJtiFromToken(t1), jwtUtils.getJtiFromToken(t2));
        }

        @Test
        @DisplayName("短密钥(16字节) - 通过 SHA-256 派生后签发的 Token 应可被同一密钥解析")
        void generateAccessToken_shortSecret_shouldDeriveKeyAndRoundTrip() {
            JwtUtils utils = new JwtUtils();
            ReflectionTestUtils.setField(utils, "secret", SHORT_SECRET);
            ReflectionTestUtils.setField(utils, "accessTokenExpiration", 3600000L);
            ReflectionTestUtils.setField(utils, "refreshTokenExpiration", 7200000L);

            String token = utils.generateAccessToken(7L, "carol", Constants.Role.LIBRARIAN);
            assertEquals(7L, utils.getUserIdFromToken(token));
            assertEquals("carol", utils.getUsernameFromToken(token));
            assertEquals(Constants.Role.LIBRARIAN, utils.getRoleFromToken(token));
        }

        @Test
        @DisplayName("密钥不足16字节 - 签发应抛出 IllegalStateException")
        void generateAccessToken_secretTooShort_shouldThrow() {
            JwtUtils utils = new JwtUtils();
            ReflectionTestUtils.setField(utils, "secret", TOO_SHORT_SECRET);
            ReflectionTestUtils.setField(utils, "accessTokenExpiration", 3600000L);
            ReflectionTestUtils.setField(utils, "refreshTokenExpiration", 7200000L);

            assertThrows(IllegalStateException.class,
                    () -> utils.generateAccessToken(1L, "u", "READER"));
        }
    }

    @Nested
    @DisplayName("Token 校验")
    class ValidateTokenTests {

        @Test
        @DisplayName("有效 Token - 返回 true")
        void validateToken_valid_shouldReturnTrue() {
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            assertTrue(jwtUtils.validateToken(token));
        }

        @Test
        @DisplayName("已过期 Token - 返回 false（使用负过期时间确定性地构造）")
        void validateToken_expired_shouldReturnFalse() {
            ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", -10_000L);
            String expired = jwtUtils.generateAccessToken(1L, "u", "READER");
            assertFalse(jwtUtils.validateToken(expired));
        }

        @Test
        @DisplayName("篡改的 Token - 不应被校验为有效")
        void validateToken_tampered_shouldNotBeAcceptedAsValid() {
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            String tampered = token.substring(0, token.length() - 4) + "AAAA";
            // 被篡改的令牌绝不能被校验为有效；返回 false 或抛异常均视为拒绝
            // （JJWT 在签名不匹配时可能抛 SignatureException，此处不依赖具体异常类型）
            boolean accepted;
            try {
                accepted = jwtUtils.validateToken(tampered);
            } catch (RuntimeException e) {
                accepted = false;
            }
            assertFalse(accepted);
        }

        @Test
        @DisplayName("格式错误的 Token - 返回 false")
        void validateToken_malformed_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken("not.a.valid.jwt"));
        }

        @Test
        @DisplayName("null/空 Token - 返回 false")
        void validateToken_nullOrEmpty_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken(null));
            assertFalse(jwtUtils.validateToken(""));
        }
    }

    @Nested
    @DisplayName("Claim 提取")
    class ClaimExtractionTests {

        @Test
        @DisplayName("过期时间 - 应晚于签发时刻")
        void getExpirationDateFromToken_shouldReturnFutureDate() {
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            LocalDateTime now = LocalDateTime.now();

            LocalDateTime exp = jwtUtils.getExpirationDateFromToken(token);
            assertNotNull(exp);
            assertTrue(exp.isAfter(now.minusSeconds(5)));
        }

        @Test
        @DisplayName("无效 Token 提取用户ID - 应抛出 IllegalArgumentException")
        void getUserIdFromToken_invalid_shouldThrow() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUserIdFromToken("invalid"));
        }

        @Test
        @DisplayName("无效 Token 解析 - 返回 null")
        void parseToken_invalid_shouldReturnNull() {
            assertNull(jwtUtils.parseToken(null));
            assertNull(jwtUtils.parseToken("garbage"));
        }
    }

    @Nested
    @DisplayName("过期时间配置读取")
    class ExpirationAccessorTests {

        @Test
        @DisplayName("getAccessTokenExpiration 返回配置的毫秒值")
        void getAccessTokenExpiration_shouldReturnConfiguredMillis() {
            assertEquals(7200000L, jwtUtils.getAccessTokenExpiration());
        }

        @Test
        @DisplayName("getAccessExpirationSeconds 返回秒值")
        void getAccessExpirationSeconds_shouldReturnSeconds() {
            assertEquals(7200L, jwtUtils.getAccessExpirationSeconds());
        }

        @Test
        @DisplayName("getRefreshTokenExpiration 返回配置的毫秒值")
        void getRefreshTokenExpiration_shouldReturnConfiguredMillis() {
            assertEquals(604800000L, jwtUtils.getRefreshTokenExpiration());
        }
    }
}
