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
import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link JwtUtils} 单元测试。
 * <p>
 * 现有测试（如 {@code AuthServiceTest}）均将 JwtUtils 作为 mock 协作方，JWT 生成/校验/解析
 * 本身没有任何直接覆盖。该组件是认证链路核心，被 JwtFilter、AuthService 等广泛依赖，
 * 密钥派生、Token 类型校验、过期处理一旦回归将导致认证绕过或大面积登录失败。
 * 本测试通过 {@link ReflectionTestUtils} 注入 {@code @Value} 字段，覆盖各关键路径与边界。
 * </p>
 */
@DisplayName("JwtUtils 令牌工具测试")
class JwtUtilsTest extends BaseTest {

    /** 长度 >= 32 字节，直接走 hmacShaKeyFor 路径 */
    private static final String STRONG_SECRET =
            "test-jwt-secret-key-for-unit-tests-at-least-32-characters";

    private JwtUtils jwtUtils;

    @BeforeEach
    void setUp() {
        jwtUtils = new JwtUtils();
        ReflectionTestUtils.setField(jwtUtils, "secret", STRONG_SECRET);
        ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", 7_200_000L);  // 2h
        ReflectionTestUtils.setField(jwtUtils, "refreshTokenExpiration", 604_800_000L); // 7d
    }

    // ==================== validateConfiguration ====================

    @Nested
    @DisplayName("validateConfiguration 启动密钥校验")
    class ValidateConfigurationTests {

        @Test
        @DisplayName("合法密钥 - 校验通过")
        void validSecret_shouldNotThrow() {
            assertDoesNotThrow(() -> jwtUtils.validateConfiguration());
        }

        @Test
        @DisplayName("null 密钥 - 抛 IllegalStateException，阻止以弱配置启动")
        void nullSecret_shouldThrow() {
            ReflectionTestUtils.setField(jwtUtils, "secret", null);
            assertThrows(IllegalStateException.class, jwtUtils::validateConfiguration);
        }

        @Test
        @DisplayName("空白密钥 - 抛 IllegalStateException")
        void blankSecret_shouldThrow() {
            ReflectionTestUtils.setField(jwtUtils, "secret", "   ");
            assertThrows(IllegalStateException.class, jwtUtils::validateConfiguration);
        }
    }

    // ==================== Token 生成与解析 ====================

    @Nested
    @DisplayName("Access Token 生成与解析")
    class AccessTokenTests {

        @Test
        @DisplayName("生成并解析 Access Token - claims 完整且类型为 ACCESS")
        void generateAndParseAccessToken_claimsCorrect() {
            String token = jwtUtils.generateAccessToken(42L, "alice", Constants.Role.ADMIN);

            Claims claims = jwtUtils.parseToken(token);
            assertNotNull(claims);
            assertEquals("42", claims.getSubject());
            assertEquals("alice", claims.get("username", String.class));
            assertEquals(Constants.Role.ADMIN, claims.get("role", String.class));
            assertEquals(Constants.Token.TOKEN_TYPE_ACCESS, claims.get("type", String.class));
            assertNotNull(claims.getId(), "jti 应存在");
            assertNotNull(claims.getIssuedAt());
            assertNotNull(claims.getExpiration());
        }

        @Test
        @DisplayName("getUserIdFromToken 正确提取用户ID")
        void getUserIdFromToken_correct() {
            String token = jwtUtils.generateAccessToken(99L, "bob", Constants.Role.READER);
            assertEquals(99L, jwtUtils.getUserIdFromToken(token));
        }

        @Test
        @DisplayName("getRoleFromToken 正确提取角色")
        void getRoleFromToken_correct() {
            String token = jwtUtils.generateAccessToken(1L, "bob", Constants.Role.LIBRARIAN);
            assertEquals(Constants.Role.LIBRARIAN, jwtUtils.getRoleFromToken(token));
        }

        @Test
        @DisplayName("getTokenType 正确返回 ACCESS")
        void getTokenType_access() {
            String token = jwtUtils.generateAccessToken(1L, "bob", Constants.Role.READER);
            assertEquals(Constants.Token.TOKEN_TYPE_ACCESS, jwtUtils.getTokenType(token));
        }

        @Test
        @DisplayName("getJtiFromToken 返回非空唯一标识")
        void getJtiFromToken_nonNull() {
            String token = jwtUtils.generateAccessToken(1L, "bob", Constants.Role.READER);
            String jti1 = jwtUtils.getJtiFromToken(token);
            String jti2 = jwtUtils.getJtiFromToken(jwtUtils.generateAccessToken(1L, "bob", Constants.Role.READER));
            assertNotNull(jti1);
            assertNotEquals(jti1, jti2, "两次生成的 jti 应不同");
        }

        @Test
        @DisplayName("getExpirationDateFromToken 返回未来时间")
        void getExpirationDateFromToken_inFuture() {
            String token = jwtUtils.generateAccessToken(1L, "bob", Constants.Role.READER);
            LocalDateTime exp = jwtUtils.getExpirationDateFromToken(token);
            assertNotNull(exp);
            assertTrue(exp.isAfter(LocalDateTime.now()));
        }
    }

    @Nested
    @DisplayName("Refresh Token 生成与解析")
    class RefreshTokenTests {

        @Test
        @DisplayName("Refresh Token 类型为 REFRESH 且不含 role claim")
        void refreshToken_typeAndNoRole() {
            String token = jwtUtils.generateRefreshToken(7L, "alice");

            Claims claims = jwtUtils.parseToken(token);
            assertNotNull(claims);
            assertEquals("7", claims.getSubject());
            assertEquals("alice", claims.get("username", String.class));
            assertEquals(Constants.Token.TOKEN_TYPE_REFRESH, claims.get("type", String.class));
            assertNull(claims.get("role"), "Refresh Token 不应携带 role claim");
        }

        @Test
        @DisplayName("Access 与 Refresh 过期时间配置可分别读取")
        void expirationConfigs_distinct() {
            assertEquals(7_200_000L, jwtUtils.getAccessTokenExpiration());
            assertEquals(604_800_000L, jwtUtils.getRefreshTokenExpiration());
            assertEquals(7_200L, jwtUtils.getAccessExpirationSeconds());
        }
    }

    // ==================== validateToken ====================

    @Nested
    @DisplayName("validateToken 令牌校验")
    class ValidateTokenTests {

        @Test
        @DisplayName("合法 Token - 返回 true")
        void validToken_returnsTrue() {
            String token = jwtUtils.generateAccessToken(1L, "bob", Constants.Role.READER);
            assertTrue(jwtUtils.validateToken(token));
        }

        @Test
        @DisplayName("null Token - 返回 false 而非抛异常")
        void nullToken_returnsFalse() {
            assertFalse(jwtUtils.validateToken(null));
        }

        @Test
        @DisplayName("空字符串 Token - 返回 false")
        void emptyToken_returnsFalse() {
            assertFalse(jwtUtils.validateToken(""));
        }

        @Test
        @DisplayName("篡改后的 Token - 签名校验失败返回 false")
        void tamperedToken_returnsFalse() {
            String token = jwtUtils.generateAccessToken(1L, "bob", Constants.Role.READER);
            String tampered = token.substring(0, token.length() - 4) + "AAAA";
            assertFalse(jwtUtils.validateToken(tampered));
        }

        @Test
        @DisplayName("过期 Token - 返回 false")
        void expiredToken_returnsFalse() throws Exception {
            // 使用极短过期时间生成一个立即过期的 Token
            ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", 1L);
            String token = jwtUtils.generateAccessToken(1L, "bob", Constants.Role.READER);
            // 等待其过期
            Thread.sleep(50);
            assertFalse(jwtUtils.validateToken(token));
        }

        @Test
        @DisplayName("用不同密钥签发的 Token - 校验失败返回 false")
        void tokenSignedWithDifferentSecret_returnsFalse() {
            JwtUtils other = new JwtUtils();
            ReflectionTestUtils.setField(other, "secret",
                    "a-completely-different-secret-key-also-32+chars-long!");
            ReflectionTestUtils.setField(other, "accessTokenExpiration", 7_200_000L);
            ReflectionTestUtils.setField(other, "refreshTokenExpiration", 604_800_000L);

            String foreignToken = other.generateAccessToken(1L, "bob", Constants.Role.READER);
            assertFalse(jwtUtils.validateToken(foreignToken));
        }
    }

    // ==================== parseToken / getXxxFromToken 异常路径 ====================

    @Nested
    @DisplayName("parseToken 及取值方法异常处理")
    class ParseFailureTests {

        @Test
        @DisplayName("parseToken 对非法 Token 返回 null（不抛异常）")
        void parseToken_invalid_returnsNull() {
            assertNull(jwtUtils.parseToken("not.a.real.token"));
            assertNull(jwtUtils.parseToken(""));
        }

        @Test
        @DisplayName("getUserIdFromToken 对非法 Token 抛 IllegalArgumentException")
        void getUserIdFromToken_invalid_throws() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUserIdFromToken("garbage"));
        }

        @Test
        @DisplayName("getUsernameFromToken 对非法 Token 抛 IllegalArgumentException")
        void getUsernameFromToken_invalid_throws() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUsernameFromToken("garbage"));
        }

        @Test
        @DisplayName("getTokenType 对非法 Token 抛 IllegalArgumentException")
        void getTokenType_invalid_throws() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getTokenType("garbage"));
        }

        @Test
        @DisplayName("getJtiFromToken 对非法 Token 抛 IllegalArgumentException")
        void getJtiFromToken_invalid_throws() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getJtiFromToken("garbage"));
        }

        @Test
        @DisplayName("getExpirationDateFromToken 对非法 Token 抛 IllegalArgumentException")
        void getExpirationDateFromToken_invalid_throws() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getExpirationDateFromToken("garbage"));
        }
    }

    // ==================== 密钥派生路径 ====================

    @Nested
    @DisplayName("密钥派生与安全阈值")
    class SigningKeyDerivationTests {

        @Test
        @DisplayName("密钥长度 16~31 字节 - 走 SHA-256 派生路径，Token 仍可校验")
        void keyLengthBetween16And31_usesSha256Derivation() {
            ReflectionTestUtils.setField(jwtUtils, "secret", "shorter-but-valid-key!"); // 20 bytes
            jwtUtils.validateConfiguration();

            String token = jwtUtils.generateAccessToken(1L, "bob", Constants.Role.READER);
            assertTrue(jwtUtils.validateToken(token));
            assertEquals(1L, jwtUtils.getUserIdFromToken(token));
        }

        @Test
        @DisplayName("密钥长度不足 16 字节 - 生成 Token 时抛 IllegalStateException")
        void keyLengthUnder16_throwsOnGenerate() {
            ReflectionTestUtils.setField(jwtUtils, "secret", "tooshort"); // 8 bytes
            // validateConfiguration 不会抛（仅警告），但生成时 getSigningKey 抛
            assertDoesNotThrow(jwtUtils::validateConfiguration);
            assertThrows(IllegalStateException.class,
                    () -> jwtUtils.generateAccessToken(1L, "bob", Constants.Role.READER));
        }

        @Test
        @DisplayName("同一弱密钥（16~31字节）签发与校验一致 - 派生密钥可复现")
        void derivedKey_isReproducible() {
            ReflectionTestUtils.setField(jwtUtils, "secret", "16bytekey12345678"); // 17 bytes
            String token = jwtUtils.generateAccessToken(5L, "bob", Constants.Role.READER);

            // 新实例使用相同密钥应能校验通过
            JwtUtils other = new JwtUtils();
            ReflectionTestUtils.setField(other, "secret", "16bytekey12345678");
            ReflectionTestUtils.setField(other, "accessTokenExpiration", 7_200_000L);
            ReflectionTestUtils.setField(other, "refreshTokenExpiration", 604_800_000L);
            assertTrue(other.validateToken(token));
            assertEquals(5L, other.getUserIdFromToken(token));
        }
    }
}
