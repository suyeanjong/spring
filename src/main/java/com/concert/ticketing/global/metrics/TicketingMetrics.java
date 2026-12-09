package com.concert.ticketing.global.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/**
 * 비즈니스 지표. /actuator/prometheus 로 노출되고 Grafana 대시보드(infra/grafana)에서 본다.
 *
 * 태그(label) 값은 종류가 적은 것만 쓴다(strategy, result).
 * memberId 처럼 값이 무한히 많은 태그를 달면 시계열 수가 폭발한다(high cardinality).
 */
@Component
public class TicketingMetrics {

    private final MeterRegistry registry;
    private final Map<Long, AtomicLong> queueSizes = new ConcurrentHashMap<>();

    public TicketingMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    /** 좌석 점유 시도를 전략·결과별로 시간 측정 (Timer 는 횟수·합계·히스토그램을 함께 기록) */
    public <T> T recordSeatHold(String strategy, Supplier<T> action) {
        Timer.Sample sample = Timer.start(registry);
        String result = "success";
        try {
            return action.get();
        } catch (RuntimeException e) {
            result = e.getClass().getSimpleName();
            throw e;
        } finally {
            sample.stop(Timer.builder("ticketing.seat.hold")
                    .description("좌석 점유 처리 시간")
                    .tag("strategy", strategy)
                    .tag("result", result)
                    .register(registry));
        }
    }

    public void couponIssue(String result) {
        Counter.builder("ticketing.coupon.issue").tag("result", result).register(registry).increment();
    }

    public void rateLimited() {
        registry.counter("ticketing.ratelimit.rejected").increment();
    }

    public void outboxPublished(int count) {
        registry.counter("ticketing.outbox.published").increment(count);
    }

    public void outboxFailed() {
        registry.counter("ticketing.outbox.failed").increment();
    }

    public void paymentCompensated() {
        registry.counter("ticketing.payment.compensated").increment();
    }

    public void queueWaiting(Long concertId, long size) {
        queueSizes.computeIfAbsent(concertId, id -> registry.gauge("ticketing.queue.waiting",
                        io.micrometer.core.instrument.Tags.of("concert", String.valueOf(id)), new AtomicLong()))
                .set(size);
    }
}
