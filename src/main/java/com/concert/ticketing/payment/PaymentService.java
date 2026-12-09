package com.concert.ticketing.payment;

import com.concert.ticketing.global.id.SnowflakeIdGenerator;
import com.concert.ticketing.global.metrics.TicketingMetrics;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 결제 흐름 (트랜잭션 경계가 핵심)
 *
 *   ① 멱등 키 선점 (Redis)
 *   ② quote: 짧은 읽기 전용 트랜잭션으로 금액 계산
 *   ③ PG 승인: 트랜잭션 밖. 외부 호출 동안 DB 커넥션·행 락을 붙잡고 있지 않는다.
 *   ④ confirm: 락을 걸고 재검증 → 좌석 SOLD, 예약 CONFIRMED, 결제·이벤트 저장 (한 트랜잭션)
 *   ⑤ ④가 실패하면 ③을 취소한다 = 보상 트랜잭션 (Saga 의 가장 작은 형태)
 *
 * PG 호출을 트랜잭션 안에 넣으면? PG 가 3초 걸리는 동안 커넥션과 좌석 행 락이 3초간 묶인다.
 * 동시 결제가 몰리면 커넥션 풀(20개)이 금방 바닥나고, 관계없는 조회 API 까지 커넥션을 못 얻어 장애가 번진다.
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final IdempotencyStore idempotencyStore;
    private final PaymentTxService txService;
    private final PaymentGateway gateway;
    private final ObjectMapper objectMapper;
    private final TicketingMetrics metrics;
    private final SnowflakeIdGenerator idGenerator;

    public PaymentService(IdempotencyStore idempotencyStore, PaymentTxService txService, PaymentGateway gateway,
                          ObjectMapper objectMapper, TicketingMetrics metrics, SnowflakeIdGenerator idGenerator) {
        this.idGenerator = idGenerator;
        this.idempotencyStore = idempotencyStore;
        this.txService = txService;
        this.gateway = gateway;
        this.objectMapper = objectMapper;
        this.metrics = metrics;
    }

    public PaymentResponse pay(Long memberId, String idempotencyKey, Long reservationId, Long couponId) {
        String fingerprint = reservationId + ":" + couponId;
        Optional<String> previous = idempotencyStore.begin(memberId, idempotencyKey, fingerprint);
        if (previous.isPresent()) {
            return fromJson(previous.get());   // 이미 처리된 요청: 다시 결제하지 않고 같은 응답
        }

        try {
            PaymentTxService.Quote quote = txService.quote(memberId, reservationId, couponId);
            long orderNo = idGenerator.nextId();   // DB INSERT 전에 번호가 필요하다 (PG·로그·고객 안내에 같은 번호)
            PaymentGateway.Approval approval = gateway.approve(idempotencyKey, quote.payAmount());

            PaymentResponse response;
            try {
                response = txService.confirm(memberId, reservationId, couponId, idempotencyKey, orderNo, quote);
            } catch (RuntimeException e) {
                log.warn("결제 확정 실패 → PG 승인 취소. reservation={}, reason={}", reservationId, e.getMessage());
                gateway.cancel(approval.transactionId());
                metrics.paymentCompensated();
                throw e;
            }

            idempotencyStore.complete(memberId, idempotencyKey, fingerprint, toJson(response));
            return response;
        } catch (RuntimeException e) {
            idempotencyStore.abort(memberId, idempotencyKey);
            throw e;
        }
    }

    private String toJson(PaymentResponse response) {
        try {
            return objectMapper.writeValueAsString(response);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private PaymentResponse fromJson(String json) {
        try {
            return objectMapper.readValue(json, PaymentResponse.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
