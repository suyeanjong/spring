package com.concert.ticketing.payment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "payment")
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Snowflake 주문번호 (SnowflakeIdGenerator) */
    @Column(name = "order_no")
    private Long orderNo;

    @Column(name = "reservation_id", nullable = false)
    private Long reservationId;

    @Column(name = "member_id", nullable = false)
    private Long memberId;

    @Column(nullable = false)
    private int amount;

    @Column(nullable = false)
    private int discount;

    @Column(name = "idempotency_key", nullable = false)
    private String idempotencyKey;

    @Column(nullable = false)
    private String status;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    protected Payment() {
    }

    public Payment(Long orderNo, Long reservationId, Long memberId, int amount, int discount, String idempotencyKey,
                   LocalDateTime createdAt) {
        this.orderNo = orderNo;
        this.reservationId = reservationId;
        this.memberId = memberId;
        this.amount = amount;
        this.discount = discount;
        this.idempotencyKey = idempotencyKey;
        this.status = "APPROVED";
        this.createdAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public Long getOrderNo() {
        return orderNo;
    }

    public Long getReservationId() {
        return reservationId;
    }

    public int getAmount() {
        return amount;
    }

    public int getDiscount() {
        return discount;
    }

    public String getStatus() {
        return status;
    }
}
