# 06. Redis 와 캐시 — 캐시 전략, 장애 패턴, 자료구조

이 프로젝트에서 Redis 는 여섯 가지 역할을 합니다. 캐시(공연 정보), 분산 락, 대기열, 레이트 리밋, 선착순 쿠폰 판정, 토큰 저장소(리프레시·블랙리스트·멱등 키)입니다. 이 문서는 Redis 가 이런 일에 적합한 이유와, 캐시를 쓸 때 생기는 문제들을 다룹니다.

---

## Q1. Redis 는 왜 빠르고, 단일 스레드인데 어떻게 많은 요청을 처리하나요?

> **면접 문서** [Redis](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#8a29e968-d874) REDIS-001, REDIS-002, REDIS-005 · [운영체제](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#87b6d990-707e) OS-121<br>
> **CS 문서** [전략과 저장소](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#53b6b14b-d9d0)

**답변.** Redis 는 데이터를 메모리에 두기 때문에 디스크 I/O 가 없고, 명령 대부분이 O(1) 또는 O(log N) 인 자료구조 연산입니다. 명령 실행은 단일 스레드 이벤트 루프에서 하나씩 처리합니다. 수많은 클라이언트 연결은 I/O 멀티플렉싱(리눅스의 `epoll`)으로 한 스레드가 "읽을 데이터가 도착한 소켓" 만 골라 처리하므로 연결이 많아도 스레드를 늘릴 필요가 없습니다. 명령 하나하나가 마이크로초 단위라, 락이나 문맥 교환 없이 순서대로 처리하는 편이 오히려 빠릅니다. Redis 6 부터는 네트워크 읽기·쓰기만 별도 I/O 스레드로 나눌 수 있지만, 명령 실행은 여전히 단일 스레드입니다.

**이 성질이 동시성 제어에 주는 이점.** 명령이 하나씩 실행되므로 단일 명령은 항상 원자적입니다. 여러 명령을 묶어야 할 때는 Lua 스크립트를 쓰면 스크립트 전체가 다른 명령의 끼어듦 없이 실행됩니다. 이 프로젝트의 Lua 스크립트 네 개(`resources/scripts/*.lua`)가 모두 이 성질을 이용합니다. 반대로 말하면 **오래 걸리는 명령 하나가 Redis 전체를 멈춘다** 는 뜻이기도 합니다. `KEYS *` 처럼 전체를 훑는 명령은 운영에서 쓰지 않고 `SCAN` 을 쓰며, Lua 스크립트도 짧게 유지해야 합니다.

**꼬리 질문.**
- *Redis 가 죽으면 데이터는?* 영속화 방식이 두 가지입니다. RDB 는 주기적으로 메모리 전체의 스냅샷을 파일로 남겨 복구가 빠르지만 마지막 스냅샷 이후 데이터는 잃습니다. AOF 는 모든 쓰기 명령을 로그로 남겨 유실이 적지만 파일이 커서 주기적으로 다시 씁니다(rewrite). `docker-compose.yml` 은 `--appendonly yes` 로 AOF 를 켰습니다. 그래도 캐시와 대기열은 날아가도 복구 가능한 데이터로 설계하고, 결제·좌석 같은 원본 데이터는 MySQL 에만 둡니다.

---

## Q2. 캐시 전략(Cache-Aside, Write-Through, Write-Back)을 비교해 주세요.

> **면접 문서** [시스템 설계](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#d7478676-5a4e) SD-099 · [Redis](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#8a29e968-d874) REDIS-009<br>
> **CS 문서** [전략과 저장소](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#53b6b14b-d9d0)

**답변.** **Cache-Aside(Look-Aside)** 는 애플리케이션이 캐시를 먼저 보고, 없으면 DB 에서 읽어 캐시에 넣는 방식입니다. 캐시가 죽어도 DB 로 읽을 수 있어 장애에 강하고, 실제로 읽히는 데이터만 캐시됩니다. 첫 조회는 항상 느리고, DB 가 바뀌어도 캐시는 TTL 이 끝날 때까지 옛 값을 줄 수 있습니다. **Write-Through** 는 쓸 때 캐시와 DB 에 함께 써서 캐시가 항상 최신이지만, 쓰기마다 두 곳에 써야 하고 안 읽히는 데이터도 캐시됩니다. **Write-Back(Write-Behind)** 은 캐시에만 쓰고 DB 에는 나중에 모아서 씁니다. 쓰기가 아주 빠르지만 캐시가 죽으면 아직 DB 에 안 간 데이터를 잃습니다.

**이 프로젝트에서.** 공연 정보는 Cache-Aside 로 캐시했습니다(`@Cacheable`, TTL 10분). 공연 정보는 거의 바뀌지 않는데 예매 오픈 순간 모든 사용자가 조회하므로 캐시 효과가 가장 큽니다. 반대로 **좌석 상태는 캐시하지 않았습니다.** 초 단위로 바뀌는 데이터를 캐시하면 "빈 좌석" 으로 보고 눌렀는데 이미 팔린 경험이 늘어나고, 그 실패 요청이 오히려 부하를 늘립니다. 대신 `(concert_id, status)` 복합 인덱스로 DB 조회 자체를 싸게 만들었습니다. **무엇을 캐시하지 않을지 정하는 것도 캐시 설계** 입니다.

```java
// global/cache/CacheConfig.java
RedisCacheConfiguration.defaultCacheConfig()
        .entryTtl(properties.cache().concertTtl())
        .disableCachingNullValues()
        .serializeValuesWith(SerializationPair.fromSerializer(
                new Jackson2JsonRedisSerializer<>(objectMapper, ConcertResponse.class)));
```

값은 JDK 직렬화 대신 JSON 으로 저장합니다. JDK 직렬화는 클래스 구조가 조금만 바뀌어도 기존 캐시를 읽다가 실패하고, `redis-cli` 로 내용을 확인할 수도 없습니다.

---

## Q3. 캐시 스탬피드, 캐시 관통, 캐시 눈사태를 설명해 주세요.

> **면접 문서** [Redis](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#8a29e968-d874) REDIS-032<br>
> **CS 문서** [전략과 저장소](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#53b6b14b-d9d0) · [성능과 안정성](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#364744fe-b35c)

**답변.**

**캐시 스탬피드(Cache Stampede, Thundering Herd)** 는 인기 키가 만료되는 순간, 그 키를 원하던 수많은 요청이 동시에 캐시 미스를 보고 모두 DB 로 가는 현상입니다. 이 프로젝트는 `@Cacheable(sync = true)` 로 한 서버 안에서는 한 요청만 DB 에 가고 나머지는 기다리게 했습니다. 서버가 여러 대면 서버 수만큼은 DB 로 가므로, 더 큰 규모에서는 분산 락으로 "재계산할 한 명" 을 정하거나, 만료 전에 확률적으로 미리 갱신하는 방식(PER, Probabilistic Early Recomputation), 또는 만료 없이 백그라운드에서 주기적으로 갱신하는 방식을 씁니다.

**캐시 관통(Cache Penetration)** 은 DB 에도 없는 키(예: 존재하지 않는 공연 ID 99999)를 반복 조회해서 매번 캐시 미스 → DB 조회가 일어나는 것입니다. 악의적으로 무작위 ID 를 보내면 캐시가 무력화됩니다. 대응은 "없음" 자체를 짧은 TTL 로 캐시하거나, 존재하는 키 집합을 블룸 필터로 먼저 걸러 내는 것입니다. 이 프로젝트는 `disableCachingNullValues()` 로 없음을 캐시하지 않는 대신, 없는 공연은 예외(404)로 처리하고 레이트 리밋으로 반복 요청 자체를 제한합니다.

**캐시 눈사태(Cache Avalanche)** 는 많은 키가 같은 시각에 한꺼번에 만료되거나 캐시 서버가 통째로 죽어서 DB 로 트래픽이 쏟아지는 것입니다. 대응은 TTL 에 무작위 값을 더해 만료 시각을 흩어 놓는 것(jitter), 캐시를 복제·클러스터로 구성하는 것, DB 앞에 서킷 브레이커를 두는 것입니다.

---

## Q4. 이 프로젝트에서 쓴 Redis 자료구조를 설명해 주세요.

> **면접 문서** [Redis](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#8a29e968-d874) REDIS-003, REDIS-027, REDIS-028<br>
> **CS 문서** [전략과 저장소](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#53b6b14b-d9d0)

| 용도 | 자료구조 | 핵심 명령 | 코드 |
|---|---|---|---|
| 분산 락 | String | `SET key token NX PX`, Lua `GET`+`DEL` | `global/redis/RedisDistributedLock.java` |
| 대기열 | Sorted Set | `ZADD NX`, `ZRANK`, `ZPOPMIN` | `queue/WaitingQueueService.java` |
| 입장 토큰 | String + TTL | `SET ... EX` | `scripts/queue_admit.lua` |
| 레이트 리밋 | Hash | `HMGET`, `HSET`, `PEXPIRE` | `scripts/token_bucket.lua` |
| 선착순 쿠폰 | Set | `SISMEMBER`, `SCARD`, `SADD` | `scripts/coupon_issue.lua` |
| 리프레시 토큰 | String + TTL | `GETDEL` | `auth/TokenStore.java` |
| 멱등 키 | String + TTL | `SET NX EX` | `payment/IdempotencyStore.java` |

**Sorted Set 을 대기열로 쓴 이유.** Sorted Set 은 각 멤버에 점수(score)를 붙여 점수 순으로 정렬된 상태를 유지하는 자료구조로, 내부적으로 스킵 리스트(정렬된 연결 리스트에 여러 층의 "건너뛰기" 포인터를 둔 구조)와 해시 테이블을 함께 씁니다. 점수에 진입 시각을 넣으면 먼저 온 사람이 앞에 서는 줄이 되고, `ZRANK` 로 내 순번을 O(log N) 에, `ZPOPMIN` 으로 맨 앞 N 명을 한 번에 꺼낼 수 있습니다. 리스트(`LPUSH`/`RPOP`)로도 줄을 만들 수 있지만, "내가 몇 번째인지" 를 알려면 O(N) 으로 훑어야 하고 같은 사람이 두 번 줄을 서는 것도 막기 어렵습니다. `ZADD NX` 는 이미 있는 멤버의 점수를 바꾸지 않으므로 새로고침해도 순번이 뒤로 밀리지 않습니다.

---

## Q5. Redis Cluster 에서 Lua 스크립트를 쓸 때 주의점은?

> **면접 문서** [Redis](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#8a29e968-d874) REDIS-007, REDIS-014<br>
> **CS 문서** [분산 저장](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#58755b15-cef5)

```java
// queue/WaitingQueueService.java
static String waitingKey(Long concertId) { return "queue:{" + concertId + "}:waiting"; }
static String activeKeyPrefix(Long concertId) { return "queue:{" + concertId + "}:active:"; }
```

**답변.** Redis Cluster 는 키 공간을 16,384 개의 해시 슬롯으로 나누고 슬롯을 여러 노드에 분산합니다. 키가 어느 슬롯에 갈지는 키 이름의 CRC16 해시로 정해집니다. Lua 스크립트나 여러 키를 다루는 명령은 모든 키가 같은 슬롯에 있어야 실행됩니다(다른 노드에 있으면 원자적으로 실행할 수 없으므로). 키 이름에 `{...}` 를 넣으면 중괄호 안의 문자열만으로 슬롯을 계산하는데, 이를 해시 태그라고 합니다. 대기열의 대기 키와 입장 토큰 키에 같은 `{concertId}` 를 넣어서, 클러스터로 확장해도 한 공연의 키가 같은 슬롯에 모여 `queue_admit.lua` 가 그대로 동작하게 했습니다. 해시 태그를 너무 넓게 쓰면(모든 키에 같은 태그) 한 노드에 데이터가 몰리는 핫스팟이 되므로, 공연 단위로만 묶었습니다.

---

## Q6. `maxmemory-policy` 는 무엇이고 왜 `volatile-lru` 인가요?

> **면접 문서** [Redis](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#8a29e968-d874) REDIS-010, REDIS-013<br>
> **CS 문서** [전략과 저장소](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#53b6b14b-d9d0)

**답변.** Redis 메모리가 한도에 닿았을 때 어떤 키를 지울지 정하는 정책입니다. `noeviction` 은 지우지 않고 쓰기를 거부하고, `allkeys-lru` 는 모든 키 중 가장 오래 안 쓰인 것을, `volatile-lru` 는 TTL 이 걸린 키 중에서만 가장 오래 안 쓰인 것을 지웁니다. LRU 대신 사용 빈도 기준의 LFU 도 있습니다. 이 프로젝트의 Redis 에는 지워져도 되는 캐시(TTL 있음)와 지워지면 안 되는 데이터(쿠폰 발급자 집합, TTL 없음)가 함께 있으므로, TTL 이 있는 키에서만 지우는 `volatile-lru` 를 썼습니다(`docker-compose.yml`). 규모가 커지면 캐시용과 상태 저장용 Redis 를 분리하는 것이 더 깔끔합니다.
