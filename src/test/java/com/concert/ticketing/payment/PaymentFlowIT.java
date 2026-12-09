package com.concert.ticketing.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.concert.ticketing.concert.domain.SeatRepository;
import com.concert.ticketing.concert.domain.SeatStatus;
import com.concert.ticketing.coupon.Coupon;
import com.concert.ticketing.coupon.CouponRepository;
import com.concert.ticketing.coupon.CouponService;
import com.concert.ticketing.global.error.BusinessException;
import com.concert.ticketing.global.error.ErrorCode;
import com.concert.ticketing.notification.NotificationRepository;
import com.concert.ticketing.reservation.application.LockStrategy;
import com.concert.ticketing.reservation.application.ReservationResponse;
import com.concert.ticketing.reservation.application.ReservationService;
import com.concert.ticketing.reservation.application.SeatHoldTxService;
import com.concert.ticketing.reservation.domain.ReservationRepository;
import com.concert.ticketing.reservation.domain.ReservationStatus;
import com.concert.ticketing.support.IntegrationTestSupport;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class PaymentFlowIT extends IntegrationTestSupport {

    @Autowired ReservationService reservationService;
    @Autowired PaymentService paymentService;
    @Autowired SeatHoldTxService seatHoldTxService;
    @Autowired CouponService couponService;
    @Autowired CouponRepository couponRepository;
    @Autowired SeatRepository seatRepository;
    @Autowired ReservationRepository reservationRepository;
    @Autowired PaymentRepository paymentRepository;
    @Autowired NotificationRepository notificationRepository;
    @Autowired JdbcTemplate jdbc;

    @Test
    void 같은_멱등키로_두_번_결제해도_한_번만_처리되고_알림이_비동기로_도착한다() {
        long memberId = 501L;
        ReservationResponse held = reservationService.hold(memberId, 1L, 410L, LockStrategy.PESSIMISTIC);
        String key = UUID.randomUUID().toString();

        PaymentResponse first = paymentService.pay(memberId, key, held.id(), null);
        PaymentResponse retried = paymentService.pay(memberId, key, held.id(), null);

        assertThat(retried).isEqualTo(first);
        assertThat(paymentRepository.countByReservationId(held.id())).isEqualTo(1);
        assertThat(seatRepository.findById(410L).orElseThrow().getStatus()).isEqualTo(SeatStatus.SOLD);
        assertThat(reservationRepository.findById(held.id()).orElseThrow().getStatus())
                .isEqualTo(ReservationStatus.CONFIRMED);

        // Outbox → Kafka → 컨슈머 → 알림 저장 까지 비동기로 흘러간다
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(notificationRepository.countByMemberId(memberId)).isEqualTo(1));
    }

    @Test
    void 새_멱등키로_다시_결제하면_이미_확정된_예약이라_거절된다() {
        long memberId = 502L;
        ReservationResponse held = reservationService.hold(memberId, 1L, 411L, LockStrategy.PESSIMISTIC);
        paymentService.pay(memberId, UUID.randomUUID().toString(), held.id(), null);

        assertThatThrownBy(() -> paymentService.pay(memberId, UUID.randomUUID().toString(), held.id(), null))
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(ErrorCode.RESERVATION_NOT_PENDING);
    }

    @Test
    void 같은_멱등키로_다른_요청을_보내면_거절된다() {
        long memberId = 503L;
        ReservationResponse a = reservationService.hold(memberId, 1L, 412L, LockStrategy.PESSIMISTIC);
        ReservationResponse b = reservationService.hold(memberId, 1L, 413L, LockStrategy.PESSIMISTIC);
        String key = UUID.randomUUID().toString();
        paymentService.pay(memberId, key, a.id(), null);

        assertThatThrownBy(() -> paymentService.pay(memberId, key, b.id(), null))
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED);
    }

    @Test
    void 쿠폰을_적용하면_할인되고_쿠폰은_한_번만_쓸_수_있다() {
        long memberId = 504L;
        Long couponId = couponRepository.save(new Coupon("결제 테스트 쿠폰", 10_000, 5, LocalDateTime.now())).getId();
        couponService.issue(couponId, memberId);

        ReservationResponse first = reservationService.hold(memberId, 1L, 414L, LockStrategy.PESSIMISTIC);
        PaymentResponse paid = paymentService.pay(memberId, UUID.randomUUID().toString(), first.id(), couponId);
        assertThat(paid.discount()).isEqualTo(10_000);
        assertThat(paid.amount()).isEqualTo(first.amount() - 10_000);

        ReservationResponse second = reservationService.hold(memberId, 1L, 415L, LockStrategy.PESSIMISTIC);
        assertThatThrownBy(() -> paymentService.pay(memberId, UUID.randomUUID().toString(), second.id(), couponId))
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(ErrorCode.COUPON_ALREADY_USED);
    }

    @Test
    void 점유_시간이_지나면_배치가_좌석을_풀고_결제는_거절된다() {
        long memberId = 505L;
        ReservationResponse held = reservationService.hold(memberId, 1L, 420L, LockStrategy.PESSIMISTIC);
        // 시간을 기다리는 대신 DB 의 만료 시각을 과거로 옮긴다
        jdbc.update("update seat set held_until = utc_timestamp(6) - interval 1 minute where id = 420");
        jdbc.update("update reservation set expires_at = utc_timestamp(6) - interval 1 minute where id = ?", held.id());

        seatHoldTxService.expireHolds();

        assertThat(seatRepository.findById(420L).orElseThrow().getStatus()).isEqualTo(SeatStatus.AVAILABLE);
        assertThat(reservationRepository.findById(held.id()).orElseThrow().getStatus())
                .isEqualTo(ReservationStatus.EXPIRED);
        assertThatThrownBy(() -> paymentService.pay(memberId, UUID.randomUUID().toString(), held.id(), null))
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(ErrorCode.RESERVATION_NOT_PENDING);
    }

    @Test
    void 결제_전_취소하면_좌석이_다시_빈자리가_된다() {
        long memberId = 506L;
        ReservationResponse held = reservationService.hold(memberId, 1L, 421L, LockStrategy.OPTIMISTIC);

        reservationService.cancel(memberId, held.id());

        assertThat(seatRepository.findById(421L).orElseThrow().getStatus()).isEqualTo(SeatStatus.AVAILABLE);
        assertThat(reservationRepository.findById(held.id()).orElseThrow().getStatus())
                .isEqualTo(ReservationStatus.CANCELLED);
    }
}
