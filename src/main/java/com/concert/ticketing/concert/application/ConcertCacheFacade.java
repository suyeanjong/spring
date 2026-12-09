package com.concert.ticketing.concert.application;

import com.concert.ticketing.global.cache.CacheNames;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.CacheManager;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 2단계 캐시 (면접 문서 SD-099, REDIS-006).
 *
 *   L1: 각 서버 JVM 메모리의 Caffeine — 네트워크 왕복 0, 나노초 단위
 *   L2: Redis (ConcertService.getConcert 의 @Cacheable) — 서버 간 공유, 밀리초 단위
 *   L3: MySQL
 *
 * 예매 오픈 순간 모든 사용자가 같은 공연을 조회하므로, 같은 키 하나에 Redis 요청이 몰리는 "핫 키" 문제가 생긴다.
 * L1 이 대부분을 흡수하면 Redis 까지 가는 요청은 서버 수 × (L1 만료 주기당 1회) 수준으로 줄어든다.
 *
 * L1 의 문제는 서버마다 따로 있다는 것이다. A 서버에서 공연 정보를 고쳐도 B 서버의 L1 에는 옛 값이 남는다.
 * 그래서 수정이 커밋되면 Redis Pub/Sub 채널로 "concertId 가 바뀌었다" 를 방송하고, 모든 서버가 각자의 L1 을 비운다.
 *
 * Pub/Sub 은 "그 순간 구독 중인 서버" 에게만 전달되고 저장되지 않는다(fire-and-forget).
 * 네트워크가 잠깐 끊겨 메시지를 놓친 서버는 옛 값을 계속 들고 있을 수 있으므로, L1 TTL 을 30초로 짧게 두어
 * 최악의 경우에도 30초 뒤에는 맞춰지게 했다. 유실 없는 전달이 필요하면 Redis Streams 나 Kafka 를 쓴다.
 */
@Component
public class ConcertCacheFacade {

    public static final String INVALIDATION_CHANNEL = "cache:invalidate:concert";

    private static final Logger log = LoggerFactory.getLogger(ConcertCacheFacade.class);

    private final Cache<Long, ConcertResponse> local = Caffeine.newBuilder()
            .maximumSize(1_000)
            .expireAfterWrite(Duration.ofSeconds(30))
            .recordStats()
            .build();

    private final ConcertService concertService;
    private final CacheManager cacheManager;
    private final StringRedisTemplate redis;

    public ConcertCacheFacade(ConcertService concertService, CacheManager cacheManager, StringRedisTemplate redis) {
        this.concertService = concertService;
        this.cacheManager = cacheManager;
        this.redis = redis;
    }

    /** L1 → (없으면) L2/DB. Caffeine 의 get(key, loader) 는 같은 키의 동시 미스를 한 번만 로드한다. */
    public ConcertResponse getConcert(Long concertId) {
        return local.get(concertId, concertService::getConcert);
    }

    public ConcertResponse changeTitle(Long concertId, String title) {
        return concertService.changeTitle(concertId, title);
    }

    /** 트랜잭션이 커밋된 뒤에만 실행된다. 롤백되면 호출되지 않는다. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onConcertChanged(ConcertChangedEvent event) {
        var l2 = cacheManager.getCache(CacheNames.CONCERT);
        if (l2 != null) {
            l2.evict(event.concertId());
        }
        redis.convertAndSend(INVALIDATION_CHANNEL, String.valueOf(event.concertId()));
    }

    /** Pub/Sub 구독자(CacheInvalidationConfig)가 호출. 자기 자신이 보낸 메시지도 받으므로 발행한 서버의 L1 도 여기서 비워진다. */
    public void evictLocal(Long concertId) {
        local.invalidate(concertId);
        log.debug("L1 cache evicted: concert={}", concertId);
    }

    public double localHitRate() {
        return local.stats().hitRate();
    }
}
