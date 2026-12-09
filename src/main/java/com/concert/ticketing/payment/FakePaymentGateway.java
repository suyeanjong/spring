package com.concert.ticketing.payment;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 실제 PG 처럼 50~150ms 지연을 흉내 내고, 같은 멱등 키로 다시 승인하면 같은 거래 ID 를 돌려준다.
 * 가상 스레드 환경에서는 이 sleep(블로킹 I/O 대기) 동안 캐리어 스레드가 다른 작업을 처리한다.
 */
@Component
public class FakePaymentGateway implements PaymentGateway {

    private static final Logger log = LoggerFactory.getLogger(FakePaymentGateway.class);

    private final Map<String, Approval> approvals = new ConcurrentHashMap<>();
    private final double failureRate;

    /** @param failureRate 장애 주입 비율. 0.5 면 절반의 승인 요청이 PG 장애로 실패한다(서킷 브레이커 실습용). */
    public FakePaymentGateway(@Value("${ticketing.pg.failure-rate:0.0}") double failureRate) {
        this.failureRate = failureRate;
    }

    @Override
    public Approval approve(String idempotencyKey, int amount) {
        simulateLatency();
        if (ThreadLocalRandom.current().nextDouble() < failureRate) {
            throw new PgUnavailableException("PG 응답 오류(장애 주입)");
        }
        return approvals.computeIfAbsent(idempotencyKey,
                k -> new Approval("pg_" + UUID.randomUUID(), amount));
    }

    @Override
    public void cancel(String transactionId) {
        simulateLatency();
        approvals.values().removeIf(a -> a.transactionId().equals(transactionId));
        log.info("PG 승인 취소(보상 트랜잭션): {}", transactionId);
    }

    private static void simulateLatency() {
        try {
            Thread.sleep(ThreadLocalRandom.current().nextLong(50, 150));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
