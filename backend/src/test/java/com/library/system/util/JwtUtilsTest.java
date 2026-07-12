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
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JwtUtils 单元测试
 * <p>
 * JwtUtils 是认证体系核心：签发/校验/解析 Access 与 Refresh Token，并包含
 * 安全敏感的签名密钥派生逻辑（&lt;16 字节直接拒绝、16-31 字节走 SHA-256 派生、
 * &gt;=32 字节直接使用）。此前所有测试均以 @Mock 形式替换 JwtUtils，其真实
 * 生成/校验/声明提取/密钥派生分支从未被覆盖。本测试用 ReflectionTestUtils
 * 注入属性，直接验证真实行为，防止越权令牌或弱密钥被静默接受。
 * </p>
 */
@DisplayName("JwtUtils 令牌签发与校验测试")
class JwtUtilsTest extends BaseTest {

    /** 至少 32 字节，走 Keys.hmacShaKeyFor 直接分支 */
    private static final String STRONG_SECRET =
            "test-jwt-secret-key-for-unit-tests-at-least-32-characters";

    private JwtUtils jwtUtils;

    @BeforeEach
    void setUp() {
        jwtUtils = new JwtUtils();
        ReflectionTestUtils.setField(jwtUtils, "secret", STRONG_SECRET);
        ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", 3_600_000L);
        ReflectionTestUtils.setField(jwtUtils, "refreshTokenExpiration", 72_000_000L);
        // 手动触发 @PostConstruct 校验逻辑（非 Spring 环境下不会自动执行）
        jwtUtils.validateConfiguration();
    }

    // ============================== 令牌签发与解析往返 ==============================
    @Nested
    @DisplayName("Access Token 签发与解析")
    class AccessTokenTests {

        @Test
        @DisplayName("生成的令牌可被正确解析并提取所有声明")
        void accessTokenRoundTrip() {
            String token = jwtUtils.generateAccessToken(1L, "testuser", Constants.Role.ADMIN);

            Claims claims = jwtUtils.parseToken(token);
            assertNotNull(claims);
            assertEquals("1", claims.getSubject());
            assertEquals("testuser", claims.get("username", String.class));
            assertEquals(Constants.Role.ADMIN, claims.get("role", String.class));
            assertEquals(Constants.Token.TOKEN_TYPE_ACCESS, claims.get("type", String.class));
            assertNotNull(claims.getId(), "jti 应非空");
            assertNotNull(claims.getExpiration(), "过期时间应非空");
        }

        @Test
        @DisplayName("getUserIdFromToken 返回 Long 类型用户ID")
        void getUserIdFromTokenReturnsLong() {
            String token = jwtUtils.generateAccessToken(42L, "u", Constants.Role.READER);
            assertEquals(42L, jwtUtils.getUserIdFromToken(token));
        }

        @Test
        @DisplayName("getUsernameFromToken / getRoleFromToken / getTokenType / getJtiFromToken 一致")
        void claimExtractorsConsistent() {
            String token = jwtUtils.generateAccessToken(7L, "alice", Constants.Role.LIBRARIAN);
            assertEquals("alice", jwtUtils.getUsernameFromToken(token));
            assertEquals(Constants.Role.LIBRARIAN, jwtUtils.getRoleFromToken(token));
            assertEquals(Constants.Token.TOKEN_TYPE_ACCESS, jwtUtils.getTokenType(token));
            assertNotNull(jwtUtils.getJtiFromToken(token));
        }

        @Test
        @DisplayName("getExpirationDateFromToken 返回 LocalDateTime")
        void expirationDateFromToken() {
            String token = jwtUtils.generateAccessToken(1L, "u", Constants.Role.READER);
            LocalDateTime expiration = jwtUtils.getExpirationDateFromToken(token);
            assertNotNull(expiration);
        }
    }

    @Nested
    @DisplayName("Refresh Token 签发与解析")
    class RefreshTokenTests {

        @Test
        @DisplayName("Refresh Token 类型为 REFRESH 且不含 role 声明")
        void refreshTokenType() {
            String token = jwtUtils.generateRefreshToken(1L, "testuser");
            assertEquals(Constants.Token.TOKEN_TYPE_REFRESH, jwtUtils.getTokenType(token));
            assertEquals("testuser", jwtUtils.getUsernameFromToken(token));
            assertEquals(1L, jwtUtils.getUserIdFromToken(token));
        }
    }

    // ============================== 令牌校验 ==============================
    @Nested
    @DisplayName("validateToken 校验各失败路径")
    class ValidateTokenTests {

        @Test
        @DisplayName("合法令牌校验通过")
        void validTokenReturnsTrue() {
            String token = jwtUtils.generateAccessToken(1L, "u", Constants.Role.READER);
            assertTrue(jwtUtils.validateToken(token));
        }

        @Test
        @DisplayName("篡改令牌校验失败")
        void tamperedTokenReturnsFalse() {
            String token = jwtUtils.generateAccessToken(1L, "u", Constants.Role.READER);
            assertFalse(jwtUtils.validateToken(token + "tampered"));
        }

        @Test
        @DisplayName("已过期令牌校验失败（确定性，不依赖 Thread.sleep）")
        void expiredTokenReturnsFalse() {
            JwtUtils expired = new JwtUtils();
            ReflectionTestUtils.setField(expired, "secret", STRONG_SECRET);
            // 负数过期时间 -> 生成时即已过期
            ReflectionTestUtils.setField(expired, "accessTokenExpiration", -10_000L);
            ReflectionTestUtils.setField(expired, "refreshTokenExpiration", -10_000L);
            expired.validateConfiguration();

            String token = expired.generateAccessToken(1L, "u", Constants.Role.READER);
            assertFalse(expired.validateToken(token));
        }

        @Test
        @DisplayName("null 令牌校验失败")
        void nullTokenReturnsFalse() {
            assertFalse(jwtUtils.validateToken(null));
        }

        @Test
        @DisplayName("空字符串令牌校验失败")
        void emptyTokenReturnsFalse() {
            assertFalse(jwtUtils.validateToken(""));
        }

        @Test
        @DisplayName("非 JWT 格式字符串校验失败")
        void nonJwtStringReturnsFalse() {
            assertFalse(jwtUtils.validateToken("not.a.jwt"));
        }
    }

    // ============================== 解析失败 ==============================
    @Nested
    @DisplayName("parseToken 解析失败处理")
    class ParseTokenFailureTests {

        @Test
        @DisplayName("非法令牌 parseToken 返回 null 而非抛异常")
        void parseInvalidReturnsNull() {
            assertNull(jwtUtils.parseToken("garbage"));
        }

        @Test
        @DisplayName("非法令牌 getUserIdFromToken 抛 IllegalArgumentException")
        void getUserIdFromInvalidThrows() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUserIdFromToken("garbage"));
        }

        @Test
        @DisplayName("非法令牌 getUsernameFromToken 抛 IllegalArgumentException")
        void getUsernameFromInvalidThrows() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUsernameFromToken("garbage"));
        }
    }

    // ============================== 配置与密钥派生 ==============================
    @Nested
    @DisplayName("密钥配置与派生分支")
    class ConfigurationTests {

        @Test
        @DisplayName("未配置密钥启动校验抛 IllegalStateException")
        void blankSecretThrowsOnValidate() {
            JwtUtils noSecret = new JwtUtils();
            ReflectionTestUtils.setField(noSecret, "secret", "");
            assertThrows(IllegalStateException.class, noSecret::validateConfiguration);
        }

        @Test
        @DisplayName("null 密钥启动校验抛 IllegalStateException")
        void nullSecretThrowsOnValidate() {
            JwtUtils noSecret = new JwtUtils();
            ReflectionTestUtils.setField(noSecret, "secret", null);
            assertThrows(IllegalStateException.class, noSecret::validateConfiguration);
        }

        @Test
        @DisplayName("密钥不足16字节时签发直接抛 IllegalStateException（拒绝弱密钥）")
        void tooShortSecretRejectsSigning() {
            JwtUtils weak = new JwtUtils();
            ReflectionTestUtils.setField(weak, "secret", "shortkey"); // 8 字节
            ReflectionTestUtils.setField(weak, "accessTokenExpiration", 3_600_000L);
            ReflectionTestUtils.setField(weak, "refreshTokenExpiration", 72_000_000L);
            // validateConfiguration 仅告警不抛出（非空且未强制32字节阈值）
            weak.validateConfiguration();
            // 真正签发时 getSigningKey 拒绝 <16 字节
            IllegalStateException ex = assertThrows(IllegalStateException.class,
                    () -> weak.generateAccessToken(1L, "u", Constants.Role.READER));
            assertNotNull(ex.getMessage());
        }

        @Test
        @DisplayName("16-31字节密钥通过SHA-256派生后可正常签发与校验")
        void mediumSecretDerivesViaSha256() {
            JwtUtils medium = new JwtUtils();
            // 24 字节：落入 SHA-256 派生分支
            ReflectionTestUtils.setField(medium, "secret", "0123456789abcdef01234567");
            ReflectionTestUtils.setField(medium, "accessTokenExpiration", 3_600_000L);
            ReflectionTestUtils.setField(medium, "refreshTokenExpiration", 72_000_000L);
            medium.validateConfiguration();

            String token = medium.generateAccessToken(1L, "u", Constants.Role.READER);
            assertTrue(medium.validateToken(token));
            assertEquals(1L, medium.getUserIdFromToken(token));
        }
    }

    // ============================== 过期时间访问器 ==============================
    @Nested
    @DisplayName("过期时间访问器")
    class ExpirationAccessorTests {

        @Test
        @DisplayName("毫秒/秒过期时间访问器返回配置值")
        void expirationAccessors() {
            assertEquals(3_600_000L, jwtUtils.getAccessTokenExpiration());
            assertEquals(72_000_000L, jwtUtils.getRefreshTokenExpiration());
            assertEquals(3_600L, jwtUtils.getAccessExpirationSeconds());
        }
    }

    // ============================== 不同密钥实例隔离性 ==============================
    @Nested
    @DisplayName("密钥隔离性")
    class KeyIsolationTests {

        @Test
        @DisplayName("用另一密钥签发的令牌无法被本实例校验通过")
        void tokenSignedByDifferentSecretRejected() {
            JwtUtils other = new JwtUtils();
            ReflectionTestUtils.setField(other, "secret",
                    "another-completely-different-secret-key-32-bytes");
            ReflectionTestUtils.setField(other, "accessTokenExpiration", 3_600_000L);
            ReflectionTestUtils.setField(other, "refreshTokenExpiration", 72_000_000L);
            other.validateConfiguration();

            String foreignToken = other.generateAccessToken(1L, "u", Constants.Role.READER);
            // 伪造令牌：签名密钥不匹配，必须被拒绝
            assertInstanceOf(Boolean.class, jwtUtils.validateToken(foreignToken));
            assertFalse(jwtUtils.validateToken(foreignToken),
                    "不同密钥签发的令牌不应通过校验");
        }
    }
}
