package com.concert.ticketing.notification;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * 오프셋 커밋 시점: enable-auto-commit=false + ack-mode=record.
 * 리스너 메서드가 정상 반환한 "뒤에" 오프셋을 커밋한다. 처리 중 서버가 죽으면 커밋 전이므로 다시 받는다(at-least-once).
 * 반대로 자동 커밋은 처리 전에 커밋될 수 있어 메시지를 잃을 수 있다(at-most-once 에 가까움).
 */
@Component
public class ReservationEventConsumer {

    private final ObjectMapper objectMapper;
    private final NotificationHandler handler;

    public ReservationEventConsumer(ObjectMapper objectMapper, NotificationHandler handler) {
        this.objectMapper = objectMapper;
        this.handler = handler;
    }

    @KafkaListener(topics = "${ticketing.outbox.topic}", groupId = "ticketing-notification")
    public void consume(ConsumerRecord<String, String> record) throws JsonProcessingException {
        handler.handle(objectMapper.readTree(record.value()));
    }
}
