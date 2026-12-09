package com.concert.ticketing.payment;

import com.concert.ticketing.global.error.BusinessException;
import com.concert.ticketing.global.error.ErrorCode;
import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.micrometer.tagged.TaggedBulkheadMetrics;
import io.github.resilience4j.micrometer.tagged.TaggedCircuitBreakerMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.function.Supplier;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/**
 * 외부 PG 호출을 서킷 브레이커와 벌크헤드로 감싼 데코레이터 (면접 문서 SD-097, SD-098).
 *
 * 왜 필요한가 — PG 가 느려지거나 죽으면 결제 요청마다 타임아웃까지 기다리게 되고,
 * 그동안 요청 스레드·메모리가 쌓여 PG 와 상관없는 공연 조회까지 느려진다(연쇄 장애).
 *
 * 벌크헤드(격벽): PG 동시 호출을 최대 30개로 제한. 배의 격벽처럼 한 구역의 침수가 배 전체로 번지지 않게 한다.
 *   자리가 없으면 200ms 만 기다리고 즉시 거절 → PG 문제로 붙잡히는 자원의 상한이 생긴다.
 *
 * 서킷 브레이커(차단기): 최근 20건 중 실패(또는 2초 넘는 느린 호출)가 50% 를 넘으면 OPEN.
 *   OPEN 동안 10초는 PG 를 부르지 않고 바로 실패 → 사용자는 빨리 실패를 알고, PG 는 회복할 시간을 얻는다.
 *   10초 뒤 HALF_OPEN 에서 3건만 시험 삼아 보내 보고 성공하면 CLOSED 로 돌아간다.
 *
 * 순서: 벌크헤드 바깥, 서킷 브레이커 안쪽. 벌크헤드가 거절한 호출은 PG 의 건강과 무관하므로 실패율에 넣지 않는다.
 *
 * 상태와 실패율은 resilience4j_circuitbreaker_* 지표로 Prometheus 에 노출된다.
 */
@Component
@Primary
public class ResilientPaymentGateway implements PaymentGateway {

    private final PaymentGateway delegate;
    private final CircuitBreaker circuitBreaker;
    private final Bulkhead bulkhead;

    public ResilientPaymentGateway(FakePaymentGateway delegate, MeterRegistry meterRegistry) {
        this.delegate = delegate;

        CircuitBreakerRegistry cbRegistry = CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(20)
                .minimumNumberOfCalls(10)                 // 표본이 너무 적을 때 성급하게 열리지 않게
                .failureRateThreshold(50)
                .slowCallDurationThreshold(Duration.ofSeconds(2))
                .slowCallRateThreshold(50)                // 실패뿐 아니라 "느림" 도 장애로 본다
                .waitDurationInOpenState(Duration.ofSeconds(10))
                .permittedNumberOfCallsInHalfOpenState(3)
                .recordExceptions(PgUnavailableException.class)
                .build());
        this.circuitBreaker = cbRegistry.circuitBreaker("pg");

        BulkheadRegistry bulkheadRegistry = BulkheadRegistry.of(BulkheadConfig.custom()
                .maxConcurrentCalls(30)
                .maxWaitDuration(Duration.ofMillis(200))
                .build());
        this.bulkhead = bulkheadRegistry.bulkhead("pg");

        TaggedCircuitBreakerMetrics.ofCircuitBreakerRegistry(cbRegistry).bindTo(meterRegistry);
        TaggedBulkheadMetrics.ofBulkheadRegistry(bulkheadRegistry).bindTo(meterRegistry);
    }

    @Override
    public Approval approve(String idempotencyKey, int amount) {
        Supplier<Approval> call = () -> delegate.approve(idempotencyKey, amount);
        Supplier<Approval> guarded = Bulkhead.decorateSupplier(bulkhead,
                CircuitBreaker.decorateSupplier(circuitBreaker, call));
        try {
            return guarded.get();
        } catch (CallNotPermittedException e) {
            throw new BusinessException(ErrorCode.PG_UNAVAILABLE, e);   // 차단기 OPEN: PG 를 부르지도 않음
        } catch (BulkheadFullException e) {
            throw new BusinessException(ErrorCode.PG_BUSY, e);
        } catch (PgUnavailableException e) {
            throw new BusinessException(ErrorCode.PG_UNAVAILABLE, e);
        }
    }

    /**
     * 보상(승인 취소)은 차단기를 거치지 않는다. 차단기가 열려 있다고 취소를 건너뛰면 돈만 빠져나간 상태로 남는다.
     * 실서비스에서는 취소 실패 시 "취소 필요" 를 outbox 에 남겨 성공할 때까지 재시도한다.
     */
    @Override
    public void cancel(String transactionId) {
        delegate.cancel(transactionId);
    }

    CircuitBreaker.State circuitState() {
        return circuitBreaker.getState();
    }
}
