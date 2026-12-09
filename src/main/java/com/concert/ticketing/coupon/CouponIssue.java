package com.concert.ticketing.coupon;

import com.concert.ticketing.global.error.BusinessException;
import com.concert.ticketing.global.error.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "coupon_issue")
public class CouponIssue {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "coupon_id", nullable = false)
    private Long couponId;

    @Column(name = "member_id", nullable = false)
    private Long memberId;

    @Column(nullable = false)
    private boolean used;

    @Column(name = "issued_at", nullable = false)
    private LocalDateTime issuedAt;

    protected CouponIssue() {
    }

    public CouponIssue(Long couponId, Long memberId, LocalDateTime issuedAt) {
        this.couponId = couponId;
        this.memberId = memberId;
        this.issuedAt = issuedAt;
    }

    public void use() {
        if (used) {
            throw new BusinessException(ErrorCode.COUPON_ALREADY_USED);
        }
        this.used = true;
    }

    public Long getId() {
        return id;
    }

    public Long getCouponId() {
        return couponId;
    }

    public Long getMemberId() {
        return memberId;
    }

    public boolean isUsed() {
        return used;
    }
}
