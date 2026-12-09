package com.concert.ticketing.reservation.application.strategy;

import com.concert.ticketing.global.error.BusinessException;
import com.concert.ticketing.global.error.ErrorCode;
import com.concert.ticketing.reservation.application.HoldCommand;
import com.concert.ticketing.reservation.application.LockStrategy;
import com.concert.ticketing.reservation.application.ReservationResponse;
import com.concert.ticketing.reservation.application.SeatHoldTxService;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Component;

/**
 * 낙관적 락은 보통 "충돌하면 재시도" 와 짝을 이룬다(예: 재고 차감, 좋아요 수).
 * 하지만 좌석은 한 명만 가질 수 있는 자원이라, 버전 충돌 = 다른 사람이 먼저 가져감 = 재시도해도 실패다.
 * 그래서 재시도 없이 바로 "이미 선택된 좌석" 으로 변환한다.
 *
 * 예외가 서비스 메서드 "밖"에서 잡히는 이유: version 비교 UPDATE 는 커밋 직전 flush 때 실행되므로
 * 트랜잭션 프록시가 커밋을 시도하는 시점에 예외가 터진다.
 */
@Component
public class OptimisticSeatHoldStrategy implements SeatHoldStrategy {

    private final SeatHoldTxService txService;

    public OptimisticSeatHoldStrategy(SeatHoldTxService txService) {
        this.txService = txService;
    }

    @Override
    public LockStrategy type() {
        return LockStrategy.OPTIMISTIC;
    }

    @Override
    public ReservationResponse hold(HoldCommand command) {
        try {
            return txService.holdWithoutDbLock(command);
        } catch (ObjectOptimisticLockingFailureException e) {
            throw new BusinessException(ErrorCode.SEAT_NOT_AVAILABLE, e);
        }
    }
}
