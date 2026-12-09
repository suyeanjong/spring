package com.concert.ticketing.reservation.application;

import com.concert.ticketing.reservation.domain.Reservation;
import com.concert.ticketing.reservation.domain.ReservationStatus;
import java.time.LocalDateTime;

public record ReservationResponse(Long id, Long seatId, ReservationStatus status, int amount, LocalDateTime expiresAt) {

    public static ReservationResponse from(Reservation r) {
        return new ReservationResponse(r.getId(), r.getSeatId(), r.getStatus(), r.getAmount(), r.getExpiresAt());
    }
}
