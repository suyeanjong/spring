package com.concert.ticketing.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.concert.ticketing.global.error.BusinessException;
import com.concert.ticketing.global.error.ErrorCode;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ResilientPaymentGatewayTest {

    @Test
    void PG_가_계속_실패하면_차단기가_열리고_이후에는_PG_를_부르지_않고_바로_실패한다() {
        ResilientPaymentGateway gateway = new ResilientPaymentGateway(new FakePaymentGateway(1.0), new SimpleMeterRegistry());

        // 최소 표본 10건이 모두 실패 → 실패율 100% > 50% → OPEN
        for (int i = 0; i < 10; i++) {
            assertThatThrownBy(() -> gateway.approve(UUID.randomUUID().toString(), 1000))
                    .isInstanceOf(BusinessException.class);
        }
        assertThat(gateway.circuitState()).isEqualTo(CircuitBreaker.State.OPEN);

        long start = System.nanoTime();
        assertThatThrownBy(() -> gateway.approve(UUID.randomUUID().toString(), 1000))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> {
                    assertThat(((BusinessException) e).errorCode()).isEqualTo(ErrorCode.PG_UNAVAILABLE);
                    assertThat(e.getCause()).isInstanceOf(CallNotPermittedException.class);
                });
        // PG 의 지연(50~150ms)을 기다리지 않고 즉시 실패해야 한다
        assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(50);
    }

    @Test
    void 정상일_때는_승인되고_같은_멱등키는_같은_거래를_돌려준다() {
        ResilientPaymentGateway gateway = new ResilientPaymentGateway(new FakePaymentGateway(0.0), new SimpleMeterRegistry());
        String key = UUID.randomUUID().toString();

        PaymentGateway.Approval first = gateway.approve(key, 1000);
        PaymentGateway.Approval again = gateway.approve(key, 1000);

        assertThat(again.transactionId()).isEqualTo(first.transactionId());
        assertThat(gateway.circuitState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }
}
