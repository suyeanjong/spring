package com.concert.ticketing.payment;

/**
 * 외부 결제 대행사(PG) 추상화. 실제 PG(토스페이먼츠 등) 대신 FakePaymentGateway 를 쓴다.
 * 외부 API 는 느리고 실패할 수 있으므로 DB 트랜잭션 "밖" 에서 호출한다 (PaymentService 참고).
 */
public interface PaymentGateway {

    /** @param idempotencyKey PG 에도 같은 키를 넘겨, 네트워크 재시도로 이중 승인되지 않게 한다 */
    Approval approve(String idempotencyKey, int amount);

    void cancel(String transactionId);

    record Approval(String transactionId, int amount) {
    }
}
