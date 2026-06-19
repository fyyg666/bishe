package com.library.system.util;

import com.library.system.base.BaseTest;
import com.library.system.common.Constants;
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
 * JwtUtils 是认证体系的核心：Access/Refresh Token 的签发、解析、校验全部依赖它。
 * 此前 AuthServiceTest 等仅以 Mock 形式使用本类，真实签名/解析逻辑无任何覆盖，
 * 一旦密钥派生或 Claims 提取逻辑回归出错，将直接影响鉴权链路。
 * </p>
 */
@DisplayName("JwtUtils 单元测试")
class JwtUtilsTest extends BaseTest {

    private JwtUtils jwtUtils;

    /** 至少32字节的强密钥，走 hmacShaKeyFor 直接构造路径 */
    private static final String STRONG_SECRET =
            "test-jwt-secret-key-for-unit-tests-at-least-32-characters";

    /** 16-31字节之间的密钥，走 SHA-256 派生路径 */
    private static final String MEDIUM_SECRET = "0123456789abcdef"; // 16 bytes

    @BeforeEach
    void setUp() {
        jwtUtils = new JwtUtils();
        ReflectionTestUtils.setField(jwtUtils, "secret", STRONG_SECRET);
        ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", 7200000L);
        ReflectionTestUtils.setField(jwtUtils, "refreshTokenExpiration", 604800000L);
    }

    @Nested
    @DisplayName("配置校验")
    class ConfigurationValidationTests {

        @Test
        @DisplayName("密钥为空时 validateConfiguration 应抛 IllegalStateException")
        void validateConfiguration_blankSecret_shouldThrow() {
            JwtUtils local = new JwtUtils();
            ReflectionTestUtils.setField(local, "secret", "");
            assertThrows(IllegalStateException.class, local::validateConfiguration);
        }

        @Test
        @DisplayName("密钥为 null 时 validateConfiguration 应抛 IllegalStateException")
        void validateConfiguration_nullSecret_shouldThrow() {
            JwtUtils local = new JwtUtils();
            ReflectionTestUtils.setField(local, "secret", null);
            assertThrows(IllegalStateException.class, local::validateConfiguration);
        }

        @Test
        @DisplayName("合法密钥应通过校验")
        void validateConfiguration_validSecret_shouldNotThrow() {
            assertDoesNotThrow(jwtUtils::validateConfiguration);
        }
    }

    @Nested
    @DisplayName("Token 生成与解析往返")
    class TokenRoundTripTests {

        @Test
        @DisplayName("Access Token 应可被解析并提取全部 Claims")
        void accessToken_shouldRoundTripAllClaims() {
            String token = jwtUtils.generateAccessToken(123L, "alice", Constants.Role.ADMIN);

            assertTrue(jwtUtils.validateToken(token));
            assertEquals(123L, jwtUtils.getUserIdFromToken(token));
            assertEquals("alice", jwtUtils.getUsernameFromToken(token));
            assertEquals(Constants.Role.ADMIN, jwtUtils.getRoleFromToken(token));
            assertEquals(Constants.Token.TOKEN_TYPE_ACCESS, jwtUtils.getTokenType(token));
            assertNotNull(jwtUtils.getJtiFromToken(token));
        }

        @Test
        @DisplayName("Refresh Token 应可被解析且类型为 REFRESH")
        void refreshToken_shouldRoundTripWithTypeRefresh() {
            String token = jwtUtils.generateRefreshToken(456L, "bob");

            assertTrue(jwtUtils.validateToken(token));
            assertEquals(456L, jwtUtils.getUserIdFromToken(token));
            assertEquals("bob", jwtUtils.getUsernameFromToken(token));
            assertEquals(Constants.Token.TOKEN_TYPE_REFRESH, jwtUtils.getTokenType(token));
            // Refresh Token 不携带 role claim
            assertNull(jwtUtils.getRoleFromToken(token));
        }

        @Test
        @DisplayName("每次生成的 Token 应具有唯一 JTI")
        void generateAccessToken_shouldProduceUniqueJti() {
            String t1 = jwtUtils.generateAccessToken(1L, "u", "READER");
            String t2 = jwtUtils.generateAccessToken(1L, "u", "READER");
            assertNotEquals(jwtUtils.getJtiFromToken(t1), jwtUtils.getJtiFromToken(t2));
        }

        @Test
        @DisplayName("getExpirationDateFromToken 应返回未来时间")
        void getExpirationDateFromToken_shouldReturnFutureDate() {
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            LocalDateTime expiration = jwtUtils.getExpirationDateFromToken(token);
            assertNotNull(expiration);
            assertTrue(expiration.isAfter(LocalDateTime.now()));
        }
    }

    @Nested
    @DisplayName("Token 校验失败场景")
    class TokenValidationFailureTests {

        @Test
        @DisplayName("null Token 应校验失败")
        void validateToken_null_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken(null));
        }

        @Test
        @DisplayName("空字符串 Token 应校验失败")
        void validateToken_empty_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken(""));
        }

        @Test
        @DisplayName("随机非 Token 字符串应校验失败")
        void validateToken_garbage_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken("not.a.valid.jwt"));
        }

        @Test
        @DisplayName("用其他密钥签发的 Token：当前实现会抛 SignatureException（已知缺口）")
        void validateToken_signedWithDifferentSecret_shouldThrowSignatureException() {
            // 已知缺口：validateToken 捕获 java.lang.SecurityException，
            // 但 jjwt 0.12.x 在签名不匹配时抛 io.jsonwebtoken.security.SignatureException，
            // 二者无继承关系，因此异常会向上传播而非返回 false。
            // 此测试锁定当前实际行为，便于后续修复 catch 子句时同步更新。
            JwtUtils other = new JwtUtils();
            ReflectionTestUtils.setField(other, "secret",
                    "another-secret-key-that-is-definitely-different-32+");
            ReflectionTestUtils.setField(other, "accessTokenExpiration", 7200000L);
            ReflectionTestUtils.setField(other, "refreshTokenExpiration", 604800000L);

            String foreignToken = other.generateAccessToken(1L, "x", "READER");
            assertThrows(io.jsonwebtoken.security.SignatureException.class,
                    () -> jwtUtils.validateToken(foreignToken));
        }

        @Test
        @DisplayName("解析失败时 getUserIdFromToken 应抛 IllegalArgumentException")
        void getUserIdFromToken_invalid_shouldThrow() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUserIdFromToken("invalid"));
        }

        @Test
        @DisplayName("解析失败时 parseToken 应返回 null（不抛异常）")
        void parseToken_invalid_shouldReturnNull() {
            assertNull(jwtUtils.parseToken("invalid"));
        }
    }

    @Nested
    @DisplayName("密钥派生路径")
    class KeyDerivationTests {

        @Test
        @DisplayName("16-31字节密钥应通过 SHA-256 派生成功签发与校验")
        void mediumSecret_shouldDeriveViaSha256_andRoundTrip() {
            JwtUtils medium = new JwtUtils();
            ReflectionTestUtils.setField(medium, "secret", MEDIUM_SECRET);
            ReflectionTestUtils.setField(medium, "accessTokenExpiration", 7200000L);
            ReflectionTestUtils.setField(medium, "refreshTokenExpiration", 604800000L);

            String token = medium.generateAccessToken(1L, "u", "READER");
            assertTrue(medium.validateToken(token));
            assertEquals(1L, medium.getUserIdFromToken(token));
        }

        @Test
        @DisplayName("不足16字节的密钥应在签发时抛 IllegalStateException")
        void tooShortSecret_shouldThrow() {
            JwtUtils shortKey = new JwtUtils();
            ReflectionTestUtils.setField(shortKey, "secret", "short");
            ReflectionTestUtils.setField(shortKey, "accessTokenExpiration", 7200000L);
            ReflectionTestUtils.setField(shortKey, "refreshTokenExpiration", 604800000L);

            assertThrows(IllegalStateException.class,
                    () -> shortKey.generateAccessToken(1L, "u", "READER"));
        }

        @Test
        @DisplayName("32字节以上密钥签发的 Token 与 16-31字节派生密钥互不兼容（抛 SignatureException）")
        void strongAndMediumSecrets_shouldNotValidateEachOther() {
            // 同上：不同密钥校验时 jjwt 抛 SignatureException，validateToken 未捕获
            JwtUtils medium = new JwtUtils();
            ReflectionTestUtils.setField(medium, "secret", MEDIUM_SECRET);
            ReflectionTestUtils.setField(medium, "accessTokenExpiration", 7200000L);
            ReflectionTestUtils.setField(medium, "refreshTokenExpiration", 604800000L);

            String tokenFromStrong = jwtUtils.generateAccessToken(1L, "u", "READER");
            assertThrows(io.jsonwebtoken.security.SignatureException.class,
                    () -> medium.validateToken(tokenFromStrong));
        }
    }

    @Nested
    @DisplayName("过期配置访问器")
    class ExpirationAccessorTests {

        @Test
        @DisplayName("应正确返回配置的过期时间（毫秒）")
        void getExpirationMillis_shouldReturnConfigured() {
            assertEquals(7200000L, jwtUtils.getAccessTokenExpiration());
            assertEquals(604800000L, jwtUtils.getRefreshTokenExpiration());
        }

        @Test
        @DisplayName("getAccessExpirationSeconds 应返回毫秒值除以1000")
        void getAccessExpirationSeconds_shouldDivideBy1000() {
            assertEquals(7200L, jwtUtils.getAccessExpirationSeconds());
        }
    }
}
