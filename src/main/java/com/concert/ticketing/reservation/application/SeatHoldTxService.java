package com.concert.ticketing.reservation.application;

import com.concert.ticketing.concert.domain.Seat;
import com.concert.ticketing.concert.domain.SeatRepository;
import com.concert.ticketing.global.config.TicketingProperties;
import com.concert.ticketing.global.error.BusinessException;
import com.concert.ticketing.global.error.ErrorCode;
import com.concert.ticketing.outbox.OutboxRecorder;
import com.concert.ticketing.outbox.ReservationEvents;
import com.concert.ticketing.reservation.domain.Reservation;
import com.concert.ticketing.reservation.domain.ReservationRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 트랜잭션 경계를 가진 좌석 작업 모음.
 *
 * 왜 전략 클래스와 분리했나 — @Transactional 은 스프링 AOP 프록시가 메서드 호출을 가로채서 동작한다.
 * 같은 클래스 안에서 this.holdXxx() 로 부르면 프록시를 거치지 않아 트랜잭션이 시작되지 않는다(self-invocation 문제).
 * Redis 락 전략은 "락 획득 → 트랜잭션 시작 → 커밋 → 락 해제" 순서가 필요하므로
 * 트랜잭션 메서드를 반드시 다른 빈에 두고 호출해야 한다.
 */
@Service
public class SeatHoldTxService {

    private final SeatRepository seatRepository;
    private final ReservationRepository reservationRepository;
    private final OutboxRecorder outboxRecorder;
    private final Duration holdTtl;
    private final Clock clock;

    public SeatHoldTxService(SeatRepository seatRepository, ReservationRepository reservationRepository,
                             OutboxRecorder outboxRecorder, TicketingProperties properties, Clock clock) {
        this.seatRepository = seatRepository;
        this.reservationRepository = reservationRepository;
        this.outboxRecorder = outboxRecorder;
        this.holdTtl = properties.reservation().holdTtl();
        this.clock = clock;
    }

    /** 비관적 락: 행을 잠그고 읽는다. 동시에 들어온 나머지 요청은 이 트랜잭션이 끝날 때까지 DB 에서 대기한다. */
    @Transactional
    public ReservationResponse holdWithPessimisticLock(HoldCommand cmd) {
        Seat seat = seatRepository.findByIdForUpdate(cmd.seatId())
                .orElseThrow(() -> new BusinessException(ErrorCode.SEAT_NOT_FOUND));
        return holdSeat(seat, cmd);
    }

    /**
     * 잠그지 않고 읽는다.
     * - OPTIMISTIC: 커밋 시 version 비교로 충돌을 감지한다.
     * - REDIS_LOCK: 이미 바깥에서 분산 락으로 직렬화된 상태로 들어온다.
     */
    @Transactional
    public ReservationResponse holdWithoutDbLock(HoldCommand cmd) {
        Seat seat = seatRepository.findById(cmd.seatId())
                .orElseThrow(() -> new BusinessException(ErrorCode.SEAT_NOT_FOUND));
        return holdSeat(seat, cmd);
    }

    private ReservationResponse holdSeat(Seat seat, HoldCommand cmd) {
        if (!Objects.equals(seat.getConcertId(), cmd.concertId())) {
            throw new BusinessException(ErrorCode.SEAT_NOT_FOUND);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime until = now.plus(holdTtl);
        seat.hold(cmd.memberId(), now, until);   // 상태 검사 + 전이 (불가능하면 SEAT_NOT_AVAILABLE)
        Reservation reservation = reservationRepository.save(
                new Reservation(cmd.memberId(), seat.getId(), seat.getPrice(), now, until));
        return ReservationResponse.from(reservation);
    }

    /**
     * 결제 전 취소. 락 순서를 결제와 같게(좌석 → 예약) 맞춰 교착 상태(deadlock)를 피한다.
     */
    @Transactional
    public void cancel(Long memberId, Long reservationId) {
        // 좌석 ID 만 먼저 읽는다. 엔티티를 미리 로딩하면 아래 잠금 조회가 영속성 컨텍스트의
        // 옛 객체를 그대로 돌려줘서(1차 캐시) 최신 커밋 값을 못 보게 된다.
        Long seatId = reservationRepository.findSeatIdById(reservationId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESERVATION_NOT_FOUND));
        Seat seat = seatRepository.findByIdForUpdate(seatId)
                .orElseThrow(() -> new BusinessException(ErrorCode.SEAT_NOT_FOUND));
        Reservation reservation = reservationRepository.findByIdForUpdate(reservationId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESERVATION_NOT_FOUND));
        reservation.cancel(memberId, LocalDateTime.now(clock));
        seat.release(memberId);
        outboxRecorder.record(ReservationEvents.AGGREGATE, reservationId, ReservationEvents.CANCELLED,
                new ReservationEvents.Cancelled(reservationId, memberId, seat.getId()));
    }

    /**
     * 만료 처리. 좌석을 먼저, 예약을 나중에 갱신해서 결제·취소와 같은 락 순서를 유지한다.
     * @return 해제된 좌석 수
     */
    @Transactional
    public int expireHolds() {
        LocalDateTime now = LocalDateTime.now(clock);
        int seats = seatRepository.releaseExpiredHolds(now);
        reservationRepository.expirePending(now);
        return seats;
    }
}
