package com.concert.ticketing.reservation.domain;

import com.concert.ticketing.global.error.BusinessException;
import com.concert.ticketing.global.error.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.Objects;

@Entity
@Table(name = "reservation")
public class Reservation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "member_id", nullable = false)
    private Long memberId;

    @Column(name = "seat_id", nullable = false)
    private Long seatId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ReservationStatus status;

    @Column(nullable = false)
    private int amount;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected Reservation() {
    }

    public Reservation(Long memberId, Long seatId, int amount, LocalDateTime now, LocalDateTime expiresAt) {
        this.memberId = memberId;
        this.seatId = seatId;
        this.amount = amount;
        this.status = ReservationStatus.PENDING;
        this.expiresAt = expiresAt;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void assertPayable(Long requesterId, LocalDateTime now) {
        assertOwner(requesterId);
        if (status != ReservationStatus.PENDING) {
            throw new BusinessException(ErrorCode.RESERVATION_NOT_PENDING);
        }
        if (!expiresAt.isAfter(now)) {
            throw new BusinessException(ErrorCode.RESERVATION_EXPIRED);
        }
    }

    public void confirm(Long requesterId, LocalDateTime now) {
        assertPayable(requesterId, now);
        this.status = ReservationStatus.CONFIRMED;
        this.updatedAt = now;
    }

    public void cancel(Long requesterId, LocalDateTime now) {
        assertOwner(requesterId);
        if (status != ReservationStatus.PENDING) {
            throw new BusinessException(ErrorCode.RESERVATION_NOT_PENDING);
        }
        this.status = ReservationStatus.CANCELLED;
        this.updatedAt = now;
    }

    public void assertOwner(Long requesterId) {
        if (!Objects.equals(memberId, requesterId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    public Long getId() {
        return id;
    }

    public Long getMemberId() {
        return memberId;
    }

    public Long getSeatId() {
        return seatId;
    }

    public ReservationStatus getStatus() {
        return status;
    }

    public int getAmount() {
        return amount;
    }

    public LocalDateTime getExpiresAt() {
        return expiresAt;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
