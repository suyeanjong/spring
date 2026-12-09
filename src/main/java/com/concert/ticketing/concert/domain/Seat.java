package com.concert.ticketing.concert.domain;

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
import jakarta.persistence.Version;
import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 좌석 상태 전이 규칙을 엔티티 안에 둔다(도메인 모델).
 * 서비스가 setStatus 를 직접 부르면 "SOLD 좌석을 다시 HELD 로" 같은 잘못된 전이를 막을 곳이 없다.
 */
@Entity
@Table(name = "seat")
public class Seat {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "concert_id", nullable = false)
    private Long concertId;

    @Column(name = "seat_no", nullable = false)
    private String seatNo;

    @Column(nullable = false)
    private String grade;

    @Column(nullable = false)
    private int price;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SeatStatus status;

    @Column(name = "held_by")
    private Long heldBy;

    @Column(name = "held_until")
    private LocalDateTime heldUntil;

    /**
     * 낙관적 락 버전. JPA 가 UPDATE ... SET version = v+1 WHERE id = ? AND version = v 로 갱신하고,
     * 영향받은 행이 0이면 OptimisticLockException 을 던진다.
     */
    @Version
    private long version;

    protected Seat() {
    }

    public Seat(Long concertId, String seatNo, String grade, int price) {
        this.concertId = concertId;
        this.seatNo = seatNo;
        this.grade = grade;
        this.price = price;
        this.status = SeatStatus.AVAILABLE;
    }

    /** 비어 있거나, 점유됐지만 점유 시간이 이미 지난 좌석만 새로 점유할 수 있다. */
    public boolean isHoldable(LocalDateTime now) {
        return status == SeatStatus.AVAILABLE
                || (status == SeatStatus.HELD && heldUntil != null && !heldUntil.isAfter(now));
    }

    public void hold(Long memberId, LocalDateTime now, LocalDateTime until) {
        if (!isHoldable(now)) {
            throw new BusinessException(ErrorCode.SEAT_NOT_AVAILABLE);
        }
        this.status = SeatStatus.HELD;
        this.heldBy = memberId;
        this.heldUntil = until;
    }

    public boolean isHeldBy(Long memberId, LocalDateTime now) {
        return status == SeatStatus.HELD && Objects.equals(heldBy, memberId)
                && heldUntil != null && heldUntil.isAfter(now);
    }

    public void sell(Long memberId, LocalDateTime now) {
        if (!isHeldBy(memberId, now)) {
            throw new BusinessException(ErrorCode.RESERVATION_EXPIRED);
        }
        this.status = SeatStatus.SOLD;
        this.heldUntil = null;
    }

    public void release(Long memberId) {
        if (status == SeatStatus.HELD && Objects.equals(heldBy, memberId)) {
            this.status = SeatStatus.AVAILABLE;
            this.heldBy = null;
            this.heldUntil = null;
        }
    }

    public Long getId() {
        return id;
    }

    public Long getConcertId() {
        return concertId;
    }

    public String getSeatNo() {
        return seatNo;
    }

    public String getGrade() {
        return grade;
    }

    public int getPrice() {
        return price;
    }

    public SeatStatus getStatus() {
        return status;
    }

    public Long getHeldBy() {
        return heldBy;
    }

    public long getVersion() {
        return version;
    }
}
