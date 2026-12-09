package com.concert.ticketing.reservation.application.strategy;

import com.concert.ticketing.global.error.BusinessException;
import com.concert.ticketing.global.error.ErrorCode;
import com.concert.ticketing.global.redis.RedisDistributedLock;
import com.concert.ticketing.reservation.application.HoldCommand;
import com.concert.ticketing.reservation.application.LockStrategy;
import com.concert.ticketing.reservation.application.ReservationResponse;
import com.concert.ticketing.reservation.application.SeatHoldTxService;
import java.time.Duration;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Component;

/**
 * 순서가 핵심: 락 획득 → [트랜잭션 시작 → 좌석 변경 → 커밋] → 락 해제.
 * 이 메서드 자체에는 @Transactional 을 붙이지 않는다. 붙이면 커밋보다 락 해제가 먼저 일어나,
 * 다음 대기자가 아직 커밋되지 않은(=AVAILABLE 로 보이는) 좌석을 읽고 이중 점유할 수 있다.
 */
@Component
public class RedisLockSeatHoldStrategy implements SeatHoldStrategy {

    private static final Duration WAIT = Duration.ofSeconds(2);
    private static final Duration LEASE = Duration.ofSeconds(5);

    private final RedisDistributedLock lock;
    private final SeatHoldTxService txService;

    public RedisLockSeatHoldStrategy(RedisDistributedLock lock, SeatHoldTxService txService) {
        this.lock = lock;
        this.txService = txService;
    }

    @Override
    public LockStrategy type() {
        return LockStrategy.REDIS_LOCK;
    }

    @Override
    public ReservationResponse hold(HoldCommand command) {
        return lock.executeWithLock("seat:" + command.seatId(), WAIT, LEASE, () -> {
            try {
                return txService.holdWithoutDbLock(command);
            } catch (ObjectOptimisticLockingFailureException e) {
                // 락 lease 가 만료되는 극단적인 경우에도 @Version 이 최종 방어선으로 이중 점유를 막는다
                throw new BusinessException(ErrorCode.SEAT_NOT_AVAILABLE, e);
            }
        });
    }
}
