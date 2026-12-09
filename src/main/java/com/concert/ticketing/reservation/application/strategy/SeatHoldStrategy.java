package com.concert.ticketing.reservation.application.strategy;

import com.concert.ticketing.reservation.application.HoldCommand;
import com.concert.ticketing.reservation.application.LockStrategy;
import com.concert.ticketing.reservation.application.ReservationResponse;

/** 전략 패턴: 호출하는 쪽(ReservationService)은 어떤 락을 쓰는지 몰라도 된다. */
public interface SeatHoldStrategy {

    LockStrategy type();

    ReservationResponse hold(HoldCommand command);
}
