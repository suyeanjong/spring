package com.concert.ticketing.concert.domain;

/**
 * AVAILABLE → (hold) → HELD → (pay) → SOLD
 *                       HELD → (cancel / 만료) → AVAILABLE
 */
public enum SeatStatus {
    AVAILABLE, HELD, SOLD
}
