# 10. 장애 격리와 확장 — 서킷 브레이커, 2단계 캐시, 분산 ID, 읽기 분리, CORS, 추적

면접 문서의 시스템 설계·Redis·DB·네트워크 탭에 있지만 01~09 에서 코드로 다루지 않았던 질문들을 기능으로 구현하고 정리한 문서입니다.

---

## Q1. 서킷 브레이커와 벌크헤드는 무엇이고 왜 필요한가요?

> **면접 문서** [시스템 설계](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#d7478676-5a4e) SD-097, SD-098, SD-101<br>
> **CS 문서** [성능과 안정성](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#364744fe-b35c)

```java
// payment/ResilientPaymentGateway.java
Supplier<Approval> guarded = Bulkhead.decorateSupplier(bulkhead,
        CircuitBreaker.decorateSupplier(circuitBreaker, call));
try {
    return guarded.get();
} catch (CallNotPermittedException e) {
    throw new BusinessException(ErrorCode.PG_UNAVAILABLE, e);   // 차단기 OPEN: PG 를 부르지도 않음
} catch (BulkheadFullException e) {
    throw new BusinessException(ErrorCode.PG_BUSY, e);
}
```

**답변.** 외부 시스템이 죽는 것보다 더 위험한 건 **느려지는 것** 입니다. 결제 대행사(PG)가 응답을 10초씩 끌면, 결제 요청마다 스레드와 메모리가 10초씩 묶이고 그게 쌓여 결국 PG 와 상관없는 공연 조회까지 느려집니다. 장애 하나가 시스템 전체로 번지는 이 현상을 연쇄 장애(cascading failure)라고 하고, 이를 끊는 두 도구가 벌크헤드와 서킷 브레이커입니다.

**벌크헤드(격벽)** 는 배의 격벽에서 온 이름으로, 특정 의존성에 쓸 수 있는 자원의 상한을 정해 한 구역의 침수가 배 전체로 번지지 않게 합니다. 이 프로젝트는 PG 동시 호출을 30개로 제한하고, 자리가 없으면 200ms 만 기다린 뒤 거절합니다. PG 가 아무리 느려져도 PG 때문에 묶이는 요청은 최대 30개입니다.

**서킷 브레이커(차단기)** 는 전기 차단기처럼 이상을 감지하면 회로를 끊습니다. 평소에는 CLOSED 상태로 호출을 그대로 통과시키면서 최근 20건의 결과를 셉니다. 실패(또는 2초 넘는 느린 호출)가 50%를 넘으면 OPEN 으로 바뀌어, 10초 동안은 PG 를 아예 부르지 않고 즉시 실패합니다. 사용자는 타임아웃을 기다리지 않고 바로 "잠시 후 다시" 안내를 받고, PG 는 요청 폭탄에서 벗어나 회복할 시간을 얻습니다. 10초 뒤에는 HALF_OPEN 으로 3건만 시험 삼아 보내 보고, 성공하면 CLOSED, 실패하면 다시 OPEN 입니다.

순서는 벌크헤드를 바깥에, 서킷 브레이커를 안쪽에 두었습니다. 벌크헤드가 거절한 호출은 "우리가 바빠서" 실패한 것이지 PG 가 아파서가 아니므로, 서킷 브레이커의 실패율에 섞이면 안 되기 때문입니다.

**확인 방법.** `PG_FAILURE_RATE=0.6` 으로 앱을 띄우고 결제를 반복하면, Grafana 의 "PG 서킷 브레이커 상태" 패널이 CLOSED → OPEN → HALF_OPEN 으로 바뀌는 것이 보입니다. `ResilientPaymentGatewayTest` 는 PG 가 계속 실패할 때 10번째 호출 뒤 차단기가 열리고, 그 다음 호출은 PG 지연(50~150ms)을 기다리지 않고 50ms 안에 실패하는지 검증합니다.

**꼬리 질문.**
- *보상(승인 취소) 호출도 차단기를 거치나요?* 거치지 않게 했습니다. 차단기가 열렸다고 취소를 건너뛰면 돈만 빠져나간 상태가 남습니다. 취소는 반드시 시도하고, 실패하면 재시도 대상으로 기록해야 합니다.
- *재시도(retry)는 왜 안 넣었나요?* 장애 중인 시스템에 재시도를 퍼부으면 부하가 몇 배로 늘어 회복을 방해합니다(retry storm). 재시도를 넣는다면 횟수 제한, 지수 백오프와 지터, 그리고 멱등성이 보장된 호출에만 써야 합니다. 이 프로젝트의 PG 호출은 멱등 키를 넘기므로 재시도해도 이중 승인은 없지만, 차단기와 함께 쓸 때는 재시도가 차단기 바깥에 있어야 OPEN 상태에서 즉시 멈춥니다.

---

## Q2. 로컬 캐시와 분산 캐시를 함께 쓰면 어떤 문제가 있고 어떻게 해결하나요?

> **면접 문서** [시스템 설계](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#d7478676-5a4e) SD-099 · [Redis](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#8a29e968-d874) REDIS-006, REDIS-009<br>
> **CS 문서** [전략과 저장소](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#53b6b14b-d9d0)

```java
// concert/application/ConcertCacheFacade.java
public ConcertResponse getConcert(Long concertId) {
    return local.get(concertId, concertService::getConcert);   // L1 Caffeine → L2 Redis(@Cacheable) → MySQL
}

@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
public void onConcertChanged(ConcertChangedEvent event) {
    cacheManager.getCache(CacheNames.CONCERT).evict(event.concertId());               // L2 삭제
    redis.convertAndSend(INVALIDATION_CHANNEL, String.valueOf(event.concertId()));    // 모든 서버에 방송
}
```

**답변.** 예매 오픈 순간에는 모든 사용자가 같은 공연 하나를 조회합니다. Redis 캐시만 있으면 Redis 는 빠르지만 그 키 하나가 있는 노드로 요청이 전부 몰리는 핫 키 문제가 생기고, 요청마다 네트워크 왕복도 듭니다. 그래서 각 서버의 JVM 메모리에 Caffeine 로컬 캐시(L1)를 한 겹 더 두었습니다. 대부분의 조회가 L1 에서 끝나고, Redis 까지 가는 요청은 "서버 수 × L1 만료 주기당 1회" 정도로 줄어듭니다.

로컬 캐시의 근본 문제는 **서버마다 따로 있다** 는 것입니다. 서버 A 에서 공연 제목을 고쳐도 서버 B 의 L1 에는 옛 제목이 남습니다. 이를 해결하기 위해 수정이 커밋되면 Redis Pub/Sub 채널로 "이 공연이 바뀌었다" 를 방송하고, 모든 서버가 구독하고 있다가 각자의 L1 에서 그 키를 지웁니다(`global/cache/CacheInvalidationConfig.java`).

두 가지를 더 신경 썼습니다. 첫째, **무효화 시점을 커밋 뒤로** 미뤘습니다. `@CacheEvict` 를 트랜잭션 메서드에 붙이면 커밋보다 먼저 캐시가 지워질 수 있고, 그 틈에 들어온 조회가 아직 커밋 전의 옛 값을 DB 에서 읽어 캐시를 다시 채워 버립니다. 그래서 `@TransactionalEventListener(AFTER_COMMIT)` 에서 지웁니다. 둘째, **Pub/Sub 은 유실될 수 있다** 는 점입니다. Redis Pub/Sub 은 메시지를 저장하지 않고 그 순간 연결된 구독자에게만 보내는 방식(fire-and-forget)이라, 네트워크가 잠깐 끊긴 서버는 메시지를 놓칩니다. 그래서 L1 의 TTL 을 30초로 짧게 두어, 최악의 경우에도 30초 뒤에는 맞춰지게 했습니다. 유실 없는 전달이 필요하면 소비자별 위치를 기억하는 Redis Streams 나 Kafka 를 씁니다.

**꼬리 질문.**
- *L1 TTL 을 짧게 하면 캐시 효과가 줄지 않나요?* 공연 정보 조회가 초당 수천 건이라면 30초 TTL 에서도 적중률은 99%를 훌쩍 넘습니다. Grafana 의 "공연 L1 캐시 적중률" 패널로 확인할 수 있습니다. TTL 은 "허용 가능한 최대 불일치 시간" 으로 정합니다.
- *좌석 상태도 L1 에 넣으면?* 초 단위로 바뀌는 데이터를 서버마다 따로 들고 있으면 서버마다 다른 좌석 지도를 보여 주게 됩니다. 좌석은 캐시하지 않는다는 01~09 의 결정이 여기서도 유지됩니다.

---

## Q3. 분산 환경에서 고유 ID 는 어떻게 만드나요?

> **면접 문서** [시스템 설계](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#d7478676-5a4e) SD-100 · [데이터베이스](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#ec702b6a-e3e8) DB-001, DB-035<br>
> **CS 문서** [분산 저장](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#58755b15-cef5) · [인덱스](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#221a1dc9-3e34)

```java
// global/id/SnowflakeIdGenerator.java
//   0 | 41비트 타임스탬프(ms) | 10비트 노드 ID | 12비트 순번
return ((now - EPOCH) << (NODE_BITS + SEQUENCE_BITS)) | (nodeId << SEQUENCE_BITS) | sequence;
```

**답변.** 결제 주문번호는 PG, 영수증, 고객센터처럼 외부에 노출되고, PG 를 호출하기 **전에** 정해져 있어야 합니다. DB 의 AUTO_INCREMENT 는 INSERT 를 해야만 값이 생기고, 1, 2, 3 으로 이어져 하루 주문량이 그대로 드러나며, DB 를 여러 대로 나누면(샤딩) 번호가 겹칩니다. UUID 는 어디서든 만들 수 있지만 128비트로 크고, 무작위인 v4 는 시간 순서가 없어서 B+Tree 인덱스의 아무 위치에나 끼어들어 페이지 분할이 잦아집니다.

Snowflake 는 64비트 안에 "밀리초 타임스탬프 + 노드 번호 + 같은 밀리초 안의 순번" 을 넣습니다. DB 를 거치지 않고 각 서버가 혼자 만들 수 있고, 노드 번호가 다르면 절대 겹치지 않으며, 시간순으로 증가해서 인덱스 맨 끝에 차곡차곡 붙습니다. 한 노드에서 1ms 에 4,096개까지 만들 수 있고, 41비트 타임스탬프로 약 69년을 씁니다. 이 구현은 가상 스레드 50개로 10만 개를 동시에 만들어 중복이 없는지, 값이 항상 증가하는지를 실제로 실행해 확인했습니다(`SnowflakeIdGeneratorTest`).

**까다로운 부분 두 가지.** 첫째, **시계가 뒤로 가는 경우** 입니다. NTP 가 시계를 보정해 시간이 거꾸로 가면 이미 쓴 타임스탬프가 다시 나와 ID 가 겹칠 수 있습니다. 그래서 5ms 이내면 따라잡을 때까지 기다리고, 그 이상이면 ID 생성을 거부합니다. 둘째, **JavaScript 의 숫자 정밀도** 입니다. 실제로 만들어진 ID 가 2^53 을 넘었는데, JavaScript 의 `Number` 는 2^53 까지만 정확하므로 그대로 JSON 숫자로 보내면 프론트에서 뒷자리가 바뀝니다. 그래서 응답의 `orderNo` 는 문자열로 내보냅니다.

**꼬리 질문.**
- *노드 ID 는 어떻게 겹치지 않게 주나요?* 환경 변수 `NODE_ID` 로 받습니다. 쿠버네티스라면 StatefulSet 의 순번(pod-0, pod-1)을 쓰거나, 기동 시 Redis `INCR` 로 번호를 받아 TTL 로 점유하는 방법이 있습니다.
- *UUID v7 은?* 시간순 정렬이 되는 UUID 로, 인덱스 문제를 해결하면서 노드 번호 관리가 필요 없습니다. 대신 128비트이고 숫자가 아니라 사람이 읽거나 부르기 어렵습니다.

---

## Q4. 읽기 트래픽이 많으면 DB 를 어떻게 확장하나요? (읽기/쓰기 분리)

> **면접 문서** [데이터베이스](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#ec702b6a-e3e8) DB-016, DB-056, DB-058, DB-066 · [시스템 설계](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#d7478676-5a4e) SD-074, SD-075, SD-077, SD-082<br>
> **CS 문서** [분산 저장](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#58755b15-cef5) · [합의와 일관성](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#37f4fc1e-a4bc)

```java
// global/config/ReplicationDataSourceConfig.java
protected Object determineCurrentLookupKey() {
    return TransactionSynchronizationManager.isCurrentTransactionReadOnly() ? Target.REPLICA : Target.PRIMARY;
}
...
return new LazyConnectionDataSourceProxy(routing);
```

**답변.** 대부분의 서비스는 읽기가 쓰기보다 훨씬 많습니다. 원본(primary) 한 대가 쓰기를 받고 변경 로그(MySQL 은 binlog)를 복제본(replica)들에 흘려보내면, 읽기는 복제본 여러 대로 나눌 수 있습니다(단일 리더 복제). 이 프로젝트는 `@Transactional(readOnly = true)` 인 메서드는 복제본으로, 나머지는 원본으로 보내도록 라우팅 DataSource 를 구성했습니다. `docker compose --profile replica` 로 GTID 기반 복제본을 띄우고 `TICKETING_DATASOURCE_REPLICA_URL` 을 주면 켜지고, 주지 않으면 원본 하나만 씁니다.

`LazyConnectionDataSourceProxy` 로 감싼 이유가 핵심입니다. 스프링 트랜잭션 매니저는 트랜잭션을 시작할 때 커넥션부터 얻고, 그 다음에 "이 트랜잭션은 readOnly" 라는 정보를 기록합니다. 그대로 두면 라우팅이 결정되는 순간에는 readOnly 가 아직 false 라 모든 요청이 원본으로 갑니다. 프록시는 실제 SQL 을 보내는 순간까지 커넥션 획득을 미뤄서, 그때는 readOnly 가 정해져 있습니다.

**가장 중요한 함정 — 복제 지연.** MySQL 복제는 기본이 비동기라, 원본에 커밋된 데이터가 복제본에 반영되기까지 짧은 지연이 있습니다. "결제 직후 내 예약 목록" 을 복제본에서 읽으면 방금 한 결제가 안 보일 수 있습니다(read-your-writes 위반). 그래서 좌석 점유·결제 확정처럼 정합성이 중요한 흐름은 모두 쓰기 트랜잭션이라 원본만 보고, 복제본으로 가는 것은 공연 정보처럼 약간 늦어도 되는 조회입니다. 자기가 쓴 것을 바로 읽어야 하는 조회는 readOnly 를 붙이지 않거나, 쓰기 직후 일정 시간 동안은 원본에서 읽게 하는 방법을 씁니다.

**꼬리 질문.**
- *동기 복제로 하면 지연이 없지 않나요?* 원본이 복제본의 확인을 받아야 커밋이 끝나므로 쓰기가 느려지고, 복제본이 죽으면 쓰기까지 멈춥니다. 반동기(semi-sync) 복제는 최소 한 대가 "받았다" 고 응답하면 커밋해서, 유실 위험과 지연 사이를 절충합니다.
- *원본이 죽으면?* 복제본 하나를 새 원본으로 올립니다(failover). 비동기 복제였다면 아직 복제되지 않은 마지막 트랜잭션들은 잃을 수 있습니다. 옛 원본이 살아나 둘 다 원본 행세를 하는 split-brain 을 막으려면 펜싱(옛 원본 쓰기 차단)이 필요합니다.

---

## Q5. CORS 는 무엇이고 이 API 는 어떻게 설정했나요?

> **면접 문서** [네트워크](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#930b8fd7-f014) NET-032, NET-033, NET-034 · [개발 상식과 기타](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#21ac170f-1aa4) ETC-068<br>
> **CS 문서** [웹 보안](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#9dace746-1077)

```java
// auth/SecurityConfig.java
config.setAllowedOrigins(Arrays.stream(origins.split(",")).map(String::trim).toList());
config.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key"));
config.setExposedHeaders(List.of("X-RateLimit-Remaining", "Retry-After"));
config.setMaxAge(3600L);
```

**답변.** 브라우저에는 동일 출처 정책(SOP)이 있어서, 한 출처(스킴 + 호스트 + 포트)에서 온 스크립트가 다른 출처의 응답을 읽지 못하게 막습니다. 악성 사이트의 스크립트가 내 은행 사이트 응답을 읽어 가는 것을 막기 위한 장치입니다. 그런데 프론트(localhost:5173)와 API(localhost:8080)를 따로 두면 정상적인 요청도 다른 출처가 됩니다. CORS 는 서버가 `Access-Control-Allow-Origin` 같은 응답 헤더로 "이 출처는 내 응답을 읽어도 된다" 고 브라우저에 알려 주는 규약입니다. 막는 주체도, 풀어 주는 주체도 브라우저라는 점이 중요합니다. 서버끼리 호출하거나 curl 로 부르면 CORS 는 아무 상관이 없습니다.

`Authorization` 헤더나 JSON 본문을 쓰는 요청은 브라우저가 본 요청 전에 `OPTIONS` 로 "이 메서드와 헤더를 써도 되나요?" 를 먼저 묻습니다(preflight). 그래서 시큐리티에서 `OPTIONS` 는 인증 없이 통과시켰고, `maxAge` 로 preflight 결과를 1시간 캐시해 매 요청마다 OPTIONS 가 오가지 않게 했습니다. 프론트가 레이트 리밋 남은 횟수를 읽을 수 있도록 `exposedHeaders` 도 지정했습니다(기본적으로 브라우저는 일부 헤더만 스크립트에 보여 줍니다). 허용 출처를 `*` 로 열면 쿠키 같은 자격 증명과 함께 쓸 수 없고 보안상 위험하므로 명시한 목록만 허용합니다.

---

## Q6. 여러 시스템을 거치는 요청을 어떻게 추적하나요?

> **면접 문서** [개발 상식과 기타](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#21ac170f-1aa4) ETC-067 · [Kafka](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#2bc495ae-c298) KAFKA-028<br>
> **CS 문서** [관찰성](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#d45cf4ff-3d30)

```yaml
# application.yml
management.tracing.sampling.probability: 1.0
spring.kafka.template.observation-enabled: true
spring.kafka.listener.observation-enabled: true
```

**답변.** 메트릭은 "전체적으로 느리다" 는 건 알려 주지만 "이 요청이 어디서 느렸는지" 는 알려 주지 않습니다. 분산 추적은 요청이 처음 들어올 때 traceId 를 하나 만들고, 이 요청이 거치는 모든 구간(HTTP 처리, DB 쿼리, Kafka 발행·소비)을 같은 traceId 아래 span 으로 기록합니다. 다음 시스템을 부를 때는 traceId 를 헤더(W3C `traceparent`)에 실어 보내 이어 붙입니다. 이 프로젝트는 Micrometer Tracing 을 추가해 모든 로그 줄에 `[traceId-spanId]` 가 찍히게 했고, Kafka 프로듀서와 컨슈머의 관측(observation)을 켜서 메시지 헤더로 traceId 가 전파되게 했습니다. 에러 로그 한 줄에서 traceId 를 복사해 검색하면 그 요청의 전체 경로 로그를 모을 수 있습니다.

**한계와 개선점.** Outbox 패턴에서는 이벤트가 요청 스레드가 아니라 릴레이 스케줄러에서 발행되므로, 그대로 두면 원래 요청의 traceId 가 끊깁니다. 해결하려면 outbox 행에 발행 당시의 `traceparent` 를 함께 저장하고, 릴레이가 Kafka 로 보낼 때 그 값을 헤더로 복원해야 합니다. 수집된 span 을 시각화하려면 Zipkin 이나 Tempo 같은 백엔드로 내보내는 설정을 추가합니다.
