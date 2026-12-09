package com.concert.ticketing.coupon;

import static org.assertj.core.api.Assertions.assertThat;

import com.concert.ticketing.global.error.BusinessException;
import com.concert.ticketing.global.error.ErrorCode;
import com.concert.ticketing.support.IntegrationTestSupport;
import java.time.LocalDateTime;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class CouponConcurrencyIT extends IntegrationTestSupport {

    @Autowired
    CouponService couponService;

    @Autowired
    CouponRepository couponRepository;

    @Autowired
    CouponIssueRepository couponIssueRepository;

    @Test
    void 수량_100장에_300명이_동시에_몰려도_정확히_100장만_발급된다() throws Exception {
        Long couponId = couponRepository.save(new Coupon("동시성 테스트 쿠폰", 5000, 100, LocalDateTime.now())).getId();
        CountDownLatch startGate = new CountDownLatch(1);
        AtomicInteger issued = new AtomicInteger();
        AtomicInteger soldOut = new AtomicInteger();

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 300; i++) {
                long memberId = 50_000L + i;
                executor.submit(() -> {
                    startGate.await();
                    try {
                        couponService.issue(couponId, memberId);
                        issued.incrementAndGet();
                    } catch (BusinessException e) {
                        if (e.errorCode() == ErrorCode.COUPON_SOLD_OUT) {
                            soldOut.incrementAndGet();
                        }
                    }
                    return null;
                });
            }
            startGate.countDown();
        }

        assertThat(issued.get()).isEqualTo(100);
        assertThat(soldOut.get()).isEqualTo(200);
        assertThat(couponIssueRepository.countByCouponId(couponId)).isEqualTo(100);
    }

    @Test
    void 같은_사람은_두_번_발급받을_수_없다() {
        Long couponId = couponRepository.save(new Coupon("중복 테스트 쿠폰", 5000, 10, LocalDateTime.now())).getId();
        couponService.issue(couponId, 60_000L);

        try {
            couponService.issue(couponId, 60_000L);
        } catch (BusinessException e) {
            assertThat(e.errorCode()).isEqualTo(ErrorCode.COUPON_ALREADY_ISSUED);
            return;
        }
        throw new AssertionError("중복 발급이 허용되었습니다");
    }
}
