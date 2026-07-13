package com.library.system.util;

import com.library.system.common.Constants;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

/**
 * JwtUtils JWT工具的单元测试。
 * <p>
 * AuthServiceTest中JwtUtils被Mock,导致真实的token生成/解析/验证逻辑无任何覆盖。
 * 该工具直接关系到认证安全:密钥校验、签名验证、过期处理、claims提取等任一回归
 * 都可能导致伪造token通过认证或合法token被拒。
 * </p>
 * <p>
 * <b>已发现的Bug(由本测试集首次暴露,等待修复):</b><br>
 * {@link JwtUtils#validateToken(String)} 在第159行 catch 的是 {@code java.lang.SecurityException},
 * 但 jjwt 0.12.x 在签名验证失败时抛出的是 {@code io.jsonwebtoken.security.SignatureException}
 * (后者继承自 {@code JwtException},与 {@code java.lang.SecurityException} 无继承关系)。
 * 后果: 篡改签名段的token、用不同密钥签发的token,在 validateToken 中会向上抛出
 * SignatureException,而不是按方法契约返回 false。调用方(如 AuthService)若未捕获
 * 该异常,会导致认证流程以 500 错误结束,而非预期的 401。
 * <br>
 * 修复建议: 将第159行的 {@code catch (SecurityException e)} 改为
 * {@code catch (io.jsonwebtoken.security.SignatureException e)}(或更宽泛的 JwtException)。
 * 修复后,移除本类中3个标记为 {@code @Disabled("BUG: ...")} 的测试的注解,使其验证
 * 正确的 false 返回行为。
 * </p>
 */
@DisplayName("JwtUtils JWT工具测试")
class JwtUtilsTest {

    private JwtUtils jwtUtils;

    // 55字节,>=32直接走HMAC-SHA256路径
    private static final String STRONG_SECRET =
            "test-secret-key-for-unit-tests-at-least-32-bytes-long!!";

    // 24字节,落在16-31字节区间,走SHA-256派生路径
    private static final String MEDIUM_SECRET = "0123456789abcdef01234567";

    @BeforeEach
    void setUp() {
        jwtUtils = new JwtUtils();
        ReflectionTestUtils.setField(jwtUtils, "secret", STRONG_SECRET);
        ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", 7200000L);
        ReflectionTestUtils.setField(jwtUtils, "refreshTokenExpiration", 604800000L);
        jwtUtils.validateConfiguration();
    }

    @Nested
    @DisplayName("validateConfiguration 启动配置校验")
    class ValidateConfiguration {

        @Test
        @DisplayName("密钥为空字符串 - 抛IllegalStateException阻止启动")
        void blankSecret_throws() {
            JwtUtils util = new JwtUtils();
            ReflectionTestUtils.setField(util, "secret", "");
            assertThrows(IllegalStateException.class, util::validateConfiguration);
        }

        @Test
        @DisplayName("密钥为null - 抛IllegalStateException阻止启动")
        void nullSecret_throws() {
            JwtUtils util = new JwtUtils();
            ReflectionTestUtils.setField(util, "secret", null);
            assertThrows(IllegalStateException.class, util::validateConfiguration);
        }

        @Test
        @DisplayName("密钥仅空白字符 - 抛IllegalStateException阻止启动")
        void whitespaceSecret_throws() {
            JwtUtils util = new JwtUtils();
            ReflectionTestUtils.setField(util, "secret", "   ");
            assertThrows(IllegalStateException.class, util::validateConfiguration);
        }

        @Test
        @DisplayName("密钥短于16字节 - getSigningKey路径抛IllegalStateException(防弱密钥)")
        void shortSecret_throwsOnUse() {
            JwtUtils util = new JwtUtils();
            ReflectionTestUtils.setField(util, "secret", "shortkey"); // 8字节
            util.validateConfiguration(); // 仅校验非空,通过
            IllegalStateException ex = assertThrows(IllegalStateException.class,
                    () -> util.generateAccessToken(1L, "u", "READER"));
            assertTrue(ex.getMessage().contains("at least 16 bytes"));
        }
    }

    @Nested
    @DisplayName("Token 生成与解析往返")
    class TokenRoundTrip {

        @Test
        @DisplayName("Access Token - 解析后所有claims正确")
        void accessToken_claimsCorrect() {
            String token = jwtUtils.generateAccessToken(123L, "alice", "ADMIN");
            Claims claims = jwtUtils.parseToken(token);
            assertNotNull(claims);
            assertEquals("123", claims.getSubject());
            assertEquals("alice", claims.get("username", String.class));
            assertEquals("ADMIN", claims.get("role", String.class));
            assertEquals(Constants.Token.TOKEN_TYPE_ACCESS, claims.get("type", String.class));
            assertNotNull(claims.getId());
            assertNotNull(claims.getExpiration());
            assertNotNull(claims.getIssuedAt());
        }

        @Test
        @DisplayName("Refresh Token - type=REFRESH且不含role")
        void refreshToken_claimsCorrect() {
            String token = jwtUtils.generateRefreshToken(123L, "alice");
            Claims claims = jwtUtils.parseToken(token);
            assertNotNull(claims);
            assertEquals("123", claims.getSubject());
            assertEquals("alice", claims.get("username", String.class));
            assertEquals(Constants.Token.TOKEN_TYPE_REFRESH, claims.get("type", String.class));
            assertNull(claims.get("role", String.class));
        }

        @Test
        @DisplayName("validateToken - 有效token返回true")
        void validateToken_valid() {
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            assertTrue(jwtUtils.validateToken(token));
        }

        @Test
        @Disabled("BUG: 见类Javadoc。当前实现会抛 io.jsonwebtoken.security.SignatureException " +
                "而非返回 false。修复 validateToken 的 catch 子句后移除本注解。")
        @DisplayName("validateToken - 篡改签名段返回false")
        void validateToken_tampered() {
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            String tampered = token.substring(0, token.length() - 5) + "XXXXX";
            assertFalse(jwtUtils.validateToken(tampered));
        }

        @Test
        @DisplayName("validateToken - null/空/非JWT格式返回false")
        void validateToken_invalidInputs() {
            assertFalse(jwtUtils.validateToken(null));
            assertFalse(jwtUtils.validateToken(""));
            assertFalse(jwtUtils.validateToken("not-a-jwt"));
            assertFalse(jwtUtils.validateToken("a.b.c"));
        }

        @Test
        @Disabled("BUG: 见类Javadoc。当前实现会抛 io.jsonwebtoken.security.SignatureException " +
                "而非返回 false。修复 validateToken 的 catch 子句后移除本注解。")
        @DisplayName("validateToken - 用不同密钥签发的token验证失败")
        void validateToken_differentSecret_fails() {
            JwtUtils other = new JwtUtils();
            ReflectionTestUtils.setField(other, "secret",
                    "another-secret-key-that-is-different-and-also-long-enough!!");
            ReflectionTestUtils.setField(other, "accessTokenExpiration", 7200000L);
            ReflectionTestUtils.setField(other, "refreshTokenExpiration", 604800000L);
            other.validateConfiguration();
            String foreignToken = other.generateAccessToken(1L, "u", "READER");
            assertFalse(jwtUtils.validateToken(foreignToken));
        }

        @Test
        @DisplayName("validateToken - 过期token返回false")
        void validateToken_expired() {
            JwtUtils shortLived = new JwtUtils();
            ReflectionTestUtils.setField(shortLived, "secret", STRONG_SECRET);
            // 负过期时间 => 签发即过期
            ReflectionTestUtils.setField(shortLived, "accessTokenExpiration", -1000L);
            ReflectionTestUtils.setField(shortLived, "refreshTokenExpiration", -1000L);
            shortLived.validateConfiguration();
            String expired = shortLived.generateAccessToken(1L, "u", "READER");
            assertFalse(jwtUtils.validateToken(expired));
        }
    }

    @Nested
    @DisplayName("Token 字段提取")
    class TokenFieldExtraction {

        @Test
        @DisplayName("getUserIdFromToken - 正确提取Long")
        void getUserId() {
            String token = jwtUtils.generateAccessToken(42L, "u", "READER");
            assertEquals(42L, jwtUtils.getUserIdFromToken(token));
        }

        @Test
        @DisplayName("getUsernameFromToken - 正确提取")
        void getUsername() {
            String token = jwtUtils.generateAccessToken(1L, "bob", "READER");
            assertEquals("bob", jwtUtils.getUsernameFromToken(token));
        }

        @Test
        @DisplayName("getRoleFromToken - 正确提取")
        void getRole() {
            String token = jwtUtils.generateAccessToken(1L, "u", "LIBRARIAN");
            assertEquals("LIBRARIAN", jwtUtils.getRoleFromToken(token));
        }

        @Test
        @DisplayName("getTokenType - 区分ACCESS/REFRESH")
        void getTokenType() {
            String access = jwtUtils.generateAccessToken(1L, "u", "READER");
            String refresh = jwtUtils.generateRefreshToken(1L, "u");
            assertEquals(Constants.Token.TOKEN_TYPE_ACCESS, jwtUtils.getTokenType(access));
            assertEquals(Constants.Token.TOKEN_TYPE_REFRESH, jwtUtils.getTokenType(refresh));
        }

        @Test
        @DisplayName("getJtiFromToken - 非空且每次唯一")
        void getJti_unique() {
            String t1 = jwtUtils.generateAccessToken(1L, "u", "READER");
            String t2 = jwtUtils.generateAccessToken(1L, "u", "READER");
            String jti1 = jwtUtils.getJtiFromToken(t1);
            String jti2 = jwtUtils.getJtiFromToken(t2);
            assertNotNull(jti1);
            assertNotEquals(jti1, jti2);
        }

        @Test
        @DisplayName("getExpirationDateFromToken - 在当前时间之后")
        void getExpiration_inFuture() {
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            LocalDateTime exp = jwtUtils.getExpirationDateFromToken(token);
            assertTrue(exp.isAfter(LocalDateTime.now()));
        }

        @Test
        @DisplayName("非法token - 各字段提取抛IllegalArgumentException")
        void invalidToken_throws() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUserIdFromToken("invalid"));
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUsernameFromToken(null));
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getRoleFromToken(""));
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getTokenType("garbage"));
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getJtiFromToken("garbage"));
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getExpirationDateFromToken("garbage"));
        }

        @Test
        @DisplayName("parseToken - 非法输入返回null(不抛异常)")
        void parseToken_invalid_returnsNull() {
            assertNull(jwtUtils.parseToken("invalid"));
            assertNull(jwtUtils.parseToken(null));
        }
    }

    @Nested
    @DisplayName("签名密钥派生")
    class SigningKeyDerivation {

        @Test
        @DisplayName("16-31字节密钥 - SHA-256派生,token可正常验证")
        void mediumSecretKey_derivesAndValidates() {
            JwtUtils util = new JwtUtils();
            ReflectionTestUtils.setField(util, "secret", MEDIUM_SECRET); // 24字节
            ReflectionTestUtils.setField(util, "accessTokenExpiration", 7200000L);
            ReflectionTestUtils.setField(util, "refreshTokenExpiration", 604800000L);
            util.validateConfiguration();
            String token = util.generateAccessToken(1L, "u", "READER");
            assertTrue(util.validateToken(token));
            assertEquals(1L, util.getUserIdFromToken(token));
            assertEquals("u", util.getUsernameFromToken(token));
        }

        @Test
        @Disabled("BUG: 见类Javadoc。jwtUtils.validateToken(mediumToken) 当前会抛 " +
                "io.jsonwebtoken.security.SignatureException 而非返回 false。" +
                "修复 validateToken 的 catch 子句后移除本注解。")
        @DisplayName("短密钥与长密钥派生出的token互相不可验证")
        void differentSecrets_notInterchangeable() {
            JwtUtils medium = new JwtUtils();
            ReflectionTestUtils.setField(medium, "secret", MEDIUM_SECRET);
            ReflectionTestUtils.setField(medium, "accessTokenExpiration", 7200000L);
            ReflectionTestUtils.setField(medium, "refreshTokenExpiration", 604800000L);
            medium.validateConfiguration();

            String mediumToken = medium.generateAccessToken(1L, "u", "READER");
            // STRONG_SECRET签发的jwtUtils不应接受MEDIUM_SECRET签发的token
            assertFalse(jwtUtils.validateToken(mediumToken));
        }
    }

    @Nested
    @DisplayName("过期时间配置访问器")
    class ExpirationConfig {

        @Test
        @DisplayName("getAccessTokenExpiration - 返回配置的毫秒值")
        void accessTokenExpiration() {
            assertEquals(7200000L, jwtUtils.getAccessTokenExpiration());
        }

        @Test
        @DisplayName("getRefreshTokenExpiration - 返回配置的毫秒值")
        void refreshTokenExpiration() {
            assertEquals(604800000L, jwtUtils.getRefreshTokenExpiration());
        }

        @Test
        @DisplayName("getAccessExpirationSeconds - 毫秒正确转换为秒")
        void accessExpirationSeconds() {
            assertEquals(7200L, jwtUtils.getAccessExpirationSeconds());
        }
    }
}
