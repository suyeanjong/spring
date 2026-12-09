package com.concert.ticketing.concert.application;

import com.concert.ticketing.concert.domain.Seat;
import com.concert.ticketing.concert.domain.SeatStatus;

public record SeatResponse(Long id, String seatNo, String grade, int price, SeatStatus status) {

    public static SeatResponse from(Seat s) {
        return new SeatResponse(s.getId(), s.getSeatNo(), s.getGrade(), s.getPrice(), s.getStatus());
    }
}
