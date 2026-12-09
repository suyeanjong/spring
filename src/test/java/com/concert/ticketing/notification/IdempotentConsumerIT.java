package com.concert.ticketing.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.concert.ticketing.support.IntegrationTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class IdempotentConsumerIT extends IntegrationTestSupport {

    @Autowired NotificationHandler handler;
    @Autowired NotificationRepository notificationRepository;
    @Autowired ObjectMapper objectMapper;

    @Test
    void 같은_이벤트가_두_번_전달되어도_알림은_한_번만_만들어진다() throws Exception {
        long memberId = 701L;
        JsonNode envelope = objectMapper.readTree("""
                {"eventId":"%s","eventType":"ReservationConfirmed","aggregateType":"Reservation",
                 "aggregateId":"9999","occurredAt":"2027-01-01T00:00:00",
                 "payload":{"reservationId":9999,"memberId":%d,"seatId":1,"paidAmount":1000,"discount":0}}
                """.formatted(UUID.randomUUID(), memberId));

        boolean first = handler.handle(envelope);
        boolean second = handler.handle(envelope);   // at-least-once 전달로 인한 중복 수신을 흉내

        assertThat(first).isTrue();
        assertThat(second).isFalse();
        assertThat(notificationRepository.countByMemberId(memberId)).isEqualTo(1);
    }
}
