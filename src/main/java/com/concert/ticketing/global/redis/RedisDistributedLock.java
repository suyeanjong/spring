package com.concert.ticketing.global.redis;

import com.concert.ticketing.global.error.BusinessException;
import com.concert.ticketing.global.error.ErrorCode;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * Redis 단일 노드 기반 분산 락.
 *
 * 획득: SET lock:{key} {token} NX PX {lease}
 *   - NX: 키가 없을 때만 성공 → 한 클라이언트만 성공
 *   - PX: 락을 잡은 서버가 죽어도 lease 가 지나면 자동 해제 → 영원히 잠기는 교착을 방지
 *   - token: 락 소유자 식별값. 해제할 때 "내 락인지" 확인하는 데 쓴다.
 *
 * 해제: lock_release.lua 로 GET 비교 + DEL 을 원자적으로.
 *   그냥 DEL 하면, 내 lease 가 이미 만료되어 다른 서버가 잡은 락을 지워버릴 수 있다.
 *
 * 한계(면접 꼬리 질문): 작업이 lease 보다 오래 걸리면 락이 먼저 풀린다.
 *   → 대안: 워치독으로 lease 연장(Redisson), 펜싱 토큰, 최종 방어선으로 DB 제약/버전 유지.
 *   이 프로젝트는 락 안의 작업도 DB 상태(status) 를 다시 검사하므로 락이 풀려도 이중 판매가 일어나지 않는다.
 */
@Component
public class RedisDistributedLock {

    private static final String PREFIX = "lock:";
    private static final long MAX_BACKOFF_MS = 100;

    private final StringRedisTemplate redis;
    private final RedisScript<Long> lockReleaseScript;

    public RedisDistributedLock(StringRedisTemplate redis, RedisScript<Long> lockReleaseScript) {
        this.redis = redis;
        this.lockReleaseScript = lockReleaseScript;
    }

    /**
     * 락을 waitTime 동안 재시도하며 획득하고, action 실행 후 반드시 해제한다.
     * 주의: 트랜잭션은 반드시 이 메서드 "안쪽" 에서 시작·커밋되어야 한다.
     *       (락 해제 → 커밋 순서가 되면 그 사이에 다른 요청이 커밋 전 데이터를 읽는다)
     */
    public <T> T executeWithLock(String key, Duration waitTime, Duration leaseTime, Supplier<T> action) {
        String lockKey = PREFIX + key;
        String token = UUID.randomUUID().toString();
        if (!acquire(lockKey, token, waitTime, leaseTime)) {
            throw new BusinessException(ErrorCode.LOCK_ACQUISITION_FAILED);
        }
        try {
            return action.get();
        } finally {
            release(lockKey, token);
        }
    }

    /**
     * 기다리지 않고 한 번만 시도한다. 여러 인스턴스 중 하나만 스케줄러를 돌리게 할 때 사용.
     * @return 락을 잡아 실행했으면 true
     */
    public boolean runIfAcquired(String key, Duration leaseTime, Runnable action) {
        String lockKey = PREFIX + key;
        String token = UUID.randomUUID().toString();
        Boolean acquired = redis.opsForValue().setIfAbsent(lockKey, token, leaseTime);
        if (!Boolean.TRUE.equals(acquired)) {
            return false;
        }
        try {
            action.run();
            return true;
        } finally {
            release(lockKey, token);
        }
    }

    private boolean acquire(String lockKey, String token, Duration waitTime, Duration leaseTime) {
        long deadline = System.nanoTime() + waitTime.toNanos();
        long backoffMs = 5;
        while (true) {
            Boolean ok = redis.opsForValue().setIfAbsent(lockKey, token, leaseTime);
            if (Boolean.TRUE.equals(ok)) {
                return true;
            }
            if (System.nanoTime() >= deadline) {
                return false;
            }
            // 지수 백오프 + 지터: 대기자들이 같은 순간에 몰려 재시도하는 것(thundering herd)을 흩어 놓는다
            long sleep = backoffMs + ThreadLocalRandom.current().nextLong(backoffMs + 1);
            try {
                Thread.sleep(sleep);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
            backoffMs = Math.min(backoffMs * 2, MAX_BACKOFF_MS);
        }
    }

    private void release(String lockKey, String token) {
        redis.execute(lockReleaseScript, List.of(lockKey), token);
    }
}
