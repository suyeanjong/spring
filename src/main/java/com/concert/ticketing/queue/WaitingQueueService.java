package com.concert.ticketing.queue;

import com.concert.ticketing.global.config.TicketingProperties;
import com.concert.ticketing.global.error.BusinessException;
import com.concert.ticketing.global.error.ErrorCode;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

/**
 * 예매 오픈 순간의 트래픽을 그대로 DB 로 흘리면 커넥션 풀이 고갈되고 전체가 느려진다.
 * 대기열은 "들어오는 속도" 와 "처리하는 속도" 를 분리하는 버퍼다 (생산자-소비자 + 유량 제어).
 *
 * 자료구조: Redis Sorted Set
 *   - score = 진입 시각(ms) → 먼저 온 사람이 앞 (FIFO)
 *   - ZADD NX: 이미 있으면 순번을 갱신하지 않음 (새로고침해도 뒤로 밀리지 않음)
 *   - ZRANK: O(log N) 으로 내 앞에 몇 명 있는지
 *   - ZPOPMIN: 가장 앞의 N명을 꺼냄
 *
 * 키에 {concertId} 해시태그를 넣어, Redis Cluster 에서도 한 공연의 키들이 같은 슬롯에 모이게 한다
 * (Lua 스크립트가 여러 키를 다루려면 같은 슬롯이어야 함).
 */
@Service
public class WaitingQueueService {

    static final String ACTIVE_CONCERTS = "queue:concerts";

    private final StringRedisTemplate redis;
    private final RedisScript<Long> queueAdmitScript;
    private final TicketingProperties.Queue props;
    private final Clock clock;

    public WaitingQueueService(StringRedisTemplate redis, RedisScript<Long> queueAdmitScript,
                               TicketingProperties properties, Clock clock) {
        this.redis = redis;
        this.queueAdmitScript = queueAdmitScript;
        this.props = properties.queue();
        this.clock = clock;
    }

    public QueueStatus enter(Long concertId, Long memberId) {
        String member = String.valueOf(memberId);
        if (Boolean.TRUE.equals(redis.hasKey(activeKey(concertId, memberId)))) {
            return QueueStatus.active();
        }
        redis.opsForZSet().addIfAbsent(waitingKey(concertId), member, clock.millis());
        redis.opsForSet().add(ACTIVE_CONCERTS, String.valueOf(concertId));
        return status(concertId, memberId);
    }

    public QueueStatus status(Long concertId, Long memberId) {
        if (Boolean.TRUE.equals(redis.hasKey(activeKey(concertId, memberId)))) {
            return QueueStatus.active();
        }
        Long rank = redis.opsForZSet().rank(waitingKey(concertId), String.valueOf(memberId));
        if (rank == null) {
            return QueueStatus.notInQueue();
        }
        // 1초마다 admitPerTick 명씩 입장 → 대략적인 예상 대기 시간
        long etaSeconds = rank / Math.max(1, props.admitPerTick());
        return QueueStatus.waiting(rank + 1, etaSeconds);
    }

    /** 예매 API 진입 전 검사. 입장 토큰이 없으면 거절. */
    public void assertAdmitted(Long concertId, Long memberId) {
        if (!props.enforce()) {
            return;
        }
        if (!Boolean.TRUE.equals(redis.hasKey(activeKey(concertId, memberId)))) {
            throw new BusinessException(ErrorCode.QUEUE_NOT_ADMITTED);
        }
    }

    /** 대기열 앞에서 N명을 꺼내 입장 토큰을 발급 (Lua 로 꺼내기+발급을 원자적으로) */
    public long admit(Long concertId) {
        Long admitted = redis.execute(queueAdmitScript, List.of(waitingKey(concertId)),
                String.valueOf(props.admitPerTick()),
                String.valueOf(props.activeTokenTtl().toSeconds()),
                activeKeyPrefix(concertId));
        return admitted == null ? 0 : admitted;
    }

    public long waitingSize(Long concertId) {
        Long size = redis.opsForZSet().zCard(waitingKey(concertId));
        return size == null ? 0 : size;
    }

    public Set<String> concertsWithQueue() {
        Set<String> members = redis.opsForSet().members(ACTIVE_CONCERTS);
        return members == null ? Set.of() : members;
    }

    static String waitingKey(Long concertId) {
        return "queue:{" + concertId + "}:waiting";
    }

    static String activeKeyPrefix(Long concertId) {
        return "queue:{" + concertId + "}:active:";
    }

    static String activeKey(Long concertId, Long memberId) {
        return activeKeyPrefix(concertId) + memberId;
    }
}
