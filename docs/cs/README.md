# CS 면접 대비 문서 — 이 프로젝트로 답하기

이 폴더는 "면접 질문 → 이 프로젝트에서 실제로 어떻게 구현했는가" 를 잇는 문서입니다. 질문마다 **답변**(말로 할 수 있게 합니다체로), **이 프로젝트에서**(코드 위치와 발췌), **꼬리 질문** 순서로 되어 있습니다.

각 질문 바로 아래에는 이전에 정리해 둔 두 문서의 해당 위치를 링크로 달았습니다.

- **면접 문서** — [백엔드 면접 질문 모범 답안과 CS 해설](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx) (1,224문항, 질문 ID 그대로)
- **CS 문서** — [백엔드 CS 지식 정리](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99)

추천하는 공부 순서는 이렇습니다. 면접 문서에서 모범 답안으로 개념을 잡고, 이 폴더에서 같은 질문을 "제 프로젝트에서는 이렇게 했습니다" 로 바꿔 말해 보고, 막히는 개념은 CS 문서 탭에서 깊게 읽습니다. 면접에서 가장 강한 답은 정의가 아니라 "그래서 내 코드에서는 이 문제 때문에 이렇게 했다" 이기 때문입니다.

## 목차

| 문서 | 다루는 질문 | 핵심 코드 |
|---|---|---|
| [01. 운영체제 — 프로세스, 스레드, 가상 스레드](01-os-thread.md) | 프로세스/스레드, 문맥 교환, 가상 스레드, 풀 크기, 블로킹 | `application.yml`, `FakePaymentGateway` |
| [02. 동시성 제어 — 경쟁 조건, 세 가지 락, 교착 상태](02-concurrency-lock.md) | 경쟁 조건, 비관적/낙관적 락, 분산 락, 데드락, 선착순 | `reservation/application/strategy/*`, `RedisDistributedLock`, `coupon_issue.lua` |
| [03. 데이터베이스 — 인덱스, 트랜잭션, 격리 수준](03-database.md) | B+Tree, 복합 인덱스, ACID, MVCC, 넥스트 키 락, JPA 함정 | `V1__init.sql`, `SeatRepository`, `ReservationRepository` |
| [04. 네트워크·HTTP·인증](04-network-http-auth.md) | TCP 핸드셰이크, 멱등성, 상태 코드, JWT·리프레시 회전 | `IdempotencyStore`, `TokenStore`, `GlobalExceptionHandler` |
| [05. 스프링 — DI, AOP, 트랜잭션 경계](05-spring.md) | DI, 프록시·자기 호출, 트랜잭션 경계·전파, 필터 순서 | `SeatHoldTxService`, `PaymentService`, `OutboxRecorder` |
| [06. Redis 와 캐시](06-redis-cache.md) | 단일 스레드, 캐시 전략, 스탬피드, Sorted Set, 해시 태그 | `ConcertService`, `CacheConfig`, `WaitingQueueService` |
| [07. Kafka 와 메시징](07-kafka-messaging.md) | 파티션·순서, 전달 보장, Outbox, 멱등 컨슈머, DLT | `OutboxRelay`, `NotificationHandler`, `KafkaConfig` |
| [08. 대규모 트래픽과 분산 시스템](08-distributed-system.md) | 대기열, 레이트 리밋, Saga·보상, CAP, 스케줄러 단일 실행 | `QueueAdmitScheduler`, `token_bucket.lua`, `PaymentService` |
| [09. 인프라와 관측성](09-infra-observability.md) | Docker 레이어, 프로브, 무중단 배포, CI, RED/USE, 부하 테스트 | `Dockerfile`, `k8s/app.yaml`, `ci.yml`, Grafana 대시보드 |
| [10. 장애 격리와 확장](10-resilience-and-scale.md) | 서킷 브레이커·벌크헤드, 2단계 캐시+Pub/Sub, Snowflake, 읽기 분리, CORS, 분산 추적 | `ResilientPaymentGateway`, `ConcertCacheFacade`, `SnowflakeIdGenerator`, `ReplicationDataSourceConfig` |

## 면접 질문 ID로 찾기

면접 문서를 읽다가 "이건 프로젝트에서 어떻게 했지?" 가 궁금할 때 쓰는 역방향 색인입니다.

| 질문 ID | 질문 | 이 프로젝트에서 |
|---|---|---|
| OS-013 | 프로세스가 무엇인가요? | [01 Q1](01-os-thread.md) |
| OS-014 | 프로그램과 프로세스, 스레드의 차이에 대해 설명해 주세요. | [01 Q1](01-os-thread.md) |
| OS-035 | 컨텍스트 스위칭 시에는 어떤 일들이 일어나나요? | [01 Q2](01-os-thread.md) |
| OS-036 | 프로세스와 스레드는 컨텍스트 스위칭이 발생했을 때 어떤 차이가 있을까요? | [01 Q2](01-os-thread.md) |
| OS-038 | 컨텍스트 스위칭은 언제 일어날까요? | [01 Q2](01-os-thread.md) |
| OS-046 | 유저 스레드와 커널 스레드의 스케쥴링 알고리즘은 똑같을까요? | [01 Q3](01-os-thread.md) |
| OS-047 | 뮤텍스와 세마포어의 차이점은 무엇인가요? | [02 Q1](02-concurrency-lock.md) |
| OS-051 | Deadlock 에 대해 설명해 주세요. | [02 Q4](02-concurrency-lock.md) |
| OS-052 | Deadlock 이 동작하기 위한 4가지 조건에 대해 설명해 주세요. | [02 Q4](02-concurrency-lock.md) |
| OS-053 | 그렇다면 3가지만 충족하면 왜 Deadlock 이 발생하지 않을까요? | [02 Q4](02-concurrency-lock.md) |
| OS-054 | 어떤 방식으로 예방할 수 있을까요? | [02 Q4](02-concurrency-lock.md) |
| OS-067 | Thread Safe 하다는 것은 어떤 의미인가요? | [02 Q1](02-concurrency-lock.md) |
| OS-068 | Thread Safe 를 보장하기 위해 어떤 방법을 사용할 수 있나요? | [02 Q1](02-concurrency-lock.md) |
| OS-070 | Race Condition 이 무엇인가요? | [02 Q1](02-concurrency-lock.md) |
| OS-073 | Thread Pool을 사용한다고 가정하면, 어떤 기준으로 스레드의 수를 결정할 것인가요? | [01 Q4](01-os-thread.md) |
| OS-119 | 동기와 비동기, 블로킹과 논블로킹의 차이에 대해 설명해 주세요. | [01 Q5](01-os-thread.md) |
| OS-120 | 그렇다면, 동기이면서 논블로킹이고, 비동기이면서 블로킹인 경우는 의미가 있다고 할 수 있나요? | [01 Q5](01-os-thread.md) |
| OS-121 | I/O 멀티플렉싱에 대해 설명해 주세요. | [01 Q5](01-os-thread.md), [06 Q1](06-redis-cache.md) |
| OS-122 | 논블로킹 I/O를 수행한다고 하면, 그 결과를 어떻게 수신할 수 있나요? | [01 Q5](01-os-thread.md) |
| NET-013 | HTTP 응답코드에 대해 설명해 주세요. | [04 Q3](04-network-http-auth.md) |
| NET-014 | 401 (Unauthorized) 와 403 (Forbidden)은 의미적으로 어떤 차이가 있나요? | [04 Q3](04-network-http-auth.md) |
| NET-015 | 200 (ok) 와 201 (created) 의 차이에 대해 설명해 주세요. | [04 Q3](04-network-http-auth.md) |
| NET-017 | HTTP Method 에 대해 설명해 주세요. | [04 Q2](04-network-http-auth.md) |
| NET-018 | HTTP Method의 멱등성에 대해 설명해 주세요. | [04 Q2](04-network-http-auth.md) |
| NET-020 | POST와 PUT, PATCH의 차이는 무엇인가요? | [04 Q2](04-network-http-auth.md) |
| NET-022 | 쿠키와 세션의 차이에 대해 설명해 주세요. | [04 Q4](04-network-http-auth.md) |
| NET-024 | Stateless의 의미를 살펴보면, 세션은 적절하지 않은 인증 방법 아닌가요? | [04 Q4](04-network-http-auth.md) |
| NET-030 | CSRF랑 XSS는 어떤 차이가 있나요? | [04 Q4](04-network-http-auth.md) |
| NET-032 | SOP 정책에 대해 설명해 주세요. | [10 Q5](10-resilience-and-scale.md) |
| NET-033 | CORS 정책이 무엇인가요? | [10 Q5](10-resilience-and-scale.md) |
| NET-034 | Preflight에 대해 설명해 주세요. | [10 Q5](10-resilience-and-scale.md) |
| NET-035 | TCP와 UDP의 차이에 대해 설명해 주세요. | [04 Q1](04-network-http-auth.md) |
| NET-039 | TCP가 신뢰성을 보장하는 방법에 대해 설명해 주세요. | [04 Q1](04-network-http-auth.md) |
| NET-042 | 3-Way Handshake에 대해 설명해 주세요. | [04 Q1](04-network-http-auth.md) |
| NET-044 | 2-Way Handshaking 를 하지않는 이유에 대해 설명해 주세요. | [04 Q1](04-network-http-auth.md) |
| NET-048 | 4-Way Handshake에 대해 설명해 주세요. | [04 Q1](04-network-http-auth.md) |
| NET-052 | 왜 종료 후에 바로 끝나지 않고, TIME_WAIT 상태로 대기하는 것 일까요? | [04 Q1](04-network-http-auth.md) |
| NET-092 | 로드밸런서가 무엇인가요? | [04 Q5](04-network-http-auth.md) |
| NET-093 | L4 로드밸런서와, L7 로드밸런서의 차이에 대해 설명해 주세요. | [04 Q5](04-network-http-auth.md) |
| NET-111 | Rate Limiting의 구현 방식(Token Bucket, Leaky Bucket, Sliding Win | [08 Q2](08-distributed-system.md) |
| DB-001 | Key(기본키, 후보키, 슈퍼키 등)를 설명해 주세요. | [10 Q3](10-resilience-and-scale.md) |
| DB-010 | 트랜잭션이 무엇이고, ACID 원칙은 무엇인지 설명해 주세요. | [03 Q3](03-database.md) |
| DB-011 | ACID의 Atomicity(원자성)는 DBMS에서 어떻게 보장되나요? (e.g., Undo/Redo 로그) | [03 Q3](03-database.md) |
| DB-012 | ACID의 Consistency(일관성)는 어떻게 보장되나요? | [03 Q3](03-database.md) |
| DB-013 | ACID의 Isolation(고립성)은 DBMS에서 어떻게 보장되나요? (e.g., Lock, MVCC) | [03 Q4](03-database.md) |
| DB-014 | ACID의 Durability(지속성)를 DBMS는 어떻게 보장하나요? (e.g., WAL, Redo 로그) | [03 Q3](03-database.md) |
| DB-015 | 트랜잭션은 어떤 경우에 사용하나요? 예시를 들어 설명해 주세요. | [03 Q3](03-database.md), [05 Q3](05-spring.md) |
| DB-016 | 읽기(SELECT) 작업에는 트랜잭션을 걸지 않아도 될까요? | [05 Q3](05-spring.md), [10 Q4](10-resilience-and-scale.md) |
| DB-017 | 트랜잭션 격리 레벨(Isolation Level)을 설명해 주세요. | [03 Q4](03-database.md) |
| DB-020 | MVCC(Multi-Version Concurrency Control)가 무엇이며, InnoDB 스토리지 엔 | [03 Q4](03-database.md) |
| DB-021 | 스냅샷 격리(Snapshot Isolation)란 무엇이며, READ COMMITTED 격리 레벨과 비교했을 | [03 Q4](03-database.md) |
| DB-025 | 인덱스가 무엇이고, 언제 사용하는지 설명해 주세요. | [03 Q1](03-database.md) |
| DB-026 | 일반적으로 인덱스는 수정(INSERT, UPDATE, DELETE)이 잦은 테이블에선 사용하지 않기를 권합니 | [03 Q1](03-database.md) |
| DB-029 | 기본키는 인덱스라고 할 수 있을까요? 그렇지 않다면, 인덱스와 기본키는 어떤 차이가 있나요? | [03 Q1](03-database.md) |
| DB-031 | 인덱스가 데이터의 물리적 저장에도 영향을 미치나요? (e.g., Clustered Index vs Non-C | [03 Q1](03-database.md) |
| DB-033 | (A, B) 컬럼 순서로 복합 인덱스를 설정한 테이블에서, WHERE A=... 조건 없이 WHERE B=. | [03 Q2](03-database.md) |
| DB-034 | 복합 컬럼 인덱스(Composite Index)의 작동 방식은 무엇이며, 어떤 컬럼을 인덱스의 앞 순서로 두 | [03 Q2](03-database.md) |
| DB-035 | B-Tree와 B+Tree를 설명해 주세요. | [03 Q1](03-database.md), [10 Q3](10-resilience-and-scale.md) |
| DB-037 | DB 인덱스에서 Red-Black Tree를 사용하지 않고, B-Tree/B+Tree를 사용하는 이유가 있을 | [03 Q1](03-database.md) |
| DB-045 | 트랜잭션 상황에서의 Deadlock(교착 상태) 상황과, 이를 해결하기 위한 방법을 설명해 주세요. | [02 Q4](02-concurrency-lock.md) |
| DB-046 | DB Locking을 설명해 주세요. | [02 Q2](02-concurrency-lock.md), [03 Q5](03-database.md) |
| DB-047 | 공유 락(Shared Lock, S-Lock)과 배타 락(Exclusive Lock, X-Lock)의 차이점 | [02 Q2](02-concurrency-lock.md), [03 Q5](03-database.md) |
| DB-048 | Optimistic Lock(낙관적 락) / Pessimistic Lock(비관적 락)을 설명해 주세요. | [02 Q2](02-concurrency-lock.md) |
| DB-049 | 물리적인 Lock을 건다면, 만약 이를 수행 중인 요청에 문제가 생겨 비정상 종료되면 Lock이 절대 해제되 | [02 Q3](02-concurrency-lock.md) |
| DB-053 | Table Full Scan, Index Range Scan을 설명해 주세요. | [03 Q2](03-database.md) |
| DB-054 | 분명히 인덱스를 타는 쿼리임에도 옵티마이저가 Table Full Scan 방식으로 동작을 선택하는 경우가 있 | [03 Q2](03-database.md) |
| DB-056 | RDBMS, NoSQL에서의 클러스터링/레플리케이션 방식을 설명해 주세요. | [10 Q4](10-resilience-and-scale.md) |
| DB-057 | 분산 환경에선, 트랜잭션을 어떻게 관리할 수 있을까요? (e.g., 2PC, Saga) | [08 Q3](08-distributed-system.md) |
| DB-058 | 레플리카 데이터 동기화 전까지의 데이터 정합성을 지키는 방법은 무엇이 있을까요? | [10 Q4](10-resilience-and-scale.md) |
| DB-060 | 정규화가 무엇인가요? | [03 Q7](03-database.md) |
| DB-061 | 정규화를 하지 않을 경우, 발생할 수 있는 이상현상(Anomaly)을 설명해 주세요. | [03 Q7](03-database.md) |
| DB-063 | 정규화가 무조건 좋은가요? 그렇지 않다면, 어떤 상황에서 역정규화를 하는 게 좋은지 설명해 주세요. | [03 Q7](03-database.md) |
| DB-066 | 트래픽이 높아질 때, DB는 어떻게 관리를 할 수 있을까요? (Scale-up vs Scale-out) | [08 Q1](08-distributed-system.md), [10 Q4](10-resilience-and-scale.md) |
| DB-070 | DB의 Connection Pool을 설명해 주세요. | [01 Q4](01-os-thread.md) |
| DB-071 | Client가 DB Connection을 어떻게 구성하는지 설명해 주세요. | [01 Q4](01-os-thread.md) |
| DB-074 | CAP 정리(CAP Theorem)를 설명하고, 분산 데이터베이스 선택 시 어떻게 활용되는지 설명해 주세요. | [08 Q4](08-distributed-system.md) |
| DB-075 | ORM 사용 시 발생하는 N+1 문제가 무엇이며, 어떻게 해결할 수 있나요? | [03 Q6](03-database.md) |
| DB-076 | 커버링 인덱스(Covering Index)란 무엇이며, 성능에 어떤 영향을 주나요? | [03 Q2](03-database.md) |
| DB-079 | CDC(Change Data Capture)가 무엇이며, 어떤 상황에서 사용되나요? | [07 Q4](07-kafka-messaging.md) |
| JAVA-019 | ConcurrentHashMap의 동작 원리와 HashMap과의 차이점은 무엇인가요? | [01 Q1](01-os-thread.md) |
| JAVA-020 | Java의 동기화 방법(synchronized, volatile, Atomic 클래스 등)을 설명해 주세요. | [02 Q1](02-concurrency-lock.md) |
| JAVA-023 | ThreadLocal의 동작 원리와 주의할 점은 무엇인가요? | [05 Q5](05-spring.md) |
| JAVA-024 | Executor Framework와 Thread Pool을 설명해 주세요. | [01 Q4](01-os-thread.md) |
| JAVA-031 | Java의 리플렉션(Reflection)이란 무엇이고 언제 사용하나요? | [05 Q2](05-spring.md) |
| JAVA-032 | 동적 프록시(Dynamic Proxy)의 동작 원리를 설명해 주세요. | [05 Q2](05-spring.md) |
| JAVA-041 | Virtual Thread(Project Loom)란 무엇이며, 기존 Platform Thread와 어떤 차 | [01 Q3](01-os-thread.md) |
| JAVA-042 | Virtual Thread가 도입되면서 동시성 프로그래밍은 어떻게 달라지나요? | [01 Q3](01-os-thread.md) |
| REDIS-001 | Redis의 기본 개념과 주요 특징은 무엇인가요? | [06 Q1](06-redis-cache.md) |
| REDIS-002 | Redis가 메모리 기반 데이터 저장소로서 제공하는 장점은 무엇이며, 이로 인한 단점은 무엇인가요? | [06 Q1](06-redis-cache.md) |
| REDIS-003 | Redis에서 제공하는 데이터 타입(스트링, 리스트, 셋, 정렬된 셋, 해시 등)을 설명해 주세요. | [02 Q5](02-concurrency-lock.md), [06 Q4](06-redis-cache.md) |
| REDIS-005 | Redis에서 Persistence를 위해 지원하는 RDB와 AOF 방식의 차이점과 각각의 장단점은 무엇인가 | [06 Q1](06-redis-cache.md) |
| REDIS-006 | Redis의 Pub/Sub 기능은 어떻게 동작하며, 이를 활용한 메시징 시스템 구현 사례를 설명해 주세요. | [10 Q2](10-resilience-and-scale.md) |
| REDIS-007 | Redis Cluster의 기본 아키텍처와 데이터 샤딩(sharding) 방식을 설명해 주세요. | [06 Q5](06-redis-cache.md) |
| REDIS-009 | Redis의 캐시 만료(expiration) 정책 설정 방법과, 실제 운영 시 고려해야 할 점은 무엇인가요? | [06 Q2](06-redis-cache.md), [10 Q2](10-resilience-and-scale.md) |
| REDIS-010 | Redis의 캐시 eviction 정책(LRU, LFU, TTL 등) 간의 차이점과 선택 기준을 설명해 주세 | [06 Q6](06-redis-cache.md) |
| REDIS-011 | Redis의 트랜잭션 기능(MULTI, EXEC, WATCH 등)을 활용하여 동시성 문제를 어떻게 해결할 수 | [02 Q3](02-concurrency-lock.md) |
| REDIS-012 | Redis에서 Lua 스크립트를 사용하는 이유와, 스크립팅 기능이 주는 이점은 무엇인가요? | [02 Q3](02-concurrency-lock.md), [02 Q5](02-concurrency-lock.md) |
| REDIS-013 | Redis의 메모리 관리 전략과, 메모리 부족 시 발생할 수 있는 문제 및 해결 방법을 설명해 주세요. | [06 Q6](06-redis-cache.md) |
| REDIS-014 | Redis에서 Key 네임스페이스(예: Key prefix)를 사용하는 이유와 장점은 무엇인가요? | [06 Q5](06-redis-cache.md) |
| REDIS-027 | 정렬된 셋(sorted set)의 내부 구현 방식과, 이를 활용한 대표적인 사례를 설명해 주세요. | [06 Q4](06-redis-cache.md), [08 Q1](08-distributed-system.md) |
| REDIS-028 | Redis의 해시(Hash) 자료구조를 활용하여 메모리 사용량을 최적화하는 방법은 무엇인가요? | [06 Q4](06-redis-cache.md) |
| REDIS-032 | 캐시 적중률이 떨어졌을 때 메모리 부족과 TTL 설정 문제를 어떤 지표로 구분하나요? | [06 Q3](06-redis-cache.md) |
| KAFKA-001 | Kafka의 기본 아키텍처와 주요 컴포넌트(Producer, Broker, Consumer, Topic 등) | [07 Q1](07-kafka-messaging.md) |
| KAFKA-004 | Kafka에서 Partition과 Offset의 개념 및 활용 방법은 무엇인가요? | [07 Q2](07-kafka-messaging.md) |
| KAFKA-006 | Consumer Group의 개념과 이를 통해 메시지 병렬 처리를 어떻게 구현하는지 설명해주세요. | [07 Q2](07-kafka-messaging.md) |
| KAFKA-011 | Kafka에서 Exactly-Once Semantics를 구현하는 방법에 대해 설명해주세요. | [07 Q3](07-kafka-messaging.md) |
| KAFKA-012 | Producer 측에서 발생할 수 있는 메시지 중복 문제를 어떻게 해결할 수 있나요? | [07 Q3](07-kafka-messaging.md) |
| KAFKA-021 | In-Sync Replica(ISR)의 역할과 중요성은 무엇인가요? | [07 Q3](07-kafka-messaging.md) |
| KAFKA-022 | Kafka에서 메시지의 순서를 보장하는 방법은 무엇인가요? | [07 Q2](07-kafka-messaging.md) |
| KAFKA-023 | Producer의 ACK 설정 옵션(0, 1, all)의 차이점과 의미에 대해 설명해주세요. | [07 Q3](07-kafka-messaging.md) |
| KAFKA-024 | Kafka와 RabbitMQ 같은 다른 메시징 시스템의 주요 차이점은 무엇인가요? | [07 Q1](07-kafka-messaging.md) |
| KAFKA-028 | Kafka 클러스터 모니터링을 위한 주요 지표와 사용 도구에는 어떤 것들이 있나요? | [10 Q6](10-resilience-and-scale.md) |
| KAFKA-029 | Consumer Rebalance 과정과 이를 최적화하기 위한 방법은 무엇인가요? | [07 Q2](07-kafka-messaging.md) |
| KAFKA-033 | 메시지 처리 중 오류가 발생했을 때의 처리 전략(예: DLQ 도입 등)에 대해 설명해주세요. | [07 Q6](07-kafka-messaging.md) |
| KAFKA-042 | Kafka Consumer의 오프셋 커밋 전략(자동 vs 수동 커밋)에 대해 설명해주세요. | [07 Q3](07-kafka-messaging.md) |
| KAFKA-043 | Dead Letter Queue(DLQ)를 Kafka에서 구현하는 방법은 무엇인가요? | [07 Q6](07-kafka-messaging.md) |
| KAFKA-053 | Consumer Lag가 0이면 메시지 처리가 모두 끝난 것인가요? 오프셋 커밋과 실제 처리 완료의 차이를  | [07 Q5](07-kafka-messaging.md) |
| SD-005 | 이벤트 드리븐 아키텍처(EDA) 란 무엇이며, 기존의 요청-응답(Request-Response) 모델과 무엇 | [07 Q1](07-kafka-messaging.md) |
| SD-009 | 메시지와 이벤트의 전달 보장 수준인 'At-least-once', 'At-most-once', 'Exactl | [07 Q3](07-kafka-messaging.md) |
| SD-010 | EDA에서 'Exactly-once' 를 구현하기 어려운 이유는 무엇이며, 이를 위해 어떤 기술(예: Ide | [07 Q3](07-kafka-messaging.md), [07 Q5](07-kafka-messaging.md) |
| SD-014 | 분산 트랜잭션(Distributed Transaction) 이 무엇인지, 그리고 왜 필요한지 설명해 주세요. | [08 Q3](08-distributed-system.md) |
| SD-015 | 전통적인 분산 트랜잭션 기법인 2PC(Two-Phase Commit) 프로토콜에 대해 설명해 주세요. | [08 Q3](08-distributed-system.md) |
| SD-016 | 2PC의 가장 큰 단점(예: 코디네이터 장애, 블로킹)은 무엇이며, 이 때문에 실제 환경에서 잘 사용되지 않 | [08 Q3](08-distributed-system.md) |
| SD-017 | 2PC의 대안으로 등장한 SAGA 패턴이 무엇인지, 그리고 2PC와 어떻게 다른지 설명해 주세요. | [08 Q3](08-distributed-system.md) |
| SD-018 | SAGA의 핵심 구성요소인 '보상 트랜잭션(Compensating Transaction)' 이란 무엇이며,  | [08 Q3](08-distributed-system.md) |
| SD-019 | 보상 트랜잭션 자체가 실패하면 어떻게 해야 하나요? | [08 Q3](08-distributed-system.md) |
| SD-022 | SAGA를 구현하는 두 가지 방식, 'Choreography' 와 'Orchestration' 을 비교 설명 | [08 Q3](08-distributed-system.md) |
| SD-028 | 서비스 로직에서 'DB 트랜잭션'과 '이벤트 발행'을 원자적으로 묶고 싶을 때(Dual-write 문제) 어 | [05 Q4](05-spring.md), [07 Q4](07-kafka-messaging.md) |
| SD-029 | 이 문제를 해결하기 위한 'Transactional Outbox' 패턴에 대해 설명해 주세요. | [05 Q4](05-spring.md), [07 Q4](07-kafka-messaging.md) |
| SD-030 | Outbox 패턴을 사용할 때, DB Outbox 테이블에 저장된 이벤트를 어떻게 안정적으로 이벤트 브로커에 | [07 Q4](07-kafka-messaging.md) |
| SD-059 | CAP 이론(Theorem) 에 대해 설명해 주세요. (Consistency, Availability, Pa | [08 Q4](08-distributed-system.md) |
| SD-060 | CAP 이론에서 왜 현대 분산 시스템은 'P(Partition Tolerance)' 를 포기할 수 없는지 설 | [08 Q4](08-distributed-system.md) |
| SD-061 | CAP 이론에 따라 시스템은 CP 또는 AP를 선택해야 합니다. 각각의 특징과 대표적인 시스템 예시를 들어주 | [08 Q4](08-distributed-system.md) |
| SD-065 | CAP의 'C'는 '강한 일관성(Strong Consistency)' 을 의미합니다. '최종 일관성(Even | [08 Q4](08-distributed-system.md) |
| SD-074 | 데이터베이스 레플리케이션(Replication, 복제) 은 왜 필요한가요? (가용성 vs 확장성) | [10 Q4](10-resilience-and-scale.md) |
| SD-075 | '동기식(Synchronous)' 복제와 '비동기식(Asynchronous)' 복제의 장단점을 비교 설명해  | [10 Q4](10-resilience-and-scale.md) |
| SD-077 | 단일 리더(Single-Leader) 복제 아키텍처 (Primary-Replica)에 대해 설명해 주세요. | [10 Q4](10-resilience-and-scale.md) |
| SD-081 | 이 Failover 과정에서 'Split-Brain' 문제가 발생할 수 있습니다. 이것이 무엇이며, 어떻게  | [02 Q3](02-concurrency-lock.md), [08 Q5](08-distributed-system.md) |
| SD-082 | 비동기식 복제를 사용할 때, 리더 장애 조치(Failover) 과정에서 데이터 유실이 발생할 수 있습니다.  | [10 Q4](10-resilience-and-scale.md) |
| SD-096 | Rate Limiting(속도 제한) 알고리즘(Token Bucket, Leaky Bucket, Slidin | [08 Q2](08-distributed-system.md) |
| SD-097 | Circuit Breaker 패턴이란 무엇이며 어떻게 구현하나요? | [10 Q1](10-resilience-and-scale.md) |
| SD-098 | Bulkhead 패턴과 격리 전략에 대해 설명해주세요. | [10 Q1](10-resilience-and-scale.md) |
| SD-099 | Cache-Aside, Read-Through, Write-Through, Write-Behind 캐싱 전략 | [05 Q6](05-spring.md), [06 Q2](06-redis-cache.md), [10 Q2](10-resilience-and-scale.md) |
| SD-100 | 분산 ID 생성 전략(Snowflake, ULID, UUID v7)에 대해 설명해주세요. | [10 Q3](10-resilience-and-scale.md) |
| SD-101 | Backpressure(역압) 처리 전략에 대해 설명해주세요. | [08 Q1](08-distributed-system.md), [10 Q1](10-resilience-and-scale.md) |
| SEC-003 | JWT(JSON Web Token)의 구조(Header, Payload, Signature)와 보안 고려사항 | [04 Q4](04-network-http-auth.md) |
| SEC-008 | 해시 함수의 특성과 솔팅(Salting)이 필요한 이유를 설명해 주세요. | [04 Q4](04-network-http-auth.md) |
| SEC-009 | bcrypt, scrypt, Argon2 등 패스워드 해싱 알고리즘의 차이점은 무엇인가요? | [04 Q4](04-network-http-auth.md) |
| SEC-015 | CSRF(Cross-Site Request Forgery) 공격의 원리와 방어 방법을 설명해 주세요. | [04 Q4](04-network-http-auth.md) |
| ETC-005 | CI/CD가 무엇이며, CI/CD 파이프라인 구성 시 고려해야 할 사항에 대해 설명해 주세요. | [09 Q4](09-infra-observability.md) |
| ETC-021 | 프레임워크와 라이브러리의 차이에 대해 설명해 주세요. | [05 Q1](05-spring.md) |
| ETC-022 | MVC 패턴이 무엇인가요? | [05 Q5](05-spring.md) |
| ETC-036 | JWT 인증 방식이 무엇인가요? | [04 Q4](04-network-http-auth.md) |
| ETC-037 | Signature는 어떻게 만들어지나요? | [04 Q4](04-network-http-auth.md) |
| ETC-038 | 만약 Access Token이 탈취되면, 어떻게 대응할 수 있을까요? | [04 Q4](04-network-http-auth.md) |
| ETC-039 | 반대로 Refresh Token이 탈취되면, 어떻게 대응해야 할까요? | [04 Q4](04-network-http-auth.md) |
| ETC-061 | 단위 테스트(Unit Test), 통합 테스트(Integration Test), E2E 테스트의 차이와 각각 | [09 Q4](09-infra-observability.md), [09 Q6](09-infra-observability.md) |
| ETC-064 | 의존성 주입(Dependency Injection)이 무엇이며, 왜 사용하나요? | [05 Q1](05-spring.md) |
| ETC-067 | Observability의 세 가지 축(Logs, Metrics, Traces)에 대해 설명해 주세요. | [09 Q5](09-infra-observability.md), [10 Q6](10-resilience-and-scale.md) |
| ETC-068 | CORS(Cross-Origin Resource Sharing)가 무엇이며, 왜 필요한가요? | [10 Q5](10-resilience-and-scale.md) |
| DOCKER-002 | 컨테이너와 가상 머신(VM)의 차이점을 아키텍처 관점에서 설명해 주세요. | [09 Q1](09-infra-observability.md) |
| DOCKER-004 | Docker의 레이어(Layer) 시스템이란 무엇이며, 어떤 장점이 있나요? | [09 Q1](09-infra-observability.md) |
| DOCKER-005 | Docker가 사용하는 Linux 커널 기술인 namespace와 cgroups를 설명해 주세요. | [09 Q1](09-infra-observability.md) |
| DOCKER-014 | 멀티스테이지 빌드(Multi-stage Build)란 무엇이며, 어떤 장점이 있나요? | [09 Q1](09-infra-observability.md) |
| DOCKER-019 | Dockerfile에서 USER 명령어를 사용하는 이유와 보안상의 이점을 설명해 주세요. | [09 Q1](09-infra-observability.md) |
| DOCKER-021 | Dockerfile 작성 시 레이어 수를 줄이고 이미지 크기를 최적화하는 방법을 설명해 주세요. | [09 Q1](09-infra-observability.md) |
| DOCKER-022 | Dockerfile의 빌드 캐시가 무효화되는 조건과 캐시를 효율적으로 활용하는 방법을 설명해 주세요. | [09 Q1](09-infra-observability.md) |
| DOCKER-057 | Docker 컨테이너를 non-root 사용자로 실행해야 하는 이유를 설명해 주세요. | [09 Q1](09-infra-observability.md) |
| DOCKER-095 | Blue-Green 또는 Rolling 배포 전략에서 Docker의 역할을 설명해 주세요. | [09 Q3](09-infra-observability.md) |
| K8S-022 | Deployment의 배포 전략(RollingUpdate, Recreate)을 비교하고, 각각의 사용 시나리 | [09 Q3](09-infra-observability.md) |
| K8S-023 | RollingUpdate 전략에서 maxSurge와 maxUnavailable 설정의 의미와 적절한 값 설정 | [09 Q3](09-infra-observability.md) |
| K8S-053 | ConfigMap의 역할과 생성 방법(literal, file, directory)을 설명해 주세요. | [05 Q7](05-spring.md) |
| K8S-055 | Secret의 역할과 ConfigMap과의 차이점을 설명해 주세요. Secret은 정말 안전한가요? | [05 Q7](05-spring.md) |
| K8S-075 | HPA(Horizontal Pod Autoscaler)의 동작 원리와 설정 방법을 설명해 주세요. | [09 Q3](09-infra-observability.md) |
| K8S-077 | HPA의 스케일링 알고리즘과 stabilizationWindowSeconds 설정의 역할을 설명해 주세요. | [09 Q3](09-infra-observability.md) |
| K8S-096 | Liveness Probe의 역할과 설정 방법(httpGet, tcpSocket, exec)을 설명해 주세요 | [09 Q2](09-infra-observability.md) |
| K8S-097 | Readiness Probe의 역할과 Liveness Probe와의 차이점을 설명해 주세요. | [09 Q2](09-infra-observability.md) |
| K8S-098 | Startup Probe의 역할과 느린 시작 애플리케이션에서의 활용 방법을 설명해 주세요. | [09 Q2](09-infra-observability.md) |
| K8S-100 | 잘못된 Probe 설정으로 인한 문제(CrashLoopBackOff, 서비스 불가 등)와 해결 방법을 설명해 | [09 Q2](09-infra-observability.md) |
| K8S-115 | 노드 유지보수 시 Pod를 안전하게 이동시키는 방법과 PodDisruptionBudget의 역할을 설명해 주 | [09 Q3](09-infra-observability.md) |
