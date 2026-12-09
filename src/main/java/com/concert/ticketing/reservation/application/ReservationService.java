package com.concert.ticketing.reservation.application;

import com.concert.ticketing.concert.application.ConcertResponse;
import com.concert.ticketing.concert.application.ConcertCacheFacade;
import com.concert.ticketing.global.config.TicketingProperties;
import com.concert.ticketing.global.error.BusinessException;
import com.concert.ticketing.global.error.ErrorCode;
import com.concert.ticketing.global.metrics.TicketingMetrics;
import com.concert.ticketing.queue.WaitingQueueService;
import com.concert.ticketing.reservation.application.strategy.SeatHoldStrategy;
import com.concert.ticketing.reservation.domain.ReservationRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 예매 흐름의 진입점. 여기에는 트랜잭션을 걸지 않는다.
 * 대기열 확인(Redis)·공연 조회(캐시)처럼 DB 커넥션이 필요 없는 검사를 먼저 끝내고,
 * 실제로 좌석을 바꿀 때만 짧은 트랜잭션을 연다 → 커넥션 점유 시간을 최소화.
 */
@Service
public class ReservationService {

    private final Map<LockStrategy, SeatHoldStrategy> strategies = new EnumMap<>(LockStrategy.class);
    private final LockStrategy defaultStrategy;
    private final WaitingQueueService queueService;
    private final ConcertCacheFacade concertService;
    private final SeatHoldTxService txService;
    private final ReservationRepository reservationRepository;
    private final TicketingMetrics metrics;
    private final Clock clock;

    public ReservationService(List<SeatHoldStrategy> strategyBeans, TicketingProperties properties,
                              WaitingQueueService queueService, ConcertCacheFacade concertService,
                              SeatHoldTxService txService, ReservationRepository reservationRepository,
                              TicketingMetrics metrics, Clock clock) {
        strategyBeans.forEach(s -> strategies.put(s.type(), s));
        this.defaultStrategy = properties.reservation().defaultLockStrategy();
        this.queueService = queueService;
        this.concertService = concertService;
        this.txService = txService;
        this.reservationRepository = reservationRepository;
        this.metrics = metrics;
        this.clock = clock;
    }

    public ReservationResponse hold(Long memberId, Long concertId, Long seatId, LockStrategy requested) {
        queueService.assertAdmitted(concertId, memberId);

        ConcertResponse concert = concertService.getConcert(concertId);
        if (concert.openAt().isAfter(LocalDateTime.now(clock))) {
            throw new BusinessException(ErrorCode.NOT_OPEN_YET);
        }

        LockStrategy strategyType = requested == null ? defaultStrategy : requested;
        SeatHoldStrategy strategy = strategies.get(strategyType);
        HoldCommand command = new HoldCommand(memberId, concertId, seatId);
        return metrics.recordSeatHold(strategyType.name(), () -> strategy.hold(command));
    }

    public void cancel(Long memberId, Long reservationId) {
        txService.cancel(memberId, reservationId);
    }

    @Transactional(readOnly = true)
    public List<ReservationResponse> myReservations(Long memberId) {
        return reservationRepository.findTop20ByMemberIdOrderByCreatedAtDesc(memberId).stream()
                .map(ReservationResponse::from)
                .toList();
    }
}
