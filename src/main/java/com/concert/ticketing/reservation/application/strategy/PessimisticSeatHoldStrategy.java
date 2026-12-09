package com.concert.ticketing.reservation.application.strategy;

import com.concert.ticketing.reservation.application.HoldCommand;
import com.concert.ticketing.reservation.application.LockStrategy;
import com.concert.ticketing.reservation.application.ReservationResponse;
import com.concert.ticketing.reservation.application.SeatHoldTxService;
import org.springframework.stereotype.Component;

@Component
public class PessimisticSeatHoldStrategy implements SeatHoldStrategy {

    private final SeatHoldTxService txService;

    public PessimisticSeatHoldStrategy(SeatHoldTxService txService) {
        this.txService = txService;
    }

    @Override
    public LockStrategy type() {
        return LockStrategy.PESSIMISTIC;
    }

    @Override
    public ReservationResponse hold(HoldCommand command) {
        return txService.holdWithPessimisticLock(command);
    }
}
