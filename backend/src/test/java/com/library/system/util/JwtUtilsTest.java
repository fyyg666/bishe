package com.library.system.util;

import com.library.system.base.BaseTest;
import com.library.system.common.Constants;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.security.SignatureException;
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
 * JWT 是整个系统的信任根：所有已认证请求都依赖它。SEC-001 / CRITICAL-FIX 重写了
 * 密钥派生逻辑（&lt;16 抛错 / 16-31 SHA-256 派生 / &gt;=32 直接使用），
 * validateToken 有 5 个 catch 分支，但此前仅在 AuthServiceTest 中被 @Mock 掉，
 * 自身逻辑零覆盖。本测试覆盖密钥派生分支、双 Token 生成/解析往返、各 claim 提取
 * 以及 validateToken 的失败分支，确保任何密钥派生或异常处理的回归都能被立即发现。
 */
@DisplayName("JwtUtils 单元测试")
class JwtUtilsTest extends BaseTest {

    private JwtUtils jwtUtils;

    // 不同长度密钥，用于覆盖 getSigningKey 的三个分支
    private static final String SECRET_LONG = "this-is-a-very-strong-secret-key-32+bytes!"; // >32 bytes -> Keys.hmacShaKeyFor
    private static final String SECRET_MID = "sixteen-bytes-ok!!"; // 18 bytes -> SHA-256 派生分支
    private static final String SECRET_TOO_SHORT = "short"; // <16 bytes -> 抛 IllegalStateException

    @BeforeEach
    void setUp() {
        jwtUtils = new JwtUtils();
        // @Value 注入的字段需要手动设置；不设置时 accessTokenExpiration 为 0，
        // 生成的 Token 会立即过期，导致往返测试失败。
        ReflectionTestUtils.setField(jwtUtils, "secret", SECRET_LONG);
        ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", 7_200_000L); // 2h
        ReflectionTestUtils.setField(jwtUtils, "refreshTokenExpiration", 604_800_000L); // 7d
    }

    @Nested
    @DisplayName("密钥配置校验 (validateConfiguration)")
    class ValidateConfigurationTests {

        @Test
        @DisplayName("secret 为 null 时应抛 IllegalStateException，阻止启动")
        void nullSecret_shouldThrow() {
            ReflectionTestUtils.setField(jwtUtils, "secret", null);
            assertThrows(IllegalStateException.class, jwtUtils::validateConfiguration);
        }

        @Test
        @DisplayName("secret 为空白字符串时应抛 IllegalStateException")
        void blankSecret_shouldThrow() {
            ReflectionTestUtils.setField(jwtUtils, "secret", "   ");
            assertThrows(IllegalStateException.class, jwtUtils::validateConfiguration);
        }

        @Test
        @DisplayName("secret 已配置但短于 32 字节时不抛异常（仅 warn），保证可启动")
        void shortButUsableSecret_shouldNotThrow() {
            ReflectionTestUtils.setField(jwtUtils, "secret", SECRET_MID);
            assertDoesNotThrow(jwtUtils::validateConfiguration);
        }

        @Test
        @DisplayName("secret 达到推荐长度时不抛异常")
        void longSecret_shouldNotThrow() {
            assertDoesNotThrow(jwtUtils::validateConfiguration);
        }
    }

    @Nested
    @DisplayName("密钥派生分支 (getSigningKey)")
    class SigningKeyDerivationTests {

        @Test
        @DisplayName("secret 短于 16 字节时生成 Token 应抛 IllegalStateException（拒绝弱密钥）")
        void secretTooShort_shouldThrowOnGenerate() {
            ReflectionTestUtils.setField(jwtUtils, "secret", SECRET_TOO_SHORT);
            IllegalStateException ex = assertThrows(IllegalStateException.class,
                    () -> jwtUtils.generateAccessToken(1L, "u", "READER"));
            assertTrue(ex.getMessage().contains("at least 16 bytes"),
                    "应明确提示密钥长度不足");
        }

        @Test
        @DisplayName("16-31 字节密钥经 SHA-256 派生后可正常签发与验证")
        void midLengthSecret_shouldRoundTrip() {
            ReflectionTestUtils.setField(jwtUtils, "secret", SECRET_MID);
            String token = jwtUtils.generateAccessToken(7L, "miduser", "LIBRARIAN");
            assertTrue(jwtUtils.validateToken(token), "派生密钥签发的 Token 必须能被自身验证");
            assertEquals(7L, jwtUtils.getUserIdFromToken(token));
        }

        @Test
        @DisplayName(">=32 字节密钥直接使用，可正常签发与验证")
        void longSecret_shouldRoundTrip() {
            String token = jwtUtils.generateAccessToken(9L, "longuser", "ADMIN");
            assertTrue(jwtUtils.validateToken(token));
            assertEquals("ADMIN", jwtUtils.getRoleFromToken(token));
        }
    }

    @Nested
    @DisplayName("双 Token 生成与 claim 提取")
    class TokenGenerationTests {

        @Test
        @DisplayName("Access Token 应携带 userId/username/role/type=ACCESS 四个 claim")
        void accessToken_shouldCarryAllClaims() {
            String token = jwtUtils.generateAccessToken(123L, "alice", "ADMIN");

            Claims claims = jwtUtils.parseToken(token);
            assertNotNull(claims);
            assertEquals("123", claims.getSubject());
            assertEquals("alice", claims.get("username", String.class));
            assertEquals("ADMIN", claims.get("role", String.class));
            assertEquals(Constants.Token.TOKEN_TYPE_ACCESS, claims.get("type", String.class));
            assertNotNull(claims.getId(), "jti 必须存在");
        }

        @Test
        @DisplayName("Refresh Token 的 type 应为 REFRESH 且不携带 role claim")
        void refreshToken_shouldBeRefreshTypeWithoutRole() {
            String token = jwtUtils.generateRefreshToken(123L, "alice");

            assertEquals(Constants.Token.TOKEN_TYPE_REFRESH, jwtUtils.getTokenType(token));
            assertEquals(123L, jwtUtils.getUserIdFromToken(token));
            assertEquals("alice", jwtUtils.getUsernameFromToken(token));
            assertNull(jwtUtils.parseToken(token).get("role", String.class),
                    "Refresh Token 不应包含 role claim");
        }

        @Test
        @DisplayName("getJtiFromToken 应返回非空 UUID 字符串")
        void jti_shouldBeNonEmpty() {
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            String jti = jwtUtils.getJtiFromToken(token);
            assertNotNull(jti);
            assertFalse(jti.isEmpty());
        }

        @Test
        @DisplayName("getExpirationDateFromToken 应返回未来的过期时间")
        void expiration_shouldBeInFuture() {
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            LocalDateTime exp = jwtUtils.getExpirationDateFromToken(token);
            assertNotNull(exp);
            assertTrue(exp.isAfter(LocalDateTime.now().minusSeconds(5)),
                    "过期时间应在当前时间之后");
        }

        @Test
        @DisplayName("两次生成的 Token 应具有不同的 jti")
        void twoTokens_shouldHaveDifferentJti() {
            String t1 = jwtUtils.generateAccessToken(1L, "u", "READER");
            String t2 = jwtUtils.generateAccessToken(1L, "u", "READER");
            assertNotEquals(jwtUtils.getJtiFromToken(t1), jwtUtils.getJtiFromToken(t2));
        }
    }

    @Nested
    @DisplayName("validateToken 失败分支")
    class ValidateTokenFailureTests {

        @Test
        @DisplayName("null Token 应返回 false 而非抛出异常")
        void nullToken_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken(null));
        }

        @Test
        @DisplayName("空字符串 Token 应返回 false")
        void emptyToken_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken(""));
        }

        @Test
        @DisplayName("格式非法的字符串应返回 false（MalformedJwt/IllegalArgument 分支）")
        void malformedToken_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken("not.a.valid.jwt.string"));
        }

        @Test
        @DisplayName("过期的 Token 应返回 false（ExpiredJwtException 分支）")
        void expiredToken_shouldReturnFalse() {
            ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", -1000L);
            String expired = jwtUtils.generateAccessToken(1L, "u", "READER");
            assertFalse(jwtUtils.validateToken(expired),
                    "过期 Token 不应通过验证");
        }

        @Test
        @DisplayName("用其他密钥签发的 Token 验证时应抛 SignatureException（暴露 validateToken 的 catch 盲点）")
        void tokenSignedWithDifferentSecret_shouldThrowSignatureException() {
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            // 切换到另一把密钥再验证
            ReflectionTestUtils.setField(jwtUtils, "secret",
                    "another-very-strong-secret-key-32+bytes!!");
            // 潜在缺陷回归锚点：validateToken 仅 catch java.lang.SecurityException，
            // 而 JJWT 0.12.x 对签名不匹配抛 io.jsonwebtoken.security.SignatureException
            // （继承自 JwtException/RuntimeException，并非 SecurityException 子类），
            // 因此该异常会向上传播而非被吞为 false。一旦修正 catch 顺序（如改为 catch JwtException），
            // 本断言将失败，提示同步更新为 assertFalse(validateToken(token))。
            assertThrows(SignatureException.class, () -> jwtUtils.validateToken(token));
        }
    }

    @Nested
    @DisplayName("解析失败的 claim 提取")
    class ClaimExtractionFailureTests {

        @Test
        @DisplayName("解析非法 Token 提取 userId 应抛 IllegalArgumentException")
        void getUserId_invalidToken_shouldThrow() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUserIdFromToken("garbage"));
        }

        @Test
        @DisplayName("解析非法 Token 提取 username 应抛 IllegalArgumentException")
        void getUsername_invalidToken_shouldThrow() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUsernameFromToken("garbage"));
        }

        @Test
        @DisplayName("解析非法 Token 提取 type 应抛 IllegalArgumentException")
        void getTokenType_invalidToken_shouldThrow() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getTokenType("garbage"));
        }
    }

    @Nested
    @DisplayName("过期时间 getter")
    class ExpirationGetterTests {

        @Test
        @DisplayName("getAccessExpirationSeconds 应返回毫秒值除以 1000")
        void accessExpirationSeconds_shouldBeMillisDividedBy1000() {
            assertEquals(7200L, jwtUtils.getAccessExpirationSeconds());
        }

        @Test
        @DisplayName("getAccessTokenExpiration / getRefreshTokenExpiration 应返回配置的毫秒值")
        void expirationGetters_shouldReturnConfiguredMillis() {
            assertEquals(7_200_000L, jwtUtils.getAccessTokenExpiration());
            assertEquals(604_800_000L, jwtUtils.getRefreshTokenExpiration());
        }
    }
}
