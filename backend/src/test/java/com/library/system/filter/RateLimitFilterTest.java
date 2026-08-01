package com.library.system.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.library.system.base.BaseTest;
import com.library.system.security.SecurityAuditLogger;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.Semaphore;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * RateLimitFilter 单元测试
 * <p>
 * 重点覆盖 FIXED: P3-Medium 的两处修复：
 * 1. getClientIp() 取 X-Forwarded-For 链首个IP（真实客户端）而非末尾IP（代理）
 * 2. Redis降级路径移除 catch 中的 localRateLimiter.release()，防止信号量过度释放
 */
@DisplayName("RateLimitFilter 单元测试")
class RateLimitFilterTest extends BaseTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private SecurityAuditLogger securityAuditLogger;

    @InjectMocks
    private RateLimitFilter rateLimitFilter;

    @Mock
    private HttpServletRequest request;

    @Mock
    private HttpServletResponse response;

    @Mock
    private FilterChain filterChain;

    private Method getClientIpMethod;

    @BeforeEach
    void setUpFilter() throws Exception {
        // 启用限流并设置必要配置（@Value 在非Spring环境下需手动注入）
        ReflectionTestUtils.setField(rateLimitFilter, "enabled", true);
        ReflectionTestUtils.setField(rateLimitFilter, "defaultLimit", 60);
        ReflectionTestUtils.setField(rateLimitFilter, "windowSize", 60);
        ReflectionTestUtils.setField(rateLimitFilter, "loginLimit", 5);
        ReflectionTestUtils.setField(rateLimitFilter, "registerLimit", 3);
        ReflectionTestUtils.setField(rateLimitFilter, "heavyLimit", 10);
        ReflectionTestUtils.setField(rateLimitFilter, "heavyWindowSeconds", 600);
        ReflectionTestUtils.setField(rateLimitFilter, "rateLimitPrefix", "rate:");
        // 重置 redisAvailable（每个测试方法独立）
        ReflectionTestUtils.setField(rateLimitFilter, "redisAvailable", true);

        getClientIpMethod = RateLimitFilter.class.getDeclaredMethod("getClientIp", HttpServletRequest.class);
        getClientIpMethod.setAccessible(true);
    }

    private String invokeGetClientIp(HttpServletRequest req) throws Exception {
        return (String) getClientIpMethod.invoke(rateLimitFilter, req);
    }

    @SuppressWarnings("unchecked")
    private void stubRedisToThrow() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(Object[].class)))
                .thenThrow(new RuntimeException("Redis connection refused"));
    }

    @Nested
    @DisplayName("getClientIp - X-Forwarded-For 解析 (FIXED: 取首个IP而非末尾IP)")
    class GetClientIpTests {

        @Test
        @DisplayName("trustProxyHeaders=false - 应使用 RemoteAddr 忽略 X-Forwarded-For")
        void shouldUseRemoteAddrWhenProxyHeadersNotTrusted() throws Exception {
            ReflectionTestUtils.setField(rateLimitFilter, "trustProxyHeaders", false);
            when(request.getRemoteAddr()).thenReturn("192.168.1.100");

            String ip = invokeGetClientIp(request);

            assertEquals("192.168.1.100", ip);
        }

        @Test
        @DisplayName("trustProxyHeaders=true + 单IP X-Forwarded-For - 应返回该IP")
        void shouldReturnSingleForwardedIp() throws Exception {
            ReflectionTestUtils.setField(rateLimitFilter, "trustProxyHeaders", true);
            when(request.getHeader("X-Forwarded-For")).thenReturn("1.2.3.4");

            String ip = invokeGetClientIp(request);

            assertEquals("1.2.3.4", ip);
        }

        @Test
        @DisplayName("FIXED: 多IP链 - 应返回首个IP（真实客户端）而非末尾IP（代理）")
        void shouldReturnFirstIpInForwardedChain_notLast() throws Exception {
            ReflectionTestUtils.setField(rateLimitFilter, "trustProxyHeaders", true);
            // X-Forwarded-For 格式: "客户端IP, 代理1, 代理2"
            // 旧代码错误地取 ips[ips.length-1]（末尾=代理IP）
            // 修复后取 ips[0]（首个=真实客户端IP）
            when(request.getHeader("X-Forwarded-For")).thenReturn("203.0.113.5, 10.0.0.1, 10.0.0.2");

            String ip = invokeGetClientIp(request);

            assertEquals("203.0.113.5", ip,
                    "应返回X-Forwarded-For链中的首个IP（真实客户端），而非末尾IP（代理）");
            assertNotEquals("10.0.0.2", ip, "错误地返回了末尾代理IP（旧bug）");
        }

        @Test
        @DisplayName("多IP链带空格 - 应正确trim首个IP")
        void shouldTrimFirstIpInForwardedChain() throws Exception {
            ReflectionTestUtils.setField(rateLimitFilter, "trustProxyHeaders", true);
            when(request.getHeader("X-Forwarded-For")).thenReturn(" 203.0.113.5 , 10.0.0.1 ");

            String ip = invokeGetClientIp(request);

            assertEquals("203.0.113.5", ip);
        }

        @Test
        @DisplayName("X-Forwarded-For 为空 - 应回退到 RemoteAddr")
        void shouldFallbackToRemoteAddrWhenForwardedForEmpty() throws Exception {
            ReflectionTestUtils.setField(rateLimitFilter, "trustProxyHeaders", true);
            when(request.getHeader("X-Forwarded-For")).thenReturn("");
            when(request.getRemoteAddr()).thenReturn("10.0.0.1");

            String ip = invokeGetClientIp(request);

            assertEquals("10.0.0.1", ip);
        }

        @Test
        @DisplayName("X-Forwarded-For 为 unknown - 应回退到 RemoteAddr")
        void shouldFallbackToRemoteAddrWhenForwardedForUnknown() throws Exception {
            ReflectionTestUtils.setField(rateLimitFilter, "trustProxyHeaders", true);
            when(request.getHeader("X-Forwarded-For")).thenReturn("unknown");
            when(request.getRemoteAddr()).thenReturn("10.0.0.1");

            String ip = invokeGetClientIp(request);

            assertEquals("10.0.0.1", ip);
        }
    }

    @Nested
    @DisplayName("Semaphore 信号量泄漏防护 (FIXED: 移除catch中的release)")
    class SemaphoreLeakPreventionTests {

        @Test
        @DisplayName("Redis异常时 - 信号量permit应正确归还（不泄漏、不过度释放）")
        void shouldNotLeakSemaphorePermitsOnRedisFailure() throws Exception {
            Semaphore semaphore = (Semaphore) ReflectionTestUtils.getField(
                    rateLimitFilter, "localRateLimiter");
            assertNotNull(semaphore, "localRateLimiter 信号量未初始化");
            int initialPermits = semaphore.availablePermits();

            stubRedisToThrow();
            when(request.getRequestURI()).thenReturn("/api/v1/books");
            when(request.getContextPath()).thenReturn("");
            when(request.getRemoteAddr()).thenReturn("1.2.3.4");

            // 直接调用 doFilterInternal（protected，同包可访问）
            rateLimitFilter.doFilterInternal(request, response, filterChain);

            // 降级路径：本地permit获取成功后应放行请求
            verify(filterChain).doFilter(request, response);

            // FIXED: 旧bug在catch中release + finally中release → permit数增加（过度释放）
            // 修复后: 仅finally中release → permit数恢复初始值
            assertEquals(initialPermits, semaphore.availablePermits(),
                    "信号量permit泄漏：Redis异常后permit数应为 " + initialPermits
                            + " 实际为 " + semaphore.availablePermits());
        }

        @Test
        @DisplayName("多次Redis异常 - 信号量permit不应累积泄漏")
        void shouldNotAccumulateSemaphoreLeakAcrossMultipleFailures() throws Exception {
            Semaphore semaphore = (Semaphore) ReflectionTestUtils.getField(
                    rateLimitFilter, "localRateLimiter");
            int initialPermits = semaphore.availablePermits();

            stubRedisToThrow();
            when(request.getRequestURI()).thenReturn("/api/v1/books");
            when(request.getContextPath()).thenReturn("");
            when(request.getRemoteAddr()).thenReturn("1.2.3.4");

            // 连续3次请求触发Redis降级
            for (int i = 0; i < 3; i++) {
                rateLimitFilter.doFilterInternal(request, response, filterChain);
            }

            verify(filterChain, times(3)).doFilter(request, response);

            assertEquals(initialPermits, semaphore.availablePermits(),
                    "3次Redis异常后permit数应保持 " + initialPermits
                            + " 实际为 " + semaphore.availablePermits()
                            + "（存在累积泄漏）");
        }

        @Test
        @DisplayName("Redis正常时 - 不应获取信号量permit（permit数不变）")
        void shouldNotAcquireSemaphoreWhenRedisAvailable() throws Exception {
            Semaphore semaphore = (Semaphore) ReflectionTestUtils.getField(
                    rateLimitFilter, "localRateLimiter");
            int initialPermits = semaphore.availablePermits();

            // Redis 正常返回（计数未超限）
            @SuppressWarnings("unchecked")
            java.util.List<Object> redisResult = java.util.Arrays.asList(1L, 60);
            when(redisTemplate.execute(any(RedisScript.class), anyList(), any(Object[].class)))
                    .thenReturn(redisResult);
            when(request.getRequestURI()).thenReturn("/api/v1/books");
            when(request.getContextPath()).thenReturn("");
            when(request.getRemoteAddr()).thenReturn("1.2.3.4");

            rateLimitFilter.doFilterInternal(request, response, filterChain);

            verify(filterChain).doFilter(request, response);
            // Redis正常时不获取本地permit
            assertEquals(initialPermits, semaphore.availablePermits(),
                    "Redis正常时不应消耗信号量permit");
        }
    }
}
