package com.concert.ticketing.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * "DB 에 저장" 과 "Kafka 로 발행" 을 한 트랜잭션으로 묶을 수 없다(서로 다른 시스템 → 2PC 필요).
 * 그래서 발행할 이벤트를 같은 DB 트랜잭션 안에서 outbox 테이블에 먼저 적고,
 * 별도의 릴레이(OutboxRelay)가 나중에 Kafka 로 보낸다 = Transactional Outbox 패턴.
 *
 * Propagation.MANDATORY: 반드시 바깥 비즈니스 트랜잭션 안에서만 호출되어야 한다.
 * 트랜잭션 없이 부르면 예외 → "이벤트만 저장되고 비즈니스 변경은 롤백" 같은 불일치를 컴파일 대신 런타임에 즉시 잡는다.
 */
@Component
public class OutboxRecorder {

    private final OutboxRepository outboxRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public OutboxRecorder(OutboxRepository outboxRepository, ObjectMapper objectMapper, Clock clock) {
        this.outboxRepository = outboxRepository;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(String aggregateType, Object aggregateId, String eventType, Object payload) {
        try {
            String json = objectMapper.writeValueAsString(payload);
            outboxRepository.save(new OutboxEvent(UUID.randomUUID().toString(), aggregateType,
                    String.valueOf(aggregateId), eventType, json, LocalDateTime.now(clock)));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("이벤트 직렬화 실패: " + eventType, e);
        }
    }
}
