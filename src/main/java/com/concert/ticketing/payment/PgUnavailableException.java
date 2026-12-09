package com.concert.ticketing.payment;

/** PG 가 응답하지 않거나 5xx 를 준 경우. 서킷 브레이커가 "실패" 로 세는 예외. */
public class PgUnavailableException extends RuntimeException {

    public PgUnavailableException(String message) {
        super(message);
    }
}
