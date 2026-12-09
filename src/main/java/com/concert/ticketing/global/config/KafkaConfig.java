package com.concert.ticketing.global.config;

import com.fasterxml.jackson.core.JsonProcessingException;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
public class KafkaConfig {

    /**
     * 파티션 3개 = 같은 컨슈머 그룹에서 최대 3개 인스턴스가 병렬로 소비할 수 있다.
     * replicas 1 은 로컬 개발용. 운영은 replicas 3 + min.insync.replicas 2 + acks=all 로
     * 브로커 1대가 죽어도 확인 응답한 메시지를 잃지 않게 한다.
     */
    @Bean
    public NewTopic reservationEventsTopic(TicketingProperties properties) {
        return TopicBuilder.name(properties.outbox().topic()).partitions(3).replicas(1).build();
    }

    /** DLT 는 원본과 같은 파티션 번호로 보내므로 파티션 수를 맞춘다. */
    @Bean
    public NewTopic reservationEventsDeadLetterTopic(TicketingProperties properties) {
        return TopicBuilder.name(properties.outbox().topic() + "-dlt").partitions(3).replicas(1).build();
    }

    /**
     * 처리 실패 시 1초 간격으로 3번 재시도, 그래도 실패하면 {topic}-dlt 로 보내고 다음 메시지로 넘어간다.
     * 재시도 없이 무한 실패하면 그 파티션 전체가 막힌다(poison pill) → DLT 로 격리하는 것이 핵심.
     * 메시지 형식 오류처럼 재시도해도 소용없는 예외는 바로 DLT 로.
     */
    @Bean
    public DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafkaTemplate) {
        DefaultErrorHandler handler = new DefaultErrorHandler(
                new DeadLetterPublishingRecoverer(kafkaTemplate), new FixedBackOff(1000L, 3));
        handler.addNotRetryableExceptions(JsonProcessingException.class, IllegalArgumentException.class);
        return handler;
    }
}
