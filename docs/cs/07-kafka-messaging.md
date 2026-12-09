# 07. Kafka 와 메시징 — 전달 보장, Outbox, 멱등 컨슈머

결제가 확정되면 사용자에게 알림을 보내야 합니다. 이 문서는 "결제 API 안에서 알림까지 바로 처리하면 안 되는 이유" 에서 출발해, 이벤트를 유실도 중복 처리도 없이 전달하는 구조를 다룹니다.

---

## Q1. 왜 메시지 큐(Kafka)를 쓰나요?

> **면접 문서** [Kafka](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#2bc495ae-c298) KAFKA-001, KAFKA-024 · [시스템 설계](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#d7478676-5a4e) SD-005<br>
> **CS 문서** [메시징](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#2b9bb9d1-7109)

**답변.** 결제 API 가 알림 저장, 이메일 발송, 통계 집계까지 직접 하면 세 가지 문제가 생깁니다. 응답 시간이 모든 후속 작업의 합만큼 길어지고, 알림 서비스가 느리거나 죽으면 결제까지 실패하며, 새로운 후속 작업이 생길 때마다 결제 코드를 고쳐야 합니다. 메시지 큐를 두면 결제는 "결제가 확정되었다" 는 이벤트만 발행하고 끝나고, 관심 있는 쪽이 각자 구독해서 처리합니다. 결합도가 낮아지고(발행자는 소비자를 모름), 장애가 격리되며(소비자가 죽어도 메시지는 쌓여 있다가 나중에 처리됨), 트래픽이 몰려도 소비자가 자기 속도로 처리할 수 있습니다(버퍼 역할).

**꼬리 질문.**
- *Kafka 와 RabbitMQ 의 차이는?* RabbitMQ 는 브로커가 메시지를 소비자에게 밀어 주고(push) 소비되면 지우는 전통적인 메시지 큐입니다. 라우팅이 유연하고 메시지 단위 처리에 강합니다. Kafka 는 메시지를 디스크의 로그에 순서대로 쌓아 두고 소비자가 자기 위치(오프셋)부터 당겨 가는(pull) 분산 로그입니다. 소비해도 지워지지 않아 여러 소비자 그룹이 같은 데이터를 각자 읽을 수 있고, 과거 오프셋으로 되돌아가 다시 읽을 수 있으며, 순차 디스크 쓰기와 배치 처리로 처리량이 매우 높습니다.

---

## Q2. Kafka 의 토픽, 파티션, 오프셋, 컨슈머 그룹을 설명해 주세요.

> **면접 문서** [Kafka](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#2bc495ae-c298) KAFKA-004, KAFKA-006, KAFKA-022, KAFKA-029<br>
> **CS 문서** [메시징](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#2b9bb9d1-7109)

```java
// global/config/KafkaConfig.java
return TopicBuilder.name(properties.outbox().topic()).partitions(3).replicas(1).build();
```

**답변.** 토픽은 메시지의 분류(예: `ticketing.reservation-events`)이고, 각 토픽은 여러 파티션으로 나뉩니다. 파티션은 추가만 가능한 로그로, 안의 메시지마다 0부터 증가하는 번호인 오프셋이 붙습니다. **순서는 파티션 안에서만 보장되고, 파티션끼리는 보장되지 않습니다.** 메시지를 어느 파티션에 넣을지는 메시지 키의 해시로 정하므로, 같은 키의 메시지는 항상 같은 파티션에 들어가 순서가 지켜집니다.

컨슈머 그룹은 같은 일을 나눠 하는 소비자들의 묶음입니다. 한 파티션은 그룹 안에서 한 소비자에게만 배정되므로, 파티션이 3개면 같은 그룹에서 최대 3개 인스턴스가 병렬로 소비할 수 있고, 4번째 인스턴스는 놉니다. 소비자가 추가되거나 죽으면 파티션 배정을 다시 하는데, 이를 리밸런싱이라고 하며 그동안 해당 파티션의 소비가 잠시 멈춥니다.

**이 프로젝트에서.** 메시지 키를 예약 ID 로 했습니다(`kafkaTemplate.send(topic, event.getAggregateId(), ...)`). 한 예약에 대한 이벤트(확정 → 취소)는 같은 파티션에 들어가 순서대로 처리되고, 서로 다른 예약은 여러 파티션에 퍼져 병렬로 처리됩니다. 순서가 필요한 범위(예약 하나)만큼만 순서를 보장하는 것이 병렬성과 순서의 절충점입니다.

---

## Q3. 메시지 전달 보장(At-Most-Once, At-Least-Once, Exactly-Once)은?

> **면접 문서** [Kafka](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#2bc495ae-c298) KAFKA-011, KAFKA-012, KAFKA-021, KAFKA-023, KAFKA-042 · [시스템 설계](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#d7478676-5a4e) SD-009, SD-010<br>
> **CS 문서** [메시징](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#2b9bb9d1-7109)

**답변.** **At-Most-Once** 는 최대 한 번 전달로 유실은 있을 수 있지만 중복은 없습니다. 메시지를 받자마자 "받았다" 고 기록(오프셋 커밋)한 뒤 처리하다 죽으면 그 메시지는 영영 처리되지 않습니다. **At-Least-Once** 는 최소 한 번 전달로 유실은 없지만 중복이 있을 수 있습니다. 처리를 끝낸 뒤 오프셋을 커밋하는데, 처리 후 커밋 전에 죽으면 재시작 시 같은 메시지를 다시 받습니다. **Exactly-Once** 는 정확히 한 번입니다. Kafka 는 프로듀서 멱등성과 트랜잭션으로 "Kafka 에서 읽어 Kafka 에 쓰는" 범위 안에서는 이를 지원하지만, 처리 결과를 DB 같은 외부 시스템에 쓰는 순간 Kafka 혼자서는 보장할 수 없습니다.

그래서 실무의 결론은 **"At-Least-Once 전달 + 멱등한 처리 = 효과상 정확히 한 번"** 입니다. 중복은 막을 수 없다고 인정하고, 같은 메시지를 두 번 처리해도 결과가 같게 만듭니다.

**이 프로젝트의 설정.**

```yaml
# application.yml
spring.kafka:
  producer:
    acks: all                       # 리더 + 모든 동기화 복제본(ISR)에 기록된 뒤 성공 응답
    properties:
      enable.idempotence: true      # 프로듀서 재시도로 같은 메시지가 두 번 기록되는 것 방지
  consumer:
    enable-auto-commit: false       # 자동 커밋 끔
  listener:
    ack-mode: record                # 리스너가 정상 반환한 뒤 그 레코드의 오프셋 커밋
```

`acks=all` 은 리더 브로커뿐 아니라 동기화된 복제본(ISR, In-Sync Replicas) 모두에 기록되어야 성공으로 응답합니다. 운영에서 복제본 3개와 `min.insync.replicas=2` 를 함께 쓰면 브로커 하나가 죽어도 확인받은 메시지는 잃지 않습니다. 프로듀서 멱등성은 프로듀서마다 ID 와 메시지 순번을 붙여, 네트워크 문제로 재전송한 메시지를 브로커가 중복으로 알아보고 버리게 합니다. 소비 쪽은 자동 커밋을 끄고 처리 후 커밋해서 At-Least-Once 를 만들었습니다.

---

## Q4. Transactional Outbox 패턴은 무엇이고 왜 필요한가요?

> **면접 문서** [시스템 설계](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#d7478676-5a4e) SD-028, SD-029, SD-030 · [데이터베이스](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#ec702b6a-e3e8) DB-079<br>
> **CS 문서** [이벤트 설계](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#e00a64d1-cced)

**답변.** 결제 확정은 "DB 에 결제 저장" 과 "Kafka 에 이벤트 발행" 두 가지를 해야 합니다. 그런데 DB 와 Kafka 는 서로 다른 시스템이라 하나의 트랜잭션으로 묶을 수 없습니다(분산 트랜잭션 2PC 는 느리고 Kafka 가 지원하지도 않음). 순서를 어떻게 해도 문제가 생깁니다.

DB 커밋 후 Kafka 로 보내면, 커밋과 발행 사이에 서버가 죽거나 Kafka 가 응답하지 않을 때 결제는 됐는데 이벤트는 사라집니다. Kafka 로 먼저 보내고 DB 커밋을 하면, 커밋이 실패해 롤백될 때 결제는 없는데 "결제 완료" 이벤트가 나갑니다. 트랜잭션 안에서 Kafka 로 보내도 같은 문제(발행은 됐는데 그 후 커밋 실패)가 남습니다.

Outbox 패턴은 발행할 이벤트를 **같은 DB 의 outbox 테이블에, 비즈니스 변경과 같은 트랜잭션으로** 저장합니다. 둘은 같은 DB 트랜잭션이므로 함께 커밋되거나 함께 롤백됩니다. 그리고 별도의 릴레이가 outbox 테이블을 읽어 Kafka 로 보냅니다.

```java
// payment/PaymentTxService.java  confirm() — 한 트랜잭션 안
seat.sell(memberId, now);
Payment payment = paymentRepository.save(...);
outboxRecorder.record(ReservationEvents.AGGREGATE, reservationId, ReservationEvents.CONFIRMED, ...);
```

```java
// outbox/OutboxRelay.java
List<OutboxEvent> batch = outboxRepository.lockPendingBatch(props.batchSize());  // FOR UPDATE SKIP LOCKED
for (OutboxEvent event : batch) {
    kafkaTemplate.send(props.topic(), event.getAggregateId(), envelope(event)).get(5, TimeUnit.SECONDS);
    event.markSent(LocalDateTime.now(clock));
}
```

릴레이는 Kafka 전송 성공을 확인한 뒤 SENT 로 표시합니다. 전송은 성공했는데 SENT 표시 전에 죽으면 다음 폴링에서 같은 이벤트를 다시 보냅니다. 즉 Outbox 는 **유실을 없애는 대신 중복을 허용** 하는 At-Least-Once 구조이고, 생겨난 중복은 소비하는 쪽이 이벤트 ID 로 걸러 냅니다(멱등 컨슈머).

**여러 릴레이가 동시에 돌면?** `SELECT ... FOR UPDATE SKIP LOCKED`(MySQL 8+)를 씁니다. 다른 릴레이가 이미 잠근 행은 기다리지 않고 건너뛰므로, 릴레이 여러 대가 서로를 막지도 않고 같은 이벤트를 동시에 집어 가지도 않습니다. 작업 큐를 DB 테이블로 구현할 때 쓰는 표준 기법입니다.

**전송 실패 시 멈추는 이유.** 한 이벤트 전송이 실패하면 그 배치의 나머지를 보내지 않고 멈춥니다. 뒤의 이벤트를 먼저 보내면 같은 예약의 이벤트 순서가 뒤바뀔 수 있기 때문입니다. 10번 실패한 이벤트는 FAILED 로 바꿔 운영자 확인 대상으로 둡니다.

**꼬리 질문.**
- *폴링 말고 다른 방법은?* CDC(Change Data Capture)입니다. Debezium 같은 도구가 MySQL 의 binlog(변경 로그)를 읽어 outbox 테이블에 INSERT 된 행을 Kafka 로 보냅니다. 폴링 지연과 DB 조회 부하가 없지만, Kafka Connect 같은 운영 구성 요소가 늘어납니다.
- *릴레이가 Kafka 응답을 기다리는 동안 DB 트랜잭션이 열려 있는데 괜찮나요?* 트레이드오프입니다. 잠근 행을 다른 릴레이가 못 가져가게 하려면 트랜잭션이 열려 있어야 합니다. 대신 배치 크기를 100으로 작게 하고 전송 타임아웃을 5초로 제한해 트랜잭션이 길어지는 것을 막았습니다.

---

## Q5. 멱등 컨슈머는 어떻게 구현하나요?

> **면접 문서** [시스템 설계](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#d7478676-5a4e) SD-010 · [Kafka](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#2bc495ae-c298) KAFKA-053<br>
> **CS 문서** [이벤트 설계](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#e00a64d1-cced)

```java
// notification/ProcessedEventRepository.java
int rows = jdbcTemplate.update(
        "insert ignore into processed_event (event_id, consumer, processed_at) values (?, ?, ?)",
        eventId, consumer, now);
return rows == 1;   // 1 → 처음 보는 이벤트, 0 → 중복
```

```java
// notification/NotificationHandler.java
@Transactional
public boolean handle(JsonNode envelope) {
    if (!processedEventRepository.markProcessed(eventId, CONSUMER, now)) {
        return false;                       // 이미 처리한 이벤트 → 아무것도 안 함
    }
    notificationRepository.save(new Notification(memberId, message, now));
    return true;
}
```

**답변.** 모든 이벤트에 고유 ID(UUID)를 붙여 발행하고, 소비자는 처리한 이벤트 ID 를 기록해 둡니다. 같은 ID 가 다시 오면 처리하지 않습니다. 구현의 핵심은 두 가지입니다.

첫째, "처리했는지 확인" 과 "처리했다고 기록" 을 SELECT 후 INSERT 로 나누지 않습니다. 그러면 같은 이벤트가 두 소비자에 거의 동시에 들어올 때(리밸런싱 중 등) 둘 다 "없음" 을 보고 통과합니다([02 문서](02-concurrency-lock.md)의 Check-Then-Act). 대신 `(event_id, consumer)` 를 기본 키로 둔 테이블에 바로 INSERT 를 시도하고, 영향받은 행 수로 처음인지 판단합니다. 기본 키 충돌은 DB 가 원자적으로 판정하므로 경쟁 조건이 없습니다.

둘째, "처리 기록" 과 "실제 처리(알림 저장)" 를 **같은 트랜잭션** 에 묶습니다. 따로 커밋하면 기록만 되고 알림 저장이 실패한 경우 재전달 시 "이미 처리함" 으로 건너뛰어 알림이 영영 안 생기고, 반대 순서면 알림이 두 번 생길 수 있습니다. 같은 트랜잭션이면 둘 다 되거나 둘 다 안 되고, 안 된 경우 오프셋도 커밋되지 않으므로 Kafka 가 다시 전달합니다. `IdempotentConsumerIT` 테스트가 같은 이벤트를 두 번 넣어 알림이 한 건만 생기는지 검증합니다.

---

## Q6. 처리할 수 없는 메시지(Poison Pill)는 어떻게 하나요?

> **면접 문서** [Kafka](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#2bc495ae-c298) KAFKA-033, KAFKA-043<br>
> **CS 문서** [메시징](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#2b9bb9d1-7109)

```java
// global/config/KafkaConfig.java
DefaultErrorHandler handler = new DefaultErrorHandler(
        new DeadLetterPublishingRecoverer(kafkaTemplate), new FixedBackOff(1000L, 3));
handler.addNotRetryableExceptions(JsonProcessingException.class, IllegalArgumentException.class);
```

**답변.** 형식이 깨진 메시지처럼 몇 번을 다시 시도해도 처리할 수 없는 메시지를 독이 든 알약(poison pill)이라고 합니다. 소비자가 이 메시지에서 계속 실패하면 오프셋이 앞으로 가지 못해 그 파티션의 뒤 메시지가 전부 막힙니다. 그래서 일시적 오류(DB 잠깐 끊김)를 위해 1초 간격으로 3번 재시도하고, 그래도 실패하면 메시지를 데드 레터 토픽(`{topic}-dlt`)으로 옮기고 다음 메시지로 넘어갑니다. JSON 파싱 오류처럼 재시도해도 소용없는 예외는 재시도 없이 바로 DLT 로 보냅니다. DLT 에 쌓인 메시지는 운영자가 원인을 고친 뒤 다시 원래 토픽으로 흘려보낼 수 있습니다. DLT 는 원본과 같은 파티션 번호로 보내므로 파티션 수를 원본과 맞췄습니다.
