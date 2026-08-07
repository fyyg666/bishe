package com.library.system.util;

import com.library.system.base.BaseTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JWT 工具单元测试。
 *
 * 覆盖动机：JwtUtils 是认证体系核心，承担 Access/Refresh 双 Token 的生成、签名、
 * 解析与校验。此前的 AuthServiceTest 仅以 @Mock 替换它，真实签名/解析/过期/篡改
 * 路径从未被执行——这是认证回归的最高风险点。本测试通过 ReflectionTestUtils
 * 注入 @Value 字段，避免启动 Spring 上下文，保持确定性与隔离性。
 */
@DisplayName("JwtUtils 令牌工具测试")
class JwtUtilsTest extends BaseTest {

    private static final String STRONG_SECRET =
            "super-secret-jwt-key-for-unit-testing-1234567890"; // >32 bytes -> direct HMAC key

    private JwtUtils jwtUtils;

    @BeforeEach
    void setUp() {
        jwtUtils = new JwtUtils();
        ReflectionTestUtils.setField(jwtUtils, "secret", STRONG_SECRET);
        ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", 7200000L);
        ReflectionTestUtils.setField(jwtUtils, "refreshTokenExpiration", 604800000L);
    }

    @Nested
    @DisplayName("validateConfiguration 启动校验")
    class ValidateConfiguration {

        @Test
        void nullSecret_shouldThrow() {
            ReflectionTestUtils.setField(jwtUtils, "secret", null);
            assertThrows(IllegalStateException.class, jwtUtils::validateConfiguration);
        }

        @Test
        void blankSecret_shouldThrow() {
            ReflectionTestUtils.setField(jwtUtils, "secret", "   ");
            assertThrows(IllegalStateException.class, jwtUtils::validateConfiguration);
        }

        @Test
        void validSecret_shouldNotThrow() {
            assertDoesNotThrow(jwtUtils::validateConfiguration);
        }
    }

    @Nested
    @DisplayName("签名密钥派生 getSigningKey")
    class SigningKeyDerivation {

        @Test
        void secretShorterThan16Bytes_shouldThrowOnGenerate() {
            // validateConfiguration 仅对 <32 字节告警不抛错，但 getSigningKey 要求 >=16 字节
            ReflectionTestUtils.setField(jwtUtils, "secret", "short"); // 5 bytes
            assertDoesNotThrow(jwtUtils::validateConfiguration);
            assertThrows(IllegalStateException.class,
                    () -> jwtUtils.generateAccessToken(1L, "u", "READER"));
        }

        @Test
        void secretBetween16And31Bytes_shouldDeriveViaSha256AndWork() {
            ReflectionTestUtils.setField(jwtUtils, "secret", "this-is-16-bytes"); // 16 bytes
            String token = jwtUtils.generateAccessToken(1L, "u", "READER");
            assertTrue(jwtUtils.validateToken(token));
        }
    }

    @Nested
    @DisplayName("Access Token 生成与解析")
    class AccessTokenRoundTrip {

        @Test
        void generateAndParse_shouldRoundTripAllClaims() {
            String token = jwtUtils.generateAccessToken(42L, "alice", "ADMIN");

            assertTrue(jwtUtils.validateToken(token));
            assertEquals(42L, jwtUtils.getUserIdFromToken(token));
            assertEquals("alice", jwtUtils.getUsernameFromToken(token));
            assertEquals("ADMIN", jwtUtils.getRoleFromToken(token));
            assertEquals("ACCESS", jwtUtils.getTokenType(token));
            assertNotNull(jwtUtils.getJtiFromToken(token));
            assertNotNull(jwtUtils.getExpirationDateFromToken(token));
        }

        @Test
        void getAccessExpirationSeconds_shouldDivideBy1000() {
            assertEquals(7200L, jwtUtils.getAccessExpirationSeconds());
            assertEquals(7200000L, jwtUtils.getAccessTokenExpiration());
            assertEquals(604800000L, jwtUtils.getRefreshTokenExpiration());
        }
    }

    @Nested
    @DisplayName("Refresh Token")
    class RefreshToken {

        @Test
        void generateRefreshToken_shouldHaveRefreshTypeAndNoRole() {
            String token = jwtUtils.generateRefreshToken(7L, "bob");

            assertTrue(jwtUtils.validateToken(token));
            assertEquals(7L, jwtUtils.getUserIdFromToken(token));
            assertEquals("bob", jwtUtils.getUsernameFromToken(token));
            assertEquals("REFRESH", jwtUtils.getTokenType(token));
            // refresh token 不携带 role 声明
            assertNull(jwtUtils.getRoleFromToken(token));
        }
    }

    @Nested
    @DisplayName("validateToken 失败路径")
    class ValidateTokenFailures {

        @Test
        void tamperedToken_shouldReturnFalse() {
            String token = jwtUtils.generateAccessToken(1L, "alice", "ADMIN");
            String tampered = token + "tamper";

            assertFalse(jwtUtils.validateToken(tampered));
        }

        @Test
        void expiredToken_shouldReturnFalse() {
            // 负过期时间 -> 签发即过期，确定性无需 sleep
            ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", -1000L);
            String token = jwtUtils.generateAccessToken(1L, "alice", "ADMIN");

            assertFalse(jwtUtils.validateToken(token));
        }

        @Test
        void nullToken_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken(null));
        }

        @Test
        void emptyToken_shouldReturnFalse() {
            assertFalse(jwtUtils.validateToken(""));
        }
    }

    @Nested
    @DisplayName("解析失败时的提取行为")
    class ExtractionOnInvalidToken {

        @Test
        void invalidToken_shouldReturnNullFromParseToken() {
            assertNull(jwtUtils.parseToken("not.a.jwt"));
        }

        @Test
        void getUserIdFromInvalidToken_shouldThrowIllegalArgument() {
            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUserIdFromToken("garbage"));
        }

        @Test
        void getUsernameFromExpiredToken_shouldThrowIllegalArgument() {
            ReflectionTestUtils.setField(jwtUtils, "accessTokenExpiration", -1000L);
            String token = jwtUtils.generateAccessToken(1L, "alice", "ADMIN");

            assertThrows(IllegalArgumentException.class,
                    () -> jwtUtils.getUsernameFromToken(token));
        }
    }
}
