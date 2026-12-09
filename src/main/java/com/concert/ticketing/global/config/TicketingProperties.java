package com.concert.ticketing.global.config;

import com.concert.ticketing.reservation.application.LockStrategy;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * application.yml 의 ticketing.* 설정을 타입 안전하게 묶는다.
 * 문자열 키로 @Value 를 흩뿌리는 대신 한 곳에서 검증·문서화하기 위함.
 */
@ConfigurationProperties(prefix = "ticketing")
public record TicketingProperties(
        Jwt jwt,
        Reservation reservation,
        Queue queue,
        RateLimit rateLimit,
        Outbox outbox,
        Cache cache
) {
    public record Jwt(String secret, Duration accessTokenTtl, Duration refreshTokenTtl) {}

    public record Reservation(Duration holdTtl, LockStrategy defaultLockStrategy) {}

    public record Queue(boolean enforce, int admitPerTick, Duration activeTokenTtl) {}

    public record RateLimit(int capacity, int refillPerSecond) {}

    public record Outbox(String topic, int batchSize, long pollIntervalMs) {}

    public record Cache(Duration concertTtl) {}
}
