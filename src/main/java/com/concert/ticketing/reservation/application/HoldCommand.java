package com.concert.ticketing.reservation.application;

public record HoldCommand(Long memberId, Long concertId, Long seatId) {
}
