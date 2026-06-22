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
 * JWT 是认证体系的核心：令牌签发、解析、校验、声明提取一旦回归将导致越权或拒绝服务。
 * 本测试覆盖双 Token 机制、密钥派生（长/短密钥两条路径）、各类非法 Token 的容错，
 * 以及声明提取失败时的异常行为。
 * </p>
 */
@DisplayName("JwtUtils 令牌工具测试")
class JwtUtilsTest extends BaseTest {

    /** 长度>=32字节的密钥，走 hmacShaKeyFor 直接构造路径 */
    private static final String LONG_SECRET = "this-is-a-test-secret-key-at-least-32-bytes-long!!";

    /** 长度在16-31之间的密钥，走 SHA-256 派生路径 */
    private static final String SHORT_SECRET = "sixteen-byte-key!";

    private JwtUtils jwtUtils;

    @BeforeEach
    void setUp() {
        jwtUtils = new JwtUtils();
        ReflectionTestUtils.setField(jwtUtils, "secret", LONG_SECRET);
        ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", 7200000L);
        ReflectionTestUtils.setField(jwtUtils, "refreshTokenExpiration", 604800000L);
    }

    @Nested
    @DisplayName("validateConfiguration 启动配置校验")
    class ValidateConfigurationTests {

        @Test
        @DisplayName("密钥为null - 抛IllegalStateException")
        void validateConfiguration_nullSecret_shouldThrow() {
            ReflectionTestUtils.setField(jwtUtils, "secret", null);
            assertThrows(IllegalStateException.class, jwtUtils::validateConfiguration);
        }

        @Test
        @DisplayName("密钥为空白 - 抛IllegalStateException")
        void validateConfiguration_blankSecret_shouldThrow() {
            ReflectionTestUtils.setField(jwtUtils, "secret", "   ");
            assertThrows(IllegalStateException.class, jwtUtils::validateConfiguration);
        }

        @Test
        @DisplayName("合法密钥 - 通过校验不抛异常")
        void validateConfiguration_validSecret_shouldNotThrow() {
            assertDoesNotThrow(jwtUtils::validateConfiguration);
        }
    }

    @Nested
    @DisplayName("令牌生成与校验 - 长密钥路径(>=32字节)")
    class LongKeyTokenTests {

        @Test
        @DisplayName("生成Access Token - 可被校验通过")
        void generateAccessToken_shouldBeValid() {
            String token = jwtUtils.generateAccessToken(1L, "reader01", Constants.Role.READER);
            assertTrue(jwtUtils.validateToken(token));
        }

        @Test
        @DisplayName("生成Refresh Token - 可被校验通过")
        void generateRefreshToken_shouldBeValid() {
            String token = jwtUtils.generateRefreshToken(1L, "reader01");
            assertTrue(jwtUtils.validateToken(token));
        }

        @Test
        @DisplayName("Access Token 类型标识为 ACCESS")
        void accessToken_typeShouldBeAccess() {
            String token = jwtUtils.generateAccessToken(1L, "reader01", Constants.Role.READER);
            assertEquals(Constants.Token.TOKEN_TYPE_ACCESS, jwtUtils.getTokenType(token));
        }

        @Test
        @DisplayName("Refresh Token 类型标识为 REFRESH")
        void refreshToken_typeShouldBeRefresh() {
            String token = jwtUtils.generateRefreshToken(1L, "reader01");
            assertEquals(Constants.Token.TOKEN_TYPE_REFRESH, jwtUtils.getTokenType(token));
        }
    }

    @Nested
    @DisplayName("令牌生成与校验 - 短密钥派生路径(16-31字节)")
    class ShortKeyDerivationTests {

        @BeforeEach
        void useShortSecret() {
            ReflectionTestUtils.setField(jwtUtils, "secret", SHORT_SECRET);
        }

        @Test
        @DisplayName("短密钥派生后生成的Token可被同一实例校验通过")
        void shortSecret_tokenRoundTrip_shouldValidate() {
            String token = jwtUtils.generateAccessToken(1L, "reader01", Constants.Role.ADMIN);
            assertTrue(jwtUtils.validateToken(token));
            assertEquals(1L, jwtUtils.getUserIdFromToken(token));
        }
    }

    @Nested
    @DisplayName("过短密钥(<16字节)应拒绝签发")
    class TooShortSecretTests {

        @Test
        @DisplayName("密钥不足16字节 - 生成Token时抛IllegalStateException")
        void tooShortSecret_shouldThrowOnSign() {
            ReflectionTestUtils.setField(jwtUtils, "secret", "short");
            assertThrows(IllegalStateException.class,
                    () -> jwtUtils.generateAccessToken(1L, "user", Constants.Role.READER));
        }
    }

    @Nested
    @DisplayName("声明提取")
    class ClaimExtractionTests {

        private String accessToken;

        @BeforeEach
        void generateToken() {
            accessToken = jwtUtils.generateAccessToken(100L, "alice", Constants.Role.LIBRARIAN);
        }

        @Test
        @DisplayName("提取用户ID")
        void getUserIdFromToken_shouldReturnSubject() {
            assertEquals(100L, jwtUtils.getUserIdFromToken(accessToken));
        }

        @Test
        @DisplayName("提取用户名")
        void getUsernameFromToken_shouldReturnUsername() {
            assertEquals("alice", jwtUtils.getUsernameFromToken(accessToken));
        }

        @Test
        @DisplayName("提取角色")
        void getRoleFromToken_shouldReturnRole() {
            assertEquals(Constants.Role.LIBRARIAN, jwtUtils.getRoleFromToken(accessToken));
        }

        @Test
        @DisplayName("提取JTI（唯一标识）")
        void getJtiFromToken_shouldReturnNonBlank() {
            String jti = jwtUtils.getJtiFromToken(accessToken);
            assertNotNull(jti);
            assertFalse(jti.isBlank());
        }

        @Test
        @DisplayName("提取过期时间 - 为未来时间")
        void getExpirationDateFromToken_shouldBeInFuture() {
            LocalDateTime expiration = jwtUtils.getExpirationDateFromToken(accessToken);
            assertNotNull(expiration);
            assertTrue(expiration.isAfter(LocalDateTime.now()));
        }

        @Test
        @DisplayName("非法Token提取用户ID - 抛IllegalArgumentException")
        void getUserIdFromToken_invalid_shouldThrow() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUserIdFromToken("invalid.token.string"));
        }

        @Test
        @DisplayName("非法Token提取用户名 - 抛IllegalArgumentException")
        void getUsernameFromToken_invalid_shouldThrow() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUsernameFromToken("invalid.token.string"));
        }
    }

    @Nested
    @DisplayName("令牌校验 validateToken 容错")
    class ValidateTokenTests {

        @Test
        @DisplayName("null Token - 返回false")
        void validateToken_null_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken(null));
        }

        @Test
        @DisplayName("空字符串Token - 返回false")
        void validateToken_empty_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken(""));
        }

        @Test
        @DisplayName("格式错误Token - 返回false")
        void validateToken_malformed_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken("not.a.jwt"));
        }

        @Test
        @DisplayName("篡改后的Token - 返回false（签名校验失败）")
        void validateToken_tampered_shouldReturnFalse() {
            String token = jwtUtils.generateAccessToken(1L, "user", Constants.Role.READER);
            String tampered = token.substring(0, token.length() - 5) + "XXXXX";
            assertFalse(jwtUtils.validateToken(tampered));
        }

        @Test
        @DisplayName("用不同密钥签发的Token - 返回false")
        void validateToken_differentSecret_shouldReturnFalse() {
            String token = jwtUtils.generateAccessToken(1L, "user", Constants.Role.READER);

            JwtUtils other = new JwtUtils();
            ReflectionTestUtils.setField(other, "secret", "another-secret-key-at-least-32-bytes-long!!!");
            ReflectionTestUtils.setField(other, "accessTokenExpiration", 7200000L);
            ReflectionTestUtils.setField(other, "refreshTokenExpiration", 604800000L);

            assertFalse(other.validateToken(token));
        }
    }

    @Nested
    @DisplayName("parseToken 解析")
    class ParseTokenTests {

        @Test
        @DisplayName("合法Token - 返回非null Claims")
        void parseToken_valid_shouldReturnClaims() {
            String token = jwtUtils.generateAccessToken(1L, "user", Constants.Role.READER);
            Claims claims = jwtUtils.parseToken(token);
            assertNotNull(claims);
            assertEquals("1", claims.getSubject());
        }

        @Test
        @DisplayName("非法Token - 返回null（不抛异常）")
        void parseToken_invalid_shouldReturnNull() {
            assertNull(jwtUtils.parseToken("invalid"));
        }

        @Test
        @DisplayName("null Token - 返回null")
        void parseToken_null_shouldReturnNull() {
            assertNull(jwtUtils.parseToken(null));
        }
    }

    @Nested
    @DisplayName("过期时间配置访问")
    class ExpirationAccessorTests {

        @Test
        @DisplayName("getAccessTokenExpiration 返回配置的毫秒值")
        void getAccessTokenExpiration_shouldReturnConfigured() {
            assertEquals(7200000L, jwtUtils.getAccessTokenExpiration());
        }

        @Test
        @DisplayName("getRefreshTokenExpiration 返回配置的毫秒值")
        void getRefreshTokenExpiration_shouldReturnConfigured() {
            assertEquals(604800000L, jwtUtils.getRefreshTokenExpiration());
        }

        @Test
        @DisplayName("getAccessExpirationSeconds 返回秒值")
        void getAccessExpirationSeconds_shouldReturnSeconds() {
            assertEquals(7200L, jwtUtils.getAccessExpirationSeconds());
        }
    }
}
