# Concert Ticketing — CS 면접 주제를 코드로 증명하는 예매 백엔드

콘서트 좌석 예매 시스템입니다. 예매 오픈 순간의 폭증 트래픽, 같은 좌석을 노리는 수백 명의 동시 요청, 결제의 이중 처리, 결제 후 비동기 알림처럼 **백엔드 CS 면접 단골 주제가 한 도메인 안에서 실제 문제로 나타나도록** 설계했습니다. 각 기능은 "왜 이렇게 했는가" 를 [docs/cs](docs/cs/README.md) 에 정리했고, 질문마다 기존에 정리한 [면접 문서](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx)의 질문 ID(180개)와 [CS 지식 문서](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99) 탭으로 연결해 두었습니다.

**스택** Java 21 (가상 스레드) · Spring Boot 3.5 · Resilience4j · Caffeine · Micrometer Tracing · Spring Security + JWT · JPA/Hibernate · MySQL 8.4 · Flyway · Redis 7 (Lua) · Kafka 3.9 (KRaft) · Micrometer/Prometheus/Grafana · Docker · Kubernetes · GitHub Actions · Testcontainers · k6

## 아키텍처

```mermaid
flowchart LR
    C[Client] -->|HTTP| RL[Rate Limit Filter<br/>Redis 토큰 버킷]
    RL --> SEC[JWT 인증 필터<br/>Redis 블랙리스트]
    SEC --> API[Spring MVC<br/>가상 스레드]
    API -->|대기열·입장 토큰| R[(Redis)]
    API -->|공연 캐시| R
    API -->|분산 락 / 쿠폰 Lua / 멱등 키| R
    API -->|좌석·예약·결제<br/>+ outbox 같은 트랜잭션| DB[(MySQL)]
    API -->|승인/취소| PG[Fake PG]
    RELAY[Outbox Relay<br/>SKIP LOCKED] -->|폴링| DB
    RELAY -->|at-least-once| K[(Kafka)]
    K --> CON[멱등 컨슈머] -->|processed_event + 알림| DB
    K -.실패 3회.-> DLT[(DLT)]
    API -->|/actuator/prometheus| P[Prometheus] --> G[Grafana]
```

## 기능과 CS 주제

| 기능 | 구현 | CS 주제 (문서) |
|---|---|---|
| 좌석 임시 점유 | 비관적 락 / 낙관적 락(@Version) / Redis 분산 락 3가지를 `?strategy=` 로 선택 | 경쟁 조건, 락 비교, 락-트랜잭션 순서 ([02](docs/cs/02-concurrency-lock.md)) |
| 결제 | Idempotency-Key, PG 호출은 트랜잭션 밖, 실패 시 보상 취소, 락 순서 고정 | 멱등성 ([04](docs/cs/04-network-http-auth.md)), 트랜잭션 경계 ([05](docs/cs/05-spring.md)), Saga ([08](docs/cs/08-distributed-system.md)), 교착 상태 ([02](docs/cs/02-concurrency-lock.md)) |
| 예매 대기열 | Redis Sorted Set + 1초마다 N명 입장 토큰 발급(Lua) | 유량 제어, 자료구조 ([06](docs/cs/06-redis-cache.md), [08](docs/cs/08-distributed-system.md)) |
| 선착순 쿠폰 | Redis Lua 로 중복·수량 확인·발급을 원자적으로 | Check-Then-Act, 원자성 ([02](docs/cs/02-concurrency-lock.md)) |
| 레이트 리밋 | Redis Lua 토큰 버킷, 시큐리티 앞단 필터, fail-open | 알고리즘 비교, 가용성 트레이드오프 ([08](docs/cs/08-distributed-system.md)) |
| 인증 | JWT 15분 + 리프레시 회전·재사용 탐지 + 로그아웃 블랙리스트 | 세션 vs 토큰, 보안 ([04](docs/cs/04-network-http-auth.md)) |
| 이벤트 발행 | Transactional Outbox → Kafka (acks=all, 멱등 프로듀서) | 이중 쓰기 문제, 전달 보장 ([07](docs/cs/07-kafka-messaging.md)) |
| 알림 | 멱등 컨슈머(INSERT IGNORE) + 수동 커밋 + DLT | 효과상 정확히 한 번, poison pill ([07](docs/cs/07-kafka-messaging.md)) |
| 만료 처리 | 벌크 UPDATE 배치, 분산 락으로 한 인스턴스만 실행 | 영속성 컨텍스트, 인덱스와 락 범위 ([03](docs/cs/03-database.md)) |
| 공연 조회 | Cache-Aside(@Cacheable sync), JSON 직렬화, 좌석은 일부러 캐시 안 함 | 캐시 전략, 스탬피드 ([06](docs/cs/06-redis-cache.md)) |
| 관측성 | 전략별 Timer, 대기열 Gauge, Outbox·보상 카운터, Grafana 대시보드 | RED/USE, 백분위수, 카디널리티 ([09](docs/cs/09-infra-observability.md)) |
| 배포 | 멀티 스테이지·레이어드 이미지, 프로브 3종, 롤링 업데이트, HPA, PDB | 컨테이너, 무중단 배포 ([09](docs/cs/09-infra-observability.md)) |
| PG 장애 격리 | Resilience4j 서킷 브레이커 + 벌크헤드, 장애 주입(`PG_FAILURE_RATE`) | 연쇄 장애 차단 ([10](docs/cs/10-resilience-and-scale.md)) |
| 2단계 캐시 | Caffeine L1 + Redis L2, 커밋 후 Redis Pub/Sub 으로 전 서버 L1 무효화 | 캐시 일관성, 핫 키 ([10](docs/cs/10-resilience-and-scale.md)) |
| 주문번호 | Snowflake 64비트 ID, 시계 역행 처리, 응답은 문자열 | 분산 ID, 인덱스 친화성 ([10](docs/cs/10-resilience-and-scale.md)) |
| 읽기/쓰기 분리 | readOnly 트랜잭션 → 복제본 라우팅 (`--profile replica`, GTID 복제) | 복제 지연, read-your-writes ([10](docs/cs/10-resilience-and-scale.md)) |
| CORS · 추적 | 명시 출처 허용·preflight 캐시, Micrometer Tracing + Kafka 헤더 전파 | SOP/CORS, 관측성 ([10](docs/cs/10-resilience-and-scale.md)) |

## 실행

```bash
# 전체 (MySQL, Redis, Kafka, 앱, 예매 웹 화면, Prometheus, Grafana, Kafka UI)
docker compose up -d --build

# 인프라만 띄우고 앱은 IDE 에서
docker compose up -d mysql redis kafka
./gradlew bootRun
```

| 주소 | 내용 |
|---|---|
| http://localhost:5173 | 예매 웹 화면 (`web/`, 로그인 → 대기열 → 좌석 → 쿠폰·결제 → 알림, 아래에 API 로그) |
| http://localhost:8080/swagger-ui.html | API 문서 |
| http://localhost:3000 | Grafana (admin / admin) → Ticketing 폴더 |
| http://localhost:9090 | Prometheus |
| http://localhost:8081 | Kafka UI |

## API 흐름 예시

```bash
B=http://localhost:8080
curl -s -XPOST $B/api/auth/signup -H 'Content-Type: application/json' -d '{"email":"me@test.com","password":"password123","name":"me"}'
T=$(curl -s -XPOST $B/api/auth/login -H 'Content-Type: application/json' -d '{"email":"me@test.com","password":"password123"}' | jq -r .accessToken)

curl -s -XPOST $B/api/concerts/1/queue -H "Authorization: Bearer $T"      # 줄 서기
curl -s $B/api/concerts/1/queue/me -H "Authorization: Bearer $T"           # ACTIVE 가 될 때까지 확인
curl -s -XPOST "$B/api/reservations?strategy=REDIS_LOCK" -H "Authorization: Bearer $T" \
     -H 'Content-Type: application/json' -d '{"concertId":1,"seatId":101}'  # 좌석 점유 (5분)
curl -s -XPOST $B/api/coupons/1/issue -H "Authorization: Bearer $T"        # 선착순 쿠폰
curl -s -XPOST $B/api/payments -H "Authorization: Bearer $T" -H "Idempotency-Key: $(uuidgen)" \
     -H 'Content-Type: application/json' -d '{"reservationId":1,"couponId":1}'
curl -s $B/api/notifications/me -H "Authorization: Bearer $T"              # Kafka 를 거친 알림
```

| 메서드 | 경로 | 설명 |
|---|---|---|
| POST | `/api/auth/signup`, `/login`, `/refresh`, `/logout` | 가입, 로그인, 토큰 회전, 로그아웃 |
| GET | `/api/concerts/{id}`, `/api/concerts/{id}/seats?status=` | 공연(L1+L2 캐시), 좌석 목록 |
| PATCH | `/api/concerts/{id}` | 공연 제목 수정 (관리자 `ADMIN_EMAILS`) → 전 서버 캐시 무효화 |
| POST / GET | `/api/concerts/{id}/queue`, `/queue/me` | 대기열 진입 / 순번 |
| POST | `/api/reservations?strategy=` | 좌석 점유 |
| GET / DELETE | `/api/reservations/me`, `/api/reservations/{id}` | 내 예약 / 결제 전 취소 |
| POST | `/api/coupons/{id}/issue` | 선착순 쿠폰 |
| POST | `/api/payments` (헤더 `Idempotency-Key`) | 결제 |
| GET | `/api/notifications/me` | 알림 |

## 테스트

```bash
./gradlew test            # 전체 (Docker 필요: Testcontainers 로 MySQL·Redis·Kafka 를 띄움)
./gradlew test -PskipIT   # Docker 없이 단위 테스트만
```

핵심 테스트는 `SeatHoldConcurrencyIT` 입니다. 세 가지 락 전략 각각에 대해 100개의 가상 스레드가 같은 좌석을 동시에 잡게 하고, 정확히 1명만 성공하고 예약 행도 1개뿐인지 검증합니다. 그 밖에 300명 동시 쿠폰 요청(`CouponConcurrencyIT`), 멱등 결제·쿠폰·만료·취소·Kafka 알림 도착(`PaymentFlowIT`), 중복 이벤트 무시(`IdempotentConsumerIT`), 리프레시 토큰 재사용 탐지(`AuthApiIT`)를 검증합니다.

부하 테스트: `k6 run -e STRATEGY=OPTIMISTIC loadtest/ticketing.js` (앱을 `TICKETING_QUEUE_ENFORCE=false TICKETING_RATELIMIT_ENABLED=false` 로 띄운 뒤, Grafana 에서 전략별 p99 와 커넥션 풀 pending 을 비교)

## 디렉터리

```
src/main/java/com/concert/ticketing
├── auth/            JWT, 리프레시 회전, 시큐리티 설정
├── concert/         공연·좌석 (도메인 상태 전이, 캐시 조회)
├── reservation/     좌석 점유 3전략, 만료 배치
├── queue/           Redis 대기열, 입장 스케줄러
├── coupon/          선착순 쿠폰
├── payment/         멱등 결제, PG 연동, 보상
├── outbox/          Transactional Outbox, 릴레이
├── notification/    멱등 컨슈머, 알림
└── global/          분산 락, 레이트 리밋, 캐시, 에러, 지표, 설정
src/main/resources
├── db/migration/    Flyway (스키마 + 인덱스 + 시드 500석)
└── scripts/         Redis Lua (락 해제, 토큰 버킷, 쿠폰, 대기열 입장)
docs/cs/             CS 면접 문서 (면접·CS 정리 문서와 질문 ID 로 연결)
infra/               Prometheus, Grafana 프로비저닝·대시보드
k8s/                 Deployment, Service, HPA, PDB, Ingress
loadtest/            k6 시나리오
```
