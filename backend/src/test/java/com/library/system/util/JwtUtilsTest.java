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
 *
 * 覆盖目标：
 * - 验证 Access/Refresh 双 Token 生成与解析的正确性
 * - 验证 Token 类型区分（ACCESS vs REFRESH）— JwtFilter 仅允许 ACCESS 通过
 * - 验证过期、篡改、空 Token 等异常路径返回 false 而非抛异常
 * - 验证密钥长度校验：CRITICAL 安全要求 — 不足 16 字节直接抛异常
 *
 * 风险背景：JwtUtils 是认证体系核心，被 JwtFilter 和 AuthService 调用。
 * 任何回归都会导致：合法用户被拒、非法 Token 通过、Token 类型混淆（用 Refresh Token 访问 API）。
 */
@DisplayName("JwtUtils 单元测试")
class JwtUtilsTest extends BaseTest {

    /** ≥32 字节的安全密钥（HMAC-SHA256 推荐长度） */
    private static final String STRONG_SECRET =
            "test-jwt-secret-key-for-unit-tests-at-least-32-characters";

    /** 16-31 字节的中等密钥（应触发 SHA-256 派生路径） */
    private static final String MEDIUM_SECRET = "0123456789abcdef"; // 16 字节

    private JwtUtils jwtUtils;

    @BeforeEach
    void setUp() {
        jwtUtils = new JwtUtils();
        ReflectionTestUtils.setField(jwtUtils, "secret", STRONG_SECRET);
        ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", 3_600_000L); // 1 小时
        ReflectionTestUtils.setField(jwtUtils, "refreshTokenExpiration", 86_400_000L); // 1 天
    }

    // ==================== 密钥校验 ====================
    @Nested
    @DisplayName("validateConfiguration - 启动时密钥校验")
    class ValidateConfigurationTests {

        @Test
        @DisplayName("null 密钥 - 启动时应抛 IllegalStateException")
        void nullSecret_shouldThrow() {
            ReflectionTestUtils.setField(jwtUtils, "secret", null);
            assertThrows(IllegalStateException.class, jwtUtils::validateConfiguration);
        }

        @Test
        @DisplayName("空串/空白密钥 - 启动时应抛 IllegalStateException")
        void blankSecret_shouldThrow() {
            ReflectionTestUtils.setField(jwtUtils, "secret", "   ");
            assertThrows(IllegalStateException.class, jwtUtils::validateConfiguration);
        }

        @Test
        @DisplayName("安全长度密钥 - 校验通过，不抛异常")
        void strongSecret_shouldNotThrow() {
            assertDoesNotThrow(jwtUtils::validateConfiguration);
        }
    }

    // ==================== Access Token 生成 ====================
    @Nested
    @DisplayName("generateAccessToken - Access Token 生成")
    class GenerateAccessTokenTests {

        @Test
        @DisplayName("生成的 Token 应可被同密钥解析")
        void generatedToken_shouldBeParseable() {
            String token = jwtUtils.generateAccessToken(100L, "alice", "READER");

            Claims claims = jwtUtils.parseToken(token);
            assertNotNull(claims);
            assertEquals("100", claims.getSubject());
            assertEquals("alice", claims.get("username", String.class));
            assertEquals("READER", claims.get("role", String.class));
        }

        @Test
        @DisplayName("Token 应包含 type=ACCESS 标识")
        void accessToken_shouldContainAccessTypeClaim() {
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            assertEquals(Constants.Token.TOKEN_TYPE_ACCESS, jwtUtils.getTokenType(token));
        }

        @Test
        @DisplayName("Token 应包含唯一 jti（JWT ID）")
        void accessToken_shouldContainUniqueJti() {
            String t1 = jwtUtils.generateAccessToken(1L, "u", "READER");
            String t2 = jwtUtils.generateAccessToken(1L, "u", "READER");
            assertNotEquals(jwtUtils.getJtiFromToken(t1), jwtUtils.getJtiFromToken(t2),
                    "每次生成的 Token 应有不同 jti");
            assertNotNull(jwtUtils.getJtiFromToken(t1));
        }

        @Test
        @DisplayName("getUserIdFromToken 应正确返回 subject 中的 Long")
        void getUserIdFromToken_returnsSubjectAsLong() {
            String token = jwtUtils.generateAccessToken(42L, "u", "READER");
            assertEquals(42L, jwtUtils.getUserIdFromToken(token));
        }

        @Test
        @DisplayName("getUsernameFromToken / getRoleFromToken 应正确返回 claim")
        void getUsernameAndRoleFromToken() {
            String token = jwtUtils.generateAccessToken(1L, "bob", "LIBRARIAN");
            assertEquals("bob", jwtUtils.getUsernameFromToken(token));
            assertEquals("LIBRARIAN", jwtUtils.getRoleFromToken(token));
        }

        @Test
        @DisplayName("getExpirationDateFromToken 应返回非过去的时间")
        void getExpirationDateFromToken_shouldBeFuture() {
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            LocalDateTime exp = jwtUtils.getExpirationDateFromToken(token);
            assertNotNull(exp);
            assertTrue(exp.isAfter(LocalDateTime.now().plusMinutes(50)),
                    "1小时有效期 Token 的过期时间应在 50 分钟之后");
        }
    }

    // ==================== Refresh Token 生成 ====================
    @Nested
    @DisplayName("generateRefreshToken - Refresh Token 生成")
    class GenerateRefreshTokenTests {

        @Test
        @DisplayName("Refresh Token 应包含 type=REFRESH 标识")
        void refreshToken_shouldContainRefreshTypeClaim() {
            String token = jwtUtils.generateRefreshToken(1L, "u");
            assertEquals(Constants.Token.TOKEN_TYPE_REFRESH, jwtUtils.getTokenType(token));
        }

        @Test
        @DisplayName("Refresh Token 不应包含 role claim")
        void refreshToken_shouldNotContainRoleClaim() {
            String token = jwtUtils.generateRefreshToken(1L, "u");
            Claims claims = jwtUtils.parseToken(token);
            assertNotNull(claims);
            assertNull(claims.get("role"));
        }

        @Test
        @DisplayName("Refresh Token 过期时间应长于 Access Token")
        void refreshToken_shouldExpireLaterThanAccess() {
            String access = jwtUtils.generateAccessToken(1L, "u", "READER");
            String refresh = jwtUtils.generateRefreshToken(1L, "u");

            LocalDateTime accessExp = jwtUtils.getExpirationDateFromToken(access);
            LocalDateTime refreshExp = jwtUtils.getExpirationDateFromToken(refresh);

            assertTrue(refreshExp.isAfter(accessExp),
                    "Refresh Token (1天) 应比 Access Token (1小时) 晚过期");
        }
    }

    // ==================== validateToken ====================
    @Nested
    @DisplayName("validateToken - Token 验证")
    class ValidateTokenTests {

        @Test
        @DisplayName("有效 Token - 返回 true")
        void validToken_shouldReturnTrue() {
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            assertTrue(jwtUtils.validateToken(token));
        }

        @Test
        @DisplayName("null/空 Token - 返回 false（不抛异常）")
        void nullOrEmptyToken_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken(null));
            assertFalse(jwtUtils.validateToken(""));
            assertFalse(jwtUtils.validateToken("   "));
        }

        @Test
        @DisplayName("篡改过的 Token - 返回 false")
        void tamperedToken_shouldReturnFalse() {
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            // 修改 Token 最后一个字符以破坏签名
            char lastChar = token.charAt(token.length() - 1);
            char replacement = lastChar == 'a' ? 'b' : 'a';
            String tampered = token.substring(0, token.length() - 1) + replacement;
            assertFalse(jwtUtils.validateToken(tampered));
        }

        @Test
        @DisplayName("随机垃圾字符串 - 返回 false")
        void garbageToken_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken("not.a.jwt"));
            assertFalse(jwtUtils.validateToken("garbage"));
        }

        @Test
        @DisplayName("过期 Token - 返回 false")
        void expiredToken_shouldReturnFalse() {
            // 设置极短过期时间（已过期）
            ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", -1000L);
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            assertFalse(jwtUtils.validateToken(token));
        }

        @Test
        @DisplayName("用不同密钥签发的 Token - 返回 false")
        void tokenSignedWithDifferentSecret_shouldReturnFalse() {
            // 用密钥A签发
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");

            // 用密钥B重建 JwtUtils
            JwtUtils other = new JwtUtils();
            ReflectionTestUtils.setField(other, "secret",
                    "another-completely-different-secret-key-32-chars");
            ReflectionTestUtils.setField(other, "accessTokenExpiration", 3_600_000L);
            ReflectionTestUtils.setField(other, "refreshTokenExpiration", 86_400_000L);

            assertFalse(other.validateToken(token),
                    "不同密钥签发的 Token 应被拒绝");
        }
    }

    // ==================== parseToken 异常路径 ====================
    @Nested
    @DisplayName("parseToken - 异常路径")
    class ParseTokenErrorTests {

        @Test
        @DisplayName("解析 null/空 Token - 返回 null（不抛异常）")
        void parseNullOrEmpty_returnsNull() {
            assertNull(jwtUtils.parseToken(null));
            assertNull(jwtUtils.parseToken(""));
        }

        @Test
        @DisplayName("解析非法 Token - 返回 null")
        void parseInvalid_returnsNull() {
            assertNull(jwtUtils.parseToken("not.a.valid.jwt"));
            assertNull(jwtUtils.parseToken("garbage"));
        }

        @Test
        @DisplayName("getUserIdFromToken 解析失败 - 抛 IllegalArgumentException")
        void getUserIdFromInvalid_throwsIllegalArgument() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUserIdFromToken("garbage"));
        }

        @Test
        @DisplayName("getTokenType 解析失败 - 抛 IllegalArgumentException")
        void getTokenTypeInvalid_throwsIllegalArgument() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getTokenType("garbage"));
        }
    }

    // ==================== 中等密钥派生路径 ====================
    @Nested
    @DisplayName("密钥派生 - 16-31 字节密钥应通过 SHA-256 派生")
    class KeyDerivationTests {

        @Test
        @DisplayName("16 字节密钥 - Token 生成与验证应正常工作")
        void sixteenByteSecret_shouldWorkViaSha256Derivation() {
            ReflectionTestUtils.setField(jwtUtils, "secret", MEDIUM_SECRET);
            jwtUtils.validateConfiguration(); // 不应抛异常

            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            assertTrue(jwtUtils.validateToken(token));
            assertEquals(1L, jwtUtils.getUserIdFromToken(token));
        }

        @Test
        @DisplayName("短于 16 字节的密钥 - generateAccessToken 应抛 IllegalStateException（防御性）")
        void tooShortSecret_shouldThrow() {
            // <16 字节密钥直接拒绝签发 Token，防御性设计
            JwtUtils tooShort = new JwtUtils();
            ReflectionTestUtils.setField(tooShort, "secret", "short"); // 5 字节
            ReflectionTestUtils.setField(tooShort, "accessTokenExpiration", 3_600_000L);
            ReflectionTestUtils.setField(tooShort, "refreshTokenExpiration", 86_400_000L);

            assertThrows(IllegalStateException.class,
                    () -> tooShort.generateAccessToken(1L, "u", "READER"));
            assertThrows(IllegalStateException.class,
                    () -> tooShort.generateRefreshToken(1L, "u"));
        }
    }

    // ==================== 过期时间配置访问器 ====================
    @Nested
    @DisplayName("过期时间访问器")
    class ExpirationAccessorTests {

        @Test
        @DisplayName("getAccessTokenExpiration / getRefreshTokenExpiration 应返回配置值")
        void getExpiration_shouldReturnConfiguredValue() {
            assertEquals(3_600_000L, jwtUtils.getAccessTokenExpiration());
            assertEquals(86_400_000L, jwtUtils.getRefreshTokenExpiration());
        }

        @Test
        @DisplayName("getAccessExpirationSeconds 应返回秒数（除以 1000）")
        void getAccessExpirationSeconds_shouldDivideBy1000() {
            assertEquals(3_600L, jwtUtils.getAccessExpirationSeconds());
        }
    }
}
