package com.concert.ticketing.global.cache;

import com.concert.ticketing.concert.application.ConcertResponse;
import com.concert.ticketing.global.config.TicketingProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.cache.RedisCacheManagerBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.serializer.Jackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import org.springframework.data.redis.serializer.StringRedisSerializer;

/**
 * 캐시 값은 JDK 직렬화 대신 JSON 으로 저장한다.
 * JDK 직렬화는 클래스 구조가 바뀌면 역직렬화가 깨지고 redis-cli 로 내용을 볼 수도 없다.
 * 캐시마다 값 타입을 고정한 직렬화기를 써서 @class 같은 타입 정보 없이도 안전하게 복원한다.
 */
@Configuration
public class CacheConfig {

    @Bean
    public RedisCacheManagerBuilderCustomizer redisCacheCustomizer(ObjectMapper objectMapper,
                                                                   TicketingProperties properties) {
        return builder -> builder.withCacheConfiguration(CacheNames.CONCERT,
                RedisCacheConfiguration.defaultCacheConfig()
                        .entryTtl(properties.cache().concertTtl())
                        .disableCachingNullValues()
                        .prefixCacheNameWith("cache:")
                        .serializeKeysWith(SerializationPair.fromSerializer(new StringRedisSerializer()))
                        .serializeValuesWith(SerializationPair.fromSerializer(
                                new Jackson2JsonRedisSerializer<>(objectMapper, ConcertResponse.class))));
    }
}
