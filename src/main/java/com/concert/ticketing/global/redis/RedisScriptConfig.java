package com.concert.ticketing.global.redis;

import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.script.RedisScript;

/**
 * Lua 스크립트는 Redis 안에서 다른 명령에 끼어들 틈 없이 한 번에 실행된다(싱글 스레드 이벤트 루프).
 * "확인하고 → 쓰기" 처럼 두 단계로 나뉘면 경쟁 조건이 생기는 로직을 원자적으로 만들 때 쓴다.
 * 스크립트 원문은 src/main/resources/scripts/*.lua
 */
@Configuration
public class RedisScriptConfig {

    @Bean
    public RedisScript<Long> lockReleaseScript() {
        return RedisScript.of(new ClassPathResource("scripts/lock_release.lua"), Long.class);
    }

    @Bean
    @SuppressWarnings("rawtypes")
    public RedisScript<List> tokenBucketScript() {
        return RedisScript.of(new ClassPathResource("scripts/token_bucket.lua"), List.class);
    }

    @Bean
    public RedisScript<Long> couponIssueScript() {
        return RedisScript.of(new ClassPathResource("scripts/coupon_issue.lua"), Long.class);
    }

    @Bean
    public RedisScript<Long> queueAdmitScript() {
        return RedisScript.of(new ClassPathResource("scripts/queue_admit.lua"), Long.class);
    }
}
