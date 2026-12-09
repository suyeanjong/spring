package com.concert.ticketing.coupon;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CouponIssueRepository extends JpaRepository<CouponIssue, Long> {

    /** 결제 시 같은 쿠폰을 두 결제가 동시에 쓰지 못하도록 잠그고 읽는다. uk_coupon_issue 인덱스 사용. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select ci from CouponIssue ci where ci.couponId = :couponId and ci.memberId = :memberId")
    Optional<CouponIssue> findForUpdate(@Param("couponId") Long couponId, @Param("memberId") Long memberId);

    Optional<CouponIssue> findByCouponIdAndMemberId(Long couponId, Long memberId);

    long countByCouponId(Long couponId);
}
