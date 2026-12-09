package com.concert.ticketing.global.ratelimit;

import com.concert.ticketing.global.config.TicketingProperties;
import com.concert.ticketing.global.metrics.TicketingMetrics;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

/**
 * 레이트 리밋 필터를 Spring Security 필터 체인(-100)보다 먼저 실행되게 등록한다.
 * 인증(JWT 파싱, Redis 블랙리스트 조회)보다 앞에서 걸러야 공격 트래픽이 뒤쪽 자원을 쓰지 않는다.
 */
@Configuration
@ConditionalOnProperty(prefix = "ticketing.rate-limit", name = "enabled", havingValue = "true", matchIfMissing = true)
public class RateLimitConfig {

    @Bean
    @SuppressWarnings("rawtypes")
    public FilterRegistrationBean<RateLimitFilter> rateLimitFilter(StringRedisTemplate redis,
                                                                   RedisScript<List> tokenBucketScript,
                                                                   TicketingProperties properties,
                                                                   TicketingMetrics metrics) {
        FilterRegistrationBean<RateLimitFilter> bean = new FilterRegistrationBean<>(
                new RateLimitFilter(redis, tokenBucketScript, properties, metrics));
        bean.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        bean.addUrlPatterns("/api/*");
        return bean;
    }
}
