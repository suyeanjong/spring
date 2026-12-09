package com.concert.ticketing.payment;

/**
 * orderNo 는 64비트 Snowflake ID 라 JavaScript 의 Number(2^53 까지 정확)로 받으면 뒷자리가 틀어진다.
 * 그래서 문자열로 내보낸다.
 */
public record PaymentResponse(Long paymentId, String orderNo, Long reservationId, int amount, int discount,
                              String status) {
}
