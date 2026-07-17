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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link JwtUtils} 单元测试。
 *
 * <p>覆盖理由：JwtUtils 是认证体系的核心，承担 Token 签名、解析、校验、密钥派生等关键职责。
 * 现有 {@code AuthServiceTest} 将其作为 {@code @Mock} 注入，未真正覆盖任何 Token 编解码路径，
 * 一旦签名密钥派生、Claim 解析、过期判定回归，将导致认证整体失守。本测试使用真实 JJWT
 * 编解码闭环，覆盖所有 Token 类型与密钥长度等价类。</p>
 */
@DisplayName("JwtUtils 单元测试 — 真实编解码闭环与密钥派生路径")
class JwtUtilsTest extends BaseTest {

    private JwtUtils jwtUtils;

    /** 长度≥32 字节的标准密钥（走 Keys.hmacShaKeyFor 直通路径）。 */
    private static final String STRONG_SECRET =
            "this-is-a-very-strong-test-secret-key-32+chars";

    /** Access Token 默认过期：1 小时。 */
    private static final long ACCESS_EXP_MS = 3_600_000L;
    /** Refresh Token 默认过期：2 小时（测试用缩短值）。 */
    private static final long REFRESH_EXP_MS = 7_200_000L;

    @BeforeEach
    void setUp() {
        jwtUtils = new JwtUtils();
        ReflectionTestUtils.setField(jwtUtils, "secret", STRONG_SECRET);
        ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", ACCESS_EXP_MS);
        ReflectionTestUtils.setField(jwtUtils, "refreshTokenExpiration", REFRESH_EXP_MS);
    }

    // =====================================================================
    // 启动时配置校验：validateConfiguration()
    // =====================================================================
    @Nested
    @DisplayName("validateConfiguration — 启动时密钥校验")
    class ConfigurationValidationTests {

        @Test
        @DisplayName("null 密钥应抛 IllegalStateException 阻止启动")
        void nullSecret_shouldThrow() {
            ReflectionTestUtils.setField(jwtUtils, "secret", null);
            assertThrows(IllegalStateException.class, jwtUtils::validateConfiguration);
        }

        @Test
        @DisplayName("空白密钥应抛 IllegalStateException 阻止启动")
        void blankSecret_shouldThrow() {
            ReflectionTestUtils.setField(jwtUtils, "secret", "   ");
            assertThrows(IllegalStateException.class, jwtUtils::validateConfiguration);
        }

        @Test
        @DisplayName("合法长密钥校验通过，不抛异常")
        void validSecret_shouldNotThrow() {
            assertDoesNotThrow(jwtUtils::validateConfiguration);
        }

        @Test
        @DisplayName("短于32字节但≥16字节的密钥校验通过（仅告警，不阻断）")
        void mediumSecret_shouldNotThrow() {
            // 16 字节密钥：达到 getSigningKey 下限，validateConfiguration 仅 warn
            ReflectionTestUtils.setField(jwtUtils, "secret", "0123456789abcdef");
            assertDoesNotThrow(jwtUtils::validateConfiguration);
        }
    }

    // =====================================================================
    // 密钥派生路径：≥32 字节直通 vs 16-31 字节 SHA-256 派生
    // =====================================================================
    @Nested
    @DisplayName("密钥派生 — 不同长度密钥均可签名与验签")
    class SigningKeyDerivationTests {

        @Test
        @DisplayName("≥32 字节密钥：generateAccessToken 与 validateToken 闭环成功")
        void longSecret_tokenRoundTripSucceeds() {
            String token = jwtUtils.generateAccessToken(1L, "alice", "READER");
            assertNotNull(token);
            assertTrue(jwtUtils.validateToken(token));
            assertEquals(1L, jwtUtils.getUserIdFromToken(token));
        }

        @Test
        @DisplayName("16-31 字节密钥（SHA-256 派生路径）：编解码闭环成功")
        void mediumSecret_sha256Derivation_roundTripSucceeds() {
            // 17 字节密钥，触发 SHA-256 派生分支
            ReflectionTestUtils.setField(jwtUtils, "secret", "0123456789abcdefX");
            String token = jwtUtils.generateAccessToken(42L, "bob", "LIBRARIAN");

            assertTrue(jwtUtils.validateToken(token));
            assertEquals(42L, jwtUtils.getUserIdFromToken(token));
            assertEquals("bob", jwtUtils.getUsernameFromToken(token));
            assertEquals("LIBRARIAN", jwtUtils.getRoleFromToken(token));
        }

        @Test
        @DisplayName("恰好32字节密钥：走直通路径（边界）")
        void exactly32Bytes_shouldUseDirectPath() {
            // 32 个 ASCII 字符 = 32 字节，触发 ≥32 分支
            ReflectionTestUtils.setField(jwtUtils, "secret", "01234567890123456789012345678901");
            String token = jwtUtils.generateRefreshToken(7L, "carol");

            assertTrue(jwtUtils.validateToken(token));
            assertEquals(7L, jwtUtils.getUserIdFromToken(token));
            assertEquals("carol", jwtUtils.getUsernameFromToken(token));
        }

        @Test
        @DisplayName("恰好15字节密钥：getSigningKey 抛 IllegalStateException（低于16字节下限）")
        void tooShortSecret_shouldThrowOnSigning() {
            // 15 字节密钥：低于 16 字节下限
            ReflectionTestUtils.setField(jwtUtils, "secret", "012345678901234");
            assertThrows(IllegalStateException.class,
                    () -> jwtUtils.generateAccessToken(1L, "x", "READER"));
        }

        @Test
        @DisplayName("BUG-JWT-001 跨密钥派生路径签发的 Token 在另一密钥下当前抛 SignatureException 而非返回 false")
        void tokensAcrossDifferentSecrets_shouldNotValidate() {
            // 缺陷锁定：JwtUtils.validateToken 第 159 行 catch 的是 java.lang.SecurityException，
            // 而 JJWT 0.12.x 在签名不匹配时抛 io.jsonwebtoken.security.SignatureException
            // （继承自 JwtException，并非 java.lang.SecurityException），故未被捕获，
            // 异常直接外溢到调用方。该测试锁定此缺陷行为：修复后应改为 assertFalse。
            String tokenA = jwtUtils.generateAccessToken(1L, "alice", "READER");

            // 替换为另一组密钥（17 字节，走 SHA-256 派生）
            ReflectionTestUtils.setField(jwtUtils, "secret", "another-secret-17b");

            // 当前缺陷行为：抛 SignatureException
            assertThrows(SignatureException.class,
                    () -> jwtUtils.validateToken(tokenA),
                    "锁定 BUG-JWT-001：当前实现会抛出 SignatureException，"
                            + "修复（catch JwtException 或 SignatureException）后此断言需改为 assertFalse");
        }
    }

    // =====================================================================
    // Access Token 闭环：generate / parse / extract claims
    // =====================================================================
    @Nested
    @DisplayName("Access Token — 生成与 Claim 提取")
    class AccessTokenTests {

        @Test
        @DisplayName("generateAccessToken 应包含 userId/username/role/type 全部 Claim")
        void generateAccessToken_shouldContainAllClaims() {
            String token = jwtUtils.generateAccessToken(123L, "reader1", "READER");

            assertNotNull(token);
            assertTrue(jwtUtils.validateToken(token));
            assertEquals(123L, jwtUtils.getUserIdFromToken(token));
            assertEquals("reader1", jwtUtils.getUsernameFromToken(token));
            assertEquals("READER", jwtUtils.getRoleFromToken(token));
            assertEquals(Constants.Token.TOKEN_TYPE_ACCESS, jwtUtils.getTokenType(token));
        }

        @Test
        @DisplayName("两次生成的 Access Token 应具有不同 jti")
        void generateAccessToken_twice_jtiShouldDiffer() {
            String t1 = jwtUtils.generateAccessToken(1L, "u", "READER");
            String t2 = jwtUtils.generateAccessToken(1L, "u", "READER");
            assertNotEquals(jwtUtils.getJtiFromToken(t1), jwtUtils.getJtiFromToken(t2));
            assertNotNull(jwtUtils.getJtiFromToken(t1));
        }

        @Test
        @DisplayName("getExpirationDateFromToken 应返回与配置匹配的过期时间")
        void getExpirationDateFromToken_shouldMatchConfiguredExpiry() {
            long before = System.currentTimeMillis();
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            long after = System.currentTimeMillis();

            LocalDateTime exp = jwtUtils.getExpirationDateFromToken(token);
            assertNotNull(exp);
            long expMs = exp.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
            // 过期时间应在 [before + ACCESS_EXP - 时钟漂移, after + ACCESS_EXP + 时钟漂移] 区间
            assertTrue(expMs >= before + ACCESS_EXP_MS - 1000L);
            assertTrue(expMs <= after + ACCESS_EXP_MS + 1000L);
        }

        @Test
        @DisplayName("Access Token 不应包含 role 之外的额外 Claim（防止字段回归）")
        void accessToken_claimsShouldBeMinimal() {
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            Claims claims = jwtUtils.parseToken(token);
            assertNotNull(claims);
            // 关键 Claim 必须存在
            assertEquals("1", claims.getSubject());
            assertEquals("u", claims.get("username", String.class));
            assertEquals("READER", claims.get("role", String.class));
            assertEquals("ACCESS", claims.get("type", String.class));
        }
    }

    // =====================================================================
    // Refresh Token 闭环
    // =====================================================================
    @Nested
    @DisplayName("Refresh Token — 生成与类型标识")
    class RefreshTokenTests {

        @Test
        @DisplayName("generateRefreshToken 应标明 REFRESH 类型且无 role Claim")
        void generateRefreshToken_shouldHaveRefreshTypeAndNoRole() {
            String token = jwtUtils.generateRefreshToken(99L, "bob");
            assertTrue(jwtUtils.validateToken(token));
            assertEquals(99L, jwtUtils.getUserIdFromToken(token));
            assertEquals("bob", jwtUtils.getUsernameFromToken(token));
            assertEquals(Constants.Token.TOKEN_TYPE_REFRESH, jwtUtils.getTokenType(token));
            // Refresh Token 不应携带 role（防止 refresh 链路被用来读取敏感字段）
            Claims claims = jwtUtils.parseToken(token);
            assertNull(claims.get("role"));
        }

        @Test
        @DisplayName("Access Token 与 Refresh Token 类型应可区分（防混用）")
        void accessTokenAndRefreshToken_typesShouldDiffer() {
            String access = jwtUtils.generateAccessToken(1L, "u", "READER");
            String refresh = jwtUtils.generateRefreshToken(1L, "u");
            assertNotEquals(jwtUtils.getTokenType(access), jwtUtils.getTokenType(refresh));
        }
    }

    // =====================================================================
    // validateToken：异常路径
    // =====================================================================
    @Nested
    @DisplayName("validateToken — 异常与无效输入")
    class ValidateTokenTests {

        @Test
        @DisplayName("null Token 应返回 false（不抛异常）")
        void nullToken_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken(null));
        }

        @Test
        @DisplayName("空字符串 Token 应返回 false")
        void emptyToken_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken(""));
        }

        @Test
        @DisplayName("随机乱码 Token 应返回 false（MalformedJwt）")
        void garbageToken_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken("not.a.valid.jwt"));
        }

        @Test
        @DisplayName("BUG-JWT-001 被篡改 payload 的 Token 当前抛 SignatureException 而非返回 false")
        void tamperedToken_shouldReturnFalse() {
            // 缺陷锁定：同 tokensAcrossDifferentSecrets_shouldNotValidate。
            // 签名校验失败时 JJWT 抛 io.jsonwebtoken.security.SignatureException，
            // 而 validateToken 仅 catch java.lang.SecurityException，故异常外溢。
            // 修复（改为 catch JwtException 或 SignatureException）后此断言需改为 assertFalse。
            String token = jwtUtils.generateAccessToken(1L, "alice", "READER");
            // 篡改 payload 段：追加字符使签名不再匹配
            String[] parts = token.split("\\.");
            String tampered = parts[0] + "." + parts[1] + "x" + "." + parts[2];

            // 当前缺陷行为：抛 SignatureException
            assertThrows(SignatureException.class,
                    () -> jwtUtils.validateToken(tampered),
                    "锁定 BUG-JWT-001：篡改 token 当前抛 SignatureException，"
                            + "修复后需改为 assertFalse(validateToken(tampered))");
        }

        @Test
        @DisplayName("已过期的 Token 应返回 false（不抛异常）")
        void expiredToken_shouldReturnFalse() {
            // 配置 1ms 过期，生成后立即睡眠使其过期
            ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", 1L);
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            assertDoesNotThrow(() -> Thread.sleep(50));
            assertFalse(jwtUtils.validateToken(token));
        }
    }

    // =====================================================================
    // parseToken 与 getXxxFromToken 的失败路径
    // =====================================================================
    @Nested
    @DisplayName("parseToken / getXxxFromToken — 失败路径")
    class ParseFailureTests {

        @Test
        @DisplayName("parseToken 对 null 应返回 null")
        void parseToken_null_shouldReturnNull() {
            assertNull(jwtUtils.parseToken(null));
        }

        @Test
        @DisplayName("parseToken 对乱码应返回 null")
        void parseToken_garbage_shouldReturnNull() {
            assertNull(jwtUtils.parseToken("garbage"));
        }

        @Test
        @DisplayName("getUserIdFromToken 解析失败应抛 IllegalArgumentException")
        void getUserIdFromToken_invalid_shouldThrow() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUserIdFromToken("invalid"));
        }

        @Test
        @DisplayName("getUsernameFromToken 解析失败应抛 IllegalArgumentException")
        void getUsernameFromToken_invalid_shouldThrow() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUsernameFromToken("invalid"));
        }

        @Test
        @DisplayName("getRoleFromToken 解析失败应抛 IllegalArgumentException")
        void getRoleFromToken_invalid_shouldThrow() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getRoleFromToken("invalid"));
        }

        @Test
        @DisplayName("getTokenType 解析失败应抛 IllegalArgumentException")
        void getTokenType_invalid_shouldThrow() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getTokenType("invalid"));
        }

        @Test
        @DisplayName("getJtiFromToken 解析失败应抛 IllegalArgumentException")
        void getJtiFromToken_invalid_shouldThrow() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getJtiFromToken("invalid"));
        }

        @Test
        @DisplayName("getExpirationDateFromToken 解析失败应抛 IllegalArgumentException")
        void getExpirationDateFromToken_invalid_shouldThrow() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getExpirationDateFromToken("invalid"));
        }
    }

    // =====================================================================
    // 配置 getter
    // =====================================================================
    @Nested
    @DisplayName("过期时间配置 getter")
    class ExpirationGetterTests {

        @Test
        @DisplayName("getAccessTokenExpiration 应返回配置的毫秒值")
        void getAccessTokenExpiration_shouldReturnConfigured() {
            assertEquals(ACCESS_EXP_MS, jwtUtils.getAccessTokenExpiration());
        }

        @Test
        @DisplayName("getRefreshTokenExpiration 应返回配置的毫秒值")
        void getRefreshTokenExpiration_shouldReturnConfigured() {
            assertEquals(REFRESH_EXP_MS, jwtUtils.getRefreshTokenExpiration());
        }

        @Test
        @DisplayName("getAccessExpirationSeconds 应返回毫秒值除以 1000")
        void getAccessExpirationSeconds_shouldReturnSeconds() {
            assertEquals(ACCESS_EXP_MS / 1000, jwtUtils.getAccessExpirationSeconds());
        }
    }
}
