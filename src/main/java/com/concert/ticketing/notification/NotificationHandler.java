package com.concert.ticketing.notification;

import com.concert.ticketing.outbox.ReservationEvents;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Clock;
import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * "처리 기록" 과 "알림 저장" 을 한 트랜잭션에 묶는다.
 * 알림 저장이 실패하면 처리 기록도 롤백 → Kafka 재전달 시 다시 처리된다.
 * 둘이 따로 커밋되면 "처리했다고 적었는데 알림은 없음" 또는 "알림이 두 번" 이 생긴다.
 */
@Service
public class NotificationHandler {

    static final String CONSUMER = "notification";

    private static final Logger log = LoggerFactory.getLogger(NotificationHandler.class);

    private final ProcessedEventRepository processedEventRepository;
    private final NotificationRepository notificationRepository;
    private final Clock clock;

    public NotificationHandler(ProcessedEventRepository processedEventRepository,
                               NotificationRepository notificationRepository, Clock clock) {
        this.processedEventRepository = processedEventRepository;
        this.notificationRepository = notificationRepository;
        this.clock = clock;
    }

    @Transactional
    public boolean handle(JsonNode envelope) {
        String eventId = required(envelope, "eventId").asText();
        String eventType = required(envelope, "eventType").asText();
        JsonNode payload = required(envelope, "payload");
        LocalDateTime now = LocalDateTime.now(clock);

        if (!processedEventRepository.markProcessed(eventId, CONSUMER, now)) {
            log.info("duplicate event skipped: {}", eventId);
            return false;
        }

        long memberId = required(payload, "memberId").asLong();
        long reservationId = required(payload, "reservationId").asLong();
        String message = switch (eventType) {
            case ReservationEvents.CONFIRMED -> "예매가 확정되었습니다. 예약번호 " + reservationId
                    + ", 결제금액 " + required(payload, "paidAmount").asInt() + "원";
            case ReservationEvents.CANCELLED -> "예약 " + reservationId + " 이(가) 취소되었습니다.";
            default -> null;
        };
        if (message != null) {
            notificationRepository.save(new Notification(memberId, message, now));
        }
        return true;
    }

    private static JsonNode required(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            throw new IllegalArgumentException("missing field: " + field);
        }
        return value;
    }
}
