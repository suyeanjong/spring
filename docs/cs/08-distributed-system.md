# 08. 대규모 트래픽과 분산 시스템 — 대기열, 레이트 리밋, Saga

예매 오픈 순간에는 평소의 수십~수백 배 트래픽이 몇 초 안에 몰립니다. 이 문서는 그 트래픽을 "다 처리하려고 하지 않고 통제하는" 방법과, 여러 시스템에 걸친 작업의 일관성을 지키는 방법을 다룹니다.

---

## Q1. 트래픽이 순간적으로 폭증하면 어떻게 대응하나요? (대기열)

> **면접 문서** [시스템 설계](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#d7478676-5a4e) SD-101 · [데이터베이스](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#ec702b6a-e3e8) DB-066 · [Redis](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#8a29e968-d874) REDIS-027<br>
> **CS 문서** [성능과 안정성](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#364744fe-b35c)

**답변.** 서버를 늘리는 것(수평 확장)만으로는 한계가 있습니다. 애플리케이션 서버는 늘려도 결국 하나의 DB 와 하나의 좌석 행으로 경쟁이 모이기 때문입니다. 오히려 서버가 많을수록 DB 커넥션 요청이 늘어 DB 가 먼저 쓰러집니다. 그래서 "들어오는 속도" 와 "처리하는 속도" 를 분리합니다. 들어온 요청은 가벼운 저장소(Redis)에 줄을 세워 두고, 시스템이 감당할 수 있는 속도로만 안으로 들여보냅니다. 생산자-소비자 문제에서 버퍼로 두 쪽의 속도 차이를 흡수하는 것과 같은 원리입니다.

```java
// queue/QueueAdmitScheduler.java — 1초마다
lock.runIfAcquired("scheduler:queue-admit", Duration.ofMillis(900), () -> {
    for (String id : queueService.concertsWithQueue()) {
        queueService.admit(Long.valueOf(id));   // 맨 앞 N 명에게 입장 토큰(TTL 10분) 발급
    }
});
```

```java
// reservation/application/ReservationService.java — 예매 진입 전 검사
queueService.assertAdmitted(concertId, memberId);   // 입장 토큰이 없으면 403
```

**흐름.** 사용자가 `POST /api/concerts/{id}/queue` 로 줄을 서면 Sorted Set 에 진입 시각을 점수로 추가됩니다. 클라이언트는 몇 초마다 `GET .../queue/me` 로 순번과 예상 대기 시간을 확인합니다. 스케줄러가 1초마다 맨 앞 50명을 꺼내 10분짜리 입장 토큰을 발급하면, 그 사용자는 상태가 ACTIVE 로 바뀌고 좌석 API 를 쓸 수 있습니다. 결과적으로 DB 에 닿는 좌석 요청은 초당 약 50명 분량으로 제한됩니다.

**설계 포인트.**
- 순번 조회는 Redis 만 보고 DB 를 건드리지 않습니다. 대기 중인 수만 명의 폴링이 DB 로 가면 대기열을 둔 의미가 없기 때문입니다.
- 서버가 여러 대여도 입장 처리는 분산 락으로 한 대만 실행해서 입장 속도를 정확히 지킵니다. 여러 대가 각자 50명씩 들이면 실제로는 50 × 서버 수가 들어갑니다.
- 입장 토큰에 TTL 을 둬서, 입장하고 떠난 사람이 자리를 영원히 차지하지 않게 합니다.

**꼬리 질문.**
- *폴링 대신 푸시(SSE, WebSocket)는?* 서버가 순번 변화를 바로 알려 주므로 요청 수가 줄지만, 수만 개의 연결을 서버가 계속 들고 있어야 하고 로드밸런서·서버 재배포 시 연결 관리가 복잡합니다. 폴링은 단순하고 무상태라 서버를 자유롭게 늘리고 줄일 수 있습니다. 폴링 간격을 순번에 따라 늘리는(앞 순번은 자주, 뒷 순번은 드물게) 식으로 요청 수를 줄일 수 있습니다.

---

## Q2. 레이트 리미팅 알고리즘을 비교해 주세요.

> **면접 문서** [네트워크](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#930b8fd7-f014) NET-111 · [시스템 설계](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#d7478676-5a4e) SD-096<br>
> **CS 문서** [성능과 안정성](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#364744fe-b35c)

**답변.** 레이트 리미팅은 한 클라이언트가 일정 시간에 보낼 수 있는 요청 수를 제한해 남용과 과부하를 막습니다.

**고정 윈도우 카운터** 는 "12:00:00~12:00:59 에 100회" 처럼 시간을 칸으로 나눠 셉니다. 구현이 가장 단순하지만, 12:00:59 에 100회, 12:01:00 에 100회를 보내면 2초 사이에 200회가 통과하는 경계 문제가 있습니다. **슬라이딩 윈도우 로그** 는 요청마다 시각을 저장해 "지금부터 1분 전까지" 를 정확히 셉니다. 정확하지만 요청마다 기록을 저장해 메모리가 많이 듭니다. **슬라이딩 윈도우 카운터** 는 이전 칸과 현재 칸의 카운트를 시간 비율로 섞어 근사합니다. **토큰 버킷** 은 버킷에 일정 속도로 토큰이 차고(최대 용량까지), 요청마다 토큰 하나를 꺼냅니다. 평균 속도는 보충 속도로 제한되면서, 버킷에 모인 만큼의 순간적인 몰림(burst)은 허용합니다. **리키 버킷** 은 요청을 큐에 넣고 일정 속도로만 흘려보내 출력 속도를 완전히 평탄하게 만듭니다.

```lua
-- resources/scripts/token_bucket.lua
local t = redis.call('TIME')                                     -- Redis 서버 시각 하나만 기준
local now = tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)
...
local elapsed = math.max(0, now - ts)
tokens = math.min(capacity, tokens + elapsed * rate / 1000)      -- 흐른 시간만큼 보충
if tokens >= requested then tokens = tokens - requested; allowed = 1 end
```

**이 프로젝트에서.** 토큰 버킷(용량 20, 초당 10개 보충)을 Redis Lua 로 구현했습니다. 사람이 버튼을 누르는 패턴은 잠깐 몰렸다 쉬는 형태라 버스트를 허용하는 토큰 버킷이 자연스럽습니다. 매 요청마다 토큰을 "계산" 하므로 타이머로 토큰을 채우는 작업이 따로 필요 없습니다(lazy refill). 시각은 각 앱 서버의 시계가 아니라 Redis 의 `TIME` 하나만 쓰는데, 서버마다 시계가 조금씩 다르면 토큰 계산이 어긋나기 때문입니다. 이 스크립트는 실제 Redis 에서 용량 5로 7번 연속 호출해 5번만 허용되고, 2초 뒤 토큰이 2개 보충되는 것을 확인했습니다.

**Redis 가 죽으면?** 레이트 리미터는 요청을 통과시킵니다(fail-open). 보호 장치의 장애 때문에 서비스 전체가 멈추는 것보다 낫다는 판단입니다. 결제처럼 보호가 더 중요한 곳이라면 거절하는(fail-closed) 선택도 가능하며, 이것이 가용성과 안전성 사이의 트레이드오프입니다.

---

## Q3. 여러 시스템에 걸친 작업의 일관성은 어떻게 지키나요? (2PC vs Saga)

> **면접 문서** [시스템 설계](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#d7478676-5a4e) SD-014, SD-015, SD-016, SD-017, SD-018, SD-019, SD-022 · [데이터베이스](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#ec702b6a-e3e8) DB-057<br>
> **CS 문서** [이벤트 설계](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#e00a64d1-cced)

**답변.** 결제는 우리 DB 와 외부 결제 대행사(PG), 두 시스템에 걸친 작업입니다. 둘을 하나의 트랜잭션처럼 묶는 고전적인 방법이 2단계 커밋(2PC)입니다. 조정자가 모든 참여자에게 "커밋할 준비가 됐나?" 를 묻고(Prepare), 모두 "예" 면 커밋을 지시합니다. 하지만 준비 단계 동안 모든 참여자가 락을 잡고 기다려야 해서 느리고, 조정자가 죽으면 참여자들이 무한정 기다리는 문제가 있으며, 무엇보다 외부 PG 나 Kafka 는 2PC 에 참여하지 않습니다.

그래서 쓰는 것이 **Saga** 입니다. 큰 작업을 각자 로컬 트랜잭션으로 끝나는 단계들로 나누고, 중간에 실패하면 이미 끝난 단계를 되돌리는 **보상 트랜잭션** 을 실행합니다. 롤백이 아니라 "반대 동작" 이라는 점이 중요합니다. 이미 승인된 결제를 없던 일로 만들 수는 없고, 승인 취소라는 새 동작을 해야 합니다.

```java
// payment/PaymentService.java
PaymentGateway.Approval approval = gateway.approve(idempotencyKey, quote.payAmount());   // 단계 1: PG 승인
try {
    response = txService.confirm(memberId, reservationId, couponId, idempotencyKey, quote); // 단계 2: DB 확정
} catch (RuntimeException e) {
    gateway.cancel(approval.transactionId());                                               // 보상: 승인 취소
    metrics.paymentCompensated();
    throw e;
}
```

PG 승인은 됐는데 그 사이 좌석 점유가 만료되어 DB 확정이 실패하면, PG 승인을 취소해 돈이 빠져나가지 않게 합니다. Grafana 의 `payment compensated` 지표로 보상이 얼마나 일어나는지 볼 수 있습니다.

**꼬리 질문.**
- *보상 트랜잭션 자체가 실패하면?* 재시도해야 합니다. 그래서 보상 동작도 멱등해야 합니다(같은 취소를 두 번 해도 한 번 한 것과 같음). 실서비스에서는 "취소 필요" 를 outbox 에 기록해 성공할 때까지 재시도하고, 끝내 실패하면 운영자에게 알립니다. 이 프로젝트의 가짜 PG 는 이 부분을 단순화했습니다.
- *Saga 의 두 방식은?* 각 서비스가 이벤트를 듣고 다음 단계를 스스로 진행하는 코레오그래피(choreography)와, 중앙 조정자가 순서를 지휘하는 오케스트레이션(orchestration)이 있습니다. 이 프로젝트의 결제 흐름은 `PaymentService` 가 순서를 지휘하는 작은 오케스트레이션이고, 결제 후 알림은 이벤트로 이어지는 코레오그래피입니다.

---

## Q4. CAP 정리를 이 프로젝트에 적용하면?

> **면접 문서** [시스템 설계](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#d7478676-5a4e) SD-059, SD-060, SD-061, SD-065 · [데이터베이스](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#ec702b6a-e3e8) DB-074<br>
> **CS 문서** [합의와 일관성](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#37f4fc1e-a4bc)

**답변.** CAP 정리는 네트워크 분할(P, 노드 사이 통신이 끊김)이 생겼을 때 일관성(C, 모든 노드가 같은 최신 값을 보여 줌)과 가용성(A, 모든 요청에 응답함) 중 하나를 포기해야 한다는 것입니다. 분할은 피할 수 없으므로 실제 선택은 "분할 시 C 냐 A 냐" 입니다. 확장판인 PACELC 는 분할이 없을 때도 지연 시간(L)과 일관성(C) 사이의 선택이 있다고 덧붙입니다.

이 프로젝트는 데이터마다 다른 선택을 했습니다. **좌석·결제는 일관성** 을 택했습니다. 단일 MySQL 을 원본으로 두고, 확실하지 않으면 요청을 실패시킵니다(락 획득 실패 시 409, 커넥션 획득 실패 시 에러). 좌석을 두 번 파는 것보다 잠시 실패하는 게 낫기 때문입니다. **알림은 가용성** 을 택했습니다. 결제 응답 시점에 알림이 아직 없어도 되고, Kafka 를 거쳐 몇 초 뒤 생깁니다(최종 일관성, eventual consistency). **레이트 리미터는 가용성** 을 택해 Redis 장애 시 통과시킵니다. **좌석 목록 조회** 는 캐시하지 않아 일관성 쪽에 가깝게 두었습니다.

---

## Q5. 같은 작업을 여러 서버 중 한 대만 실행하게 하려면? (스케줄러 중복 실행)

> **면접 문서** [시스템 설계](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#d7478676-5a4e) SD-081<br>
> **CS 문서** [합의와 일관성](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#37f4fc1e-a4bc)

**답변.** 서버를 3대로 늘리면 `@Scheduled` 작업도 3대에서 동시에 돕니다. 만료 배치가 세 번 도는 정도는 결과가 같아(멱등) 낭비일 뿐이지만, 대기열 입장 처리는 세 번 돌면 입장 인원이 세 배가 되어 동작이 바뀝니다. 그래서 스케줄러 본문을 분산 락으로 감싸, 락을 잡은 한 대만 실행하고 나머지는 기다리지 않고 건너뛰게 했습니다(`RedisDistributedLock.runIfAcquired`). 같은 문제를 푸는 라이브러리로 ShedLock 이 있고, 쿠버네티스에서는 리더 선출(Lease 오브젝트)이나 CronJob 으로 따로 떼어 내는 방법도 있습니다.
