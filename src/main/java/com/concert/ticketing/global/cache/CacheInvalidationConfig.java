package com.concert.ticketing.global.cache;

import com.concert.ticketing.concert.application.ConcertCacheFacade;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

/**
 * Redis Pub/Sub 구독. 모든 서버 인스턴스가 같은 채널을 구독하고, 메시지를 받으면 자기 L1 캐시를 비운다.
 */
@Configuration
public class CacheInvalidationConfig {

    private static final Logger log = LoggerFactory.getLogger(CacheInvalidationConfig.class);

    @Bean
    public RedisMessageListenerContainer cacheInvalidationListener(RedisConnectionFactory connectionFactory,
                                                                    ConcertCacheFacade facade,
                                                                    MeterRegistry meterRegistry) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener((message, pattern) -> {
            try {
                facade.evictLocal(Long.valueOf(new String(message.getBody())));
            } catch (NumberFormatException e) {
                log.warn("invalid invalidation message: {}", new String(message.getBody()));
            }
        }, new ChannelTopic(ConcertCacheFacade.INVALIDATION_CHANNEL));

        Gauge.builder("ticketing.cache.l1.hit.rate", facade, ConcertCacheFacade::localHitRate)
                .description("공연 L1(Caffeine) 캐시 적중률")
                .register(meterRegistry);
        return container;
    }
}
