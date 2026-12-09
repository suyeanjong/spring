package com.concert.ticketing.outbox;

/** Kafka 로 나가는 이벤트 페이로드 정의. 소비자와의 계약(스키마)이므로 필드를 함부로 지우지 않는다. */
public final class ReservationEvents {

    public static final String AGGREGATE = "Reservation";
    public static final String CONFIRMED = "ReservationConfirmed";
    public static final String CANCELLED = "ReservationCancelled";

    public record Confirmed(Long reservationId, Long memberId, Long seatId, int paidAmount, int discount) {
    }

    public record Cancelled(Long reservationId, Long memberId, Long seatId) {
    }

    private ReservationEvents() {
    }
}
