package com.concert.ticketing.payment;

import com.concert.ticketing.concert.domain.Seat;
import com.concert.ticketing.concert.domain.SeatRepository;
import com.concert.ticketing.coupon.CouponIssue;
import com.concert.ticketing.coupon.CouponIssueRepository;
import com.concert.ticketing.coupon.CouponRepository;
import com.concert.ticketing.global.error.BusinessException;
import com.concert.ticketing.global.error.ErrorCode;
import com.concert.ticketing.outbox.OutboxRecorder;
import com.concert.ticketing.outbox.ReservationEvents;
import com.concert.ticketing.reservation.domain.Reservation;
import com.concert.ticketing.reservation.domain.ReservationRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentTxService {

    private final ReservationRepository reservationRepository;
    private final SeatRepository seatRepository;
    private final CouponRepository couponRepository;
    private final CouponIssueRepository couponIssueRepository;
    private final PaymentRepository paymentRepository;
    private final OutboxRecorder outboxRecorder;
    private final Clock clock;

    public PaymentTxService(ReservationRepository reservationRepository, SeatRepository seatRepository,
                            CouponRepository couponRepository, CouponIssueRepository couponIssueRepository,
                            PaymentRepository paymentRepository, OutboxRecorder outboxRecorder, Clock clock) {
        this.reservationRepository = reservationRepository;
        this.seatRepository = seatRepository;
        this.couponRepository = couponRepository;
        this.couponIssueRepository = couponIssueRepository;
        this.paymentRepository = paymentRepository;
        this.outboxRecorder = outboxRecorder;
        this.clock = clock;
    }

    /** 1단계: 락 없이 결제 가능 여부와 금액만 계산한다 (PG 호출 전 빠른 검증). */
    @Transactional(readOnly = true)
    public Quote quote(Long memberId, Long reservationId, Long couponId) {
        Reservation reservation = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESERVATION_NOT_FOUND));
        reservation.assertPayable(memberId, LocalDateTime.now(clock));
        int discount = 0;
        if (couponId != null) {
            CouponIssue issue = couponIssueRepository.findByCouponIdAndMemberId(couponId, memberId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.COUPON_NOT_OWNED));
            if (issue.isUsed()) {
                throw new BusinessException(ErrorCode.COUPON_ALREADY_USED);
            }
            discount = discountOf(couponId);
        }
        return Quote.of(reservation.getAmount(), discount);
    }

    /**
     * 3단계: PG 승인 이후 확정. 1단계 이후 상황이 바뀌었을 수 있으므로(만료, 취소, 쿠폰 사용)
     * 이번에는 락을 걸고 모든 조건을 다시 검사한다.
     * 락 순서: 좌석 → 예약 → 쿠폰. 취소·만료 처리도 좌석 → 예약 순서라 순환 대기(교착)가 생기지 않는다.
     */
    @Transactional
    public PaymentResponse confirm(Long memberId, Long reservationId, Long couponId, String idempotencyKey,
                                   long orderNo, Quote approved) {
        LocalDateTime now = LocalDateTime.now(clock);
        Long seatId = reservationRepository.findSeatIdById(reservationId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESERVATION_NOT_FOUND));
        Seat seat = seatRepository.findByIdForUpdate(seatId)
                .orElseThrow(() -> new BusinessException(ErrorCode.SEAT_NOT_FOUND));
        Reservation reservation = reservationRepository.findByIdForUpdate(reservationId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESERVATION_NOT_FOUND));

        reservation.confirm(memberId, now);

        int discount = 0;
        if (couponId != null) {
            CouponIssue issue = couponIssueRepository.findForUpdate(couponId, memberId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.COUPON_NOT_OWNED));
            issue.use();
            discount = discountOf(couponId);
        }
        Quote actual = Quote.of(reservation.getAmount(), discount);
        if (actual.payAmount() != approved.payAmount()) {
            throw new BusinessException(ErrorCode.PAYMENT_DECLINED);
        }

        seat.sell(memberId, now);
        Payment payment = paymentRepository.save(new Payment(orderNo, reservationId, memberId, actual.payAmount(),
                actual.discount(), idempotencyKey, now));

        // 같은 트랜잭션에 이벤트를 기록 → 결제가 롤백되면 이벤트도 함께 사라진다
        outboxRecorder.record(ReservationEvents.AGGREGATE, reservationId, ReservationEvents.CONFIRMED,
                new ReservationEvents.Confirmed(reservationId, memberId, seat.getId(), actual.payAmount(),
                        actual.discount()));

        return new PaymentResponse(payment.getId(), String.valueOf(orderNo), reservationId, actual.payAmount(), actual.discount(),
                payment.getStatus());
    }

    private int discountOf(Long couponId) {
        return couponRepository.findById(couponId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COUPON_NOT_FOUND))
                .getDiscount();
    }

    public record Quote(int originalAmount, int discount, int payAmount) {
        static Quote of(int amount, int discount) {
            int applied = Math.min(amount, discount);
            return new Quote(amount, applied, amount - applied);
        }
    }
}
