package com.concert.ticketing.global.ratelimit;

import com.concert.ticketing.global.config.TicketingProperties;
import com.concert.ticketing.global.metrics.TicketingMetrics;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * IP 별 토큰 버킷 레이트 리미터 (알고리즘은 scripts/token_bucket.lua).
 *
 * 토큰 버킷: 버킷에 초당 r 개씩 토큰이 차고(최대 b 개), 요청마다 1개를 꺼낸다.
 *   → 평균 r req/s 를 지키면서 순간적으로 b 개까지의 버스트는 허용한다.
 *   (고정 윈도우 카운터는 윈도우 경계에서 2배가 몰리는 문제가 있고,
 *    슬라이딩 로그는 정확하지만 요청마다 타임스탬프를 저장해 메모리가 크다)
 *
 * 상태를 Redis 에 두므로 서버가 여러 대여도 한 IP 의 한도가 전체에서 공유된다.
 * Redis 장애 시에는 "통과" 시킨다(fail-open): 보호 장치 때문에 서비스 전체가 멈추는 것보다 낫다는 판단.
 * 결제처럼 보호가 더 중요한 곳이라면 fail-closed 를 택할 수도 있다 — 트레이드오프.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

    private final StringRedisTemplate redis;
    @SuppressWarnings("rawtypes")
    private final RedisScript<List> script;
    private final TicketingProperties.RateLimit props;
    private final TicketingMetrics metrics;

    @SuppressWarnings("rawtypes")
    public RateLimitFilter(StringRedisTemplate redis, RedisScript<List> script,
                           TicketingProperties properties, TicketingMetrics metrics) {
        this.redis = redis;
        this.script = script;
        this.props = properties.rateLimit();
        this.metrics = metrics;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String clientKey = "ratelimit:" + clientIp(request);
        long remaining;
        try {
            List<?> result = redis.execute(script, List.of(clientKey),
                    String.valueOf(props.capacity()), String.valueOf(props.refillPerSecond()), "1");
            boolean allowed = result != null && ((Number) result.get(0)).longValue() == 1L;
            remaining = result == null ? 0 : ((Number) result.get(1)).longValue();
            if (!allowed) {
                metrics.rateLimited();
                reject(response);
                return;
            }
        } catch (RuntimeException e) {
            log.warn("rate limiter unavailable, fail-open: {}", e.getMessage());
            remaining = -1;
        }
        response.setHeader("X-RateLimit-Remaining", String.valueOf(remaining));
        chain.doFilter(request, response);
    }

    private void reject(HttpServletResponse response) throws IOException {
        response.setStatus(429);
        response.setHeader("Retry-After", "1");
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("""
                {"title":"TOO_MANY_REQUESTS","status":429,"code":"TOO_MANY_REQUESTS","detail":"요청이 너무 많습니다. 잠시 후 다시 시도해 주세요."}""");
    }

    /**
     * 프록시(로드밸런서) 뒤에서는 remoteAddr 가 프록시 IP 이므로 X-Forwarded-For 의 첫 값을 쓴다.
     * 주의: 이 헤더는 클라이언트가 위조할 수 있으므로, 실서비스에선 신뢰하는 프록시가 덮어쓴 값만 믿어야 한다
     * (server.forward-headers-strategy=native + 프록시 설정).
     */
    private static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
