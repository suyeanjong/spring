package com.concert.ticketing.reservation.application;

/**
 * 같은 "좌석 점유" 를 세 가지 동시성 제어 방식으로 구현해 두고 요청마다 골라 비교할 수 있게 했다.
 * 자세한 비교는 docs/cs/02-concurrency-lock.md
 */
public enum LockStrategy {
    /** DB 행 락: SELECT ... FOR UPDATE. 충돌이 잦을 때 정확하고 단순하지만 DB 커넥션을 잡고 기다린다. */
    PESSIMISTIC,
    /** @Version 비교 후 갱신. 락 대기가 없고 충돌 시 즉시 실패한다. 충돌이 드물 때 유리. */
    OPTIMISTIC,
    /** Redis SET NX 분산 락으로 DB 앞단에서 직렬화. 경쟁자를 DB 커넥션 없이 대기시킨다. */
    REDIS_LOCK
}
