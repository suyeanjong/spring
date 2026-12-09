package com.concert.ticketing.reservation;

import static org.assertj.core.api.Assertions.assertThat;

import com.concert.ticketing.concert.domain.SeatRepository;
import com.concert.ticketing.concert.domain.SeatStatus;
import com.concert.ticketing.global.error.BusinessException;
import com.concert.ticketing.reservation.application.LockStrategy;
import com.concert.ticketing.reservation.application.ReservationService;
import com.concert.ticketing.support.IntegrationTestSupport;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 핵심 검증: 100명이 같은 좌석을 "동시에" 잡으려 해도 정확히 1명만 성공해야 한다.
 * 세 가지 락 전략 모두 같은 결과를 내는지 확인한다.
 */
class SeatHoldConcurrencyIT extends IntegrationTestSupport {

    private static final long CONCERT_ID = 1L;
    private static final int THREADS = 100;

    @Autowired
    ReservationService reservationService;

    @Autowired
    SeatRepository seatRepository;

    @Autowired
    JdbcTemplate jdbc;

    @ParameterizedTest(name = "{0}")
    @EnumSource(LockStrategy.class)
    void 백명이_같은_좌석을_동시에_잡아도_한명만_성공한다(LockStrategy strategy) throws Exception {
        long seatId = 401L + strategy.ordinal();
        CountDownLatch startGate = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        Queue<Throwable> unexpected = new ConcurrentLinkedQueue<>();

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < THREADS; i++) {
                long memberId = 10_000L + strategy.ordinal() * 1_000L + i;
                executor.submit(() -> {
                    startGate.await();   // 모든 스레드가 준비된 뒤 한꺼번에 출발
                    try {
                        reservationService.hold(memberId, CONCERT_ID, seatId, strategy);
                        success.incrementAndGet();
                    } catch (BusinessException e) {
                        rejected.incrementAndGet();
                    } catch (Throwable t) {
                        unexpected.add(t);
                    }
                    return null;
                });
            }
            startGate.countDown();
        }   // try-with-resources: 모든 작업이 끝날 때까지 기다린다 (JDK 19+)

        assertThat(unexpected).isEmpty();
        assertThat(success.get()).isEqualTo(1);
        assertThat(rejected.get()).isEqualTo(THREADS - 1);

        Integer reservations = jdbc.queryForObject(
                "select count(*) from reservation where seat_id = ?", Integer.class, seatId);
        assertThat(reservations).isEqualTo(1);
        assertThat(seatRepository.findById(seatId).orElseThrow().getStatus()).isEqualTo(SeatStatus.HELD);
    }
}
