package com.concert.ticketing.global.id;

import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Snowflake 노드 ID 결정.
 *   ticketing.node-id >= 0 이면 그 값을 쓴다 (로컬, 고정 대수 배포).
 *   -1(auto) 이면 기동 시 Redis INCR 로 번호를 받아 1024 로 나눈 나머지를 쓴다.
 *   INCR 은 원자적이라 동시에 뜬 Pod 들도 서로 다른 번호를 받는다 → Deployment 처럼 순번이 없는 환경용.
 *   (1024 대 이상이 동시에 떠 있지 않는 한 겹치지 않는다)
 */
@Configuration
public class SnowflakeConfig {

    private static final Logger log = LoggerFactory.getLogger(SnowflakeConfig.class);

    @Bean
    public SnowflakeIdGenerator snowflakeIdGenerator(@Value("${ticketing.node-id:1}") long configured,
                                                     StringRedisTemplate redis, Clock clock) {
        long nodeId = configured;
        if (configured < 0) {
            Long seq = redis.opsForValue().increment("snowflake:node-seq");
            nodeId = (seq == null ? 0 : seq) % (SnowflakeIdGenerator.MAX_NODE + 1);
            log.info("Snowflake node-id auto assigned: {}", nodeId);
        }
        return new SnowflakeIdGenerator(nodeId, clock);
    }
}
