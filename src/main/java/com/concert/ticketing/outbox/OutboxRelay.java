package com.concert.ticketing.outbox;

import com.concert.ticketing.global.config.TicketingProperties;
import com.concert.ticketing.global.metrics.TicketingMetrics;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * outbox 테이블의 PENDING 이벤트를 Kafka 로 옮기는 릴레이 (Polling Publisher).
 *
 * 전달 보장 = At-Least-Once:
 *   Kafka 전송 성공 → (이 사이에 서버가 죽으면) → SENT 표시 실패 → 다음 폴링에서 같은 이벤트를 또 보낸다.
 *   즉 중복은 생길 수 있지만 유실은 없다. 중복은 컨슈머가 eventId 로 걸러낸다(멱등 컨슈머).
 *   "정확히 한 번" 은 전송 측만으로 만들 수 없고, at-least-once + 멱등 처리로 "효과상 한 번" 을 만든다.
 *
 * 순서: 메시지 key = aggregateId(예약 ID). Kafka 는 같은 key 를 같은 파티션에 넣으므로
 *   한 예약에 대한 이벤트(확정 → 취소 등)는 순서가 보장된다. 다른 예약끼리는 순서가 없다.
 *
 * 대안: Debezium 같은 CDC 로 binlog 를 읽어 발행 → 폴링 지연·DB 부하가 없지만 운영 구성 요소가 늘어난다.
 */
@Component
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxRepository outboxRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;
    private final TicketingProperties.Outbox props;
    private final TicketingMetrics metrics;
    private final Clock clock;

    public OutboxRelay(OutboxRepository outboxRepository, KafkaTemplate<String, String> kafkaTemplate,
                       TransactionTemplate transactionTemplate, ObjectMapper objectMapper,
                       TicketingProperties properties, TicketingMetrics metrics, Clock clock) {
        this.outboxRepository = outboxRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.transactionTemplate = transactionTemplate;
        this.objectMapper = objectMapper;
        this.props = properties.outbox();
        this.metrics = metrics;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${ticketing.outbox.poll-interval-ms:500}")
    public void relay() {
        try {
            Integer sent = transactionTemplate.execute(status -> publishBatch());
            if (sent != null && sent > 0) {
                metrics.outboxPublished(sent);
            }
        } catch (RuntimeException e) {
            log.warn("outbox relay failed: {}", e.getMessage());
        }
    }

    /**
     * SKIP LOCKED 로 잡은 행들은 이 트랜잭션이 끝날 때까지 다른 릴레이가 건드리지 못한다.
     * 트레이드오프: Kafka 응답을 기다리는 동안 DB 트랜잭션이 열려 있다 → 배치 크기를 작게(100) 유지.
     */
    private int publishBatch() {
        List<OutboxEvent> batch = outboxRepository.lockPendingBatch(props.batchSize());
        int sent = 0;
        for (OutboxEvent event : batch) {
            try {
                kafkaTemplate.send(props.topic(), event.getAggregateId(), envelope(event))
                        .get(5, TimeUnit.SECONDS);
                event.markSent(LocalDateTime.now(clock));
                sent++;
            } catch (Exception e) {
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                event.markAttemptFailed();
                metrics.outboxFailed();
                log.warn("outbox publish failed id={} : {}", event.getId(), e.getMessage());
                break;   // 순서 보장을 위해 실패한 지점에서 멈추고 다음 폴링에 이어서 보낸다
            }
        }
        return sent;
    }

    private String envelope(OutboxEvent event) throws Exception {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("eventId", event.getEventId());
        node.put("eventType", event.getEventType());
        node.put("aggregateType", event.getAggregateType());
        node.put("aggregateId", event.getAggregateId());
        node.put("occurredAt", event.getCreatedAt().toString());
        node.set("payload", objectMapper.readTree(event.getPayload()));
        return objectMapper.writeValueAsString(node);
    }
}
