# 02. 동시성 제어 — 경쟁 조건, 세 가지 락, 교착 상태

티켓팅의 핵심 문제는 "같은 좌석을 두 사람에게 팔지 않는 것" 입니다. 이 문서는 그 문제가 왜 생기는지에서 출발해, 프로젝트에 구현한 세 가지 해결책(비관적 락, 낙관적 락, Redis 분산 락)을 비교하고, 락을 쓰면 새로 생기는 문제(교착 상태)까지 이어서 다룹니다.

---

## Q1. 경쟁 조건(Race Condition)이란 무엇인가요? 예를 들어 주세요.

> **면접 문서** [운영체제](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#87b6d990-707e) OS-070, OS-067, OS-068, OS-047 · [Java](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#9723f51a-6224) JAVA-020<br>
> **CS 문서** [동기화](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#4d804264-c608)

**답변.** 둘 이상의 실행 흐름이 공유 자원에 동시에 접근할 때, 실행 순서에 따라 결과가 달라지는 상황을 경쟁 조건이라고 합니다. 가장 흔한 형태는 "확인하고 행동하기(Check-Then-Act)" 입니다. 좌석 예매를 아무 보호 없이 구현하면 이렇게 됩니다.

```java
// ❌ 보호 장치가 없는 구현 (프로젝트에는 없는 코드)
Seat seat = seatRepository.findById(seatId);   // ① 두 요청 모두 AVAILABLE 을 읽음
if (seat.getStatus() == AVAILABLE) {           // ② 둘 다 조건 통과
    seat.setStatus(HELD);                      // ③ 둘 다 HELD 로 바꾸고 예약 생성
    reservationRepository.save(...);
}
```

요청 A 와 B 가 ①을 거의 동시에 실행하면 둘 다 AVAILABLE 을 보고 ②를 통과합니다. 결국 예약이 두 건 생기고 좌석은 두 사람에게 팔립니다. 확인(①②)과 행동(③) 사이에 다른 흐름이 끼어들 수 있는 틈이 있기 때문입니다. 이 틈을 없애려면 확인과 행동을 하나의 원자적(atomic) 단위로 묶어야 하고, 그 단위를 임계 구역(critical section)이라고 부릅니다. 임계 구역에 한 번에 하나의 흐름만 들어가도록 보장하는 것을 상호 배제(mutual exclusion)라고 하며, 이를 구현하는 도구가 락입니다.

**꼬리 질문.**
- *`synchronized` 를 붙이면 해결되지 않나요?* 서버가 한 대일 때는 해결됩니다. 하지만 서버가 여러 대로 늘어나면 `synchronized` 는 같은 JVM 안의 스레드끼리만 막아 주므로 다른 서버의 요청은 막지 못합니다. 또 트랜잭션 커밋보다 락 해제가 먼저 일어나는 문제도 있습니다. 그래서 여러 서버가 공유하는 곳(DB 또는 Redis)에서 상호 배제를 해야 합니다.
- *뮤텍스와 세마포어의 차이는?* 뮤텍스는 한 번에 하나만 들어가는 락이고 잠근 주체만 풀 수 있습니다. 세마포어는 정수 카운터로 동시에 N 개까지 들어가게 허용합니다. 이 프로젝트의 대기열이 "초당 50명 입장" 이라는 점에서 세마포어와 비슷한 역할을 합니다.

---

## Q2. 비관적 락과 낙관적 락의 차이는 무엇인가요?

> **면접 문서** [데이터베이스](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#ec702b6a-e3e8) DB-046, DB-047, DB-048<br>
> **CS 문서** [트랜잭션](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#8d3c8477-1d81)

이 프로젝트는 같은 좌석 점유 로직을 세 가지 방식으로 구현해 두고, 요청마다 `?strategy=` 로 골라 비교할 수 있게 했습니다.

```java
// reservation/application/LockStrategy.java
public enum LockStrategy { PESSIMISTIC, OPTIMISTIC, REDIS_LOCK }
```

### 비관적 락 (Pessimistic Lock)

```java
// concert/domain/SeatRepository.java
@Lock(LockModeType.PESSIMISTIC_WRITE)
@Query("select s from Seat s where s.id = :id")
Optional<Seat> findByIdForUpdate(@Param("id") Long id);
```

**답변.** 비관적 락은 "충돌이 일어날 것" 이라고 가정하고, 데이터를 읽는 순간 먼저 잠급니다. 위 메서드는 `SELECT ... FOR UPDATE` 로 실행되고, InnoDB 는 이 행에 배타 락(X lock)을 겁니다. 같은 행을 `FOR UPDATE` 로 읽으려는 다른 트랜잭션은 앞 트랜잭션이 커밋하거나 롤백할 때까지 기다립니다. 앞 트랜잭션이 커밋해서 좌석이 HELD 가 되면, 기다리던 트랜잭션은 그 최신 값을 읽고 "이미 선택된 좌석" 으로 실패합니다. 정확하고 이해하기 쉬우며, 충돌이 잦을수록 유리합니다. 대가는 기다리는 동안 DB 커넥션을 붙잡고 있다는 점입니다. 인기 좌석 하나에 100명이 몰리면 최대 100개의 트랜잭션이 커넥션을 쥔 채 줄을 서게 됩니다.

### 낙관적 락 (Optimistic Lock)

```java
// concert/domain/Seat.java
@Version
private long version;
```

**답변.** 낙관적 락은 "충돌은 드물 것" 이라고 가정하고, 읽을 때는 잠그지 않습니다. 대신 갱신할 때 "내가 읽은 이후로 아무도 안 바꿨나" 를 버전 번호로 확인합니다. JPA 는 `@Version` 필드가 있으면 `UPDATE seat SET ..., version = 6 WHERE id = ? AND version = 5` 처럼 실행하고, 영향받은 행이 0개면 누군가 먼저 바꾼 것이므로 `OptimisticLockException` 을 던집니다. 락 대기가 없어 DB 커넥션을 오래 잡지 않지만, 충돌이 나면 실패를 애플리케이션이 처리해야 합니다.

```java
// reservation/application/strategy/OptimisticSeatHoldStrategy.java
try {
    return txService.holdWithoutDbLock(command);
} catch (ObjectOptimisticLockingFailureException e) {
    throw new BusinessException(ErrorCode.SEAT_NOT_AVAILABLE, e);
}
```

보통 낙관적 락은 "충돌하면 다시 시도" 와 짝을 이룹니다(재고 수량 차감처럼 다시 읽고 다시 계산하면 성공할 수 있는 경우). 하지만 좌석은 한 사람만 가질 수 있는 자원이라, 버전 충돌은 곧 "다른 사람이 먼저 가져갔다" 는 뜻이고 다시 시도해도 실패합니다. 그래서 재시도 없이 바로 실패로 바꿨습니다. 이 예외가 서비스 메서드 안이 아니라 밖에서 잡히는 이유는, 버전 비교 UPDATE 가 메서드 실행 중이 아니라 트랜잭션 커밋 직전 flush 시점에 실행되기 때문입니다.

**언제 무엇을 쓰나요?** 충돌이 잦고 실패 비용이 크면 비관적 락, 충돌이 드물고 읽기가 많으면 낙관적 락이 일반적인 기준입니다. 좌석 예매 오픈 순간은 충돌이 매우 잦지만, 낙관적 락도 "기다리지 않고 바로 실패" 해서 커넥션을 빨리 돌려준다는 장점이 있습니다. Grafana 의 "좌석 점유 p99 (전략별)" 패널과 `loadtest/ticketing.js` 로 실제 수치를 비교해 볼 수 있습니다.

---

## Q3. 분산 락은 왜 필요하고, Redis 로 어떻게 구현하나요?

> **면접 문서** [데이터베이스](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#ec702b6a-e3e8) DB-049 · [Redis](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#8a29e968-d874) REDIS-011, REDIS-012 · [시스템 설계](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#d7478676-5a4e) SD-081<br>
> **CS 문서** [동기화](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#4d804264-c608) · [합의와 일관성](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#37f4fc1e-a4bc)

```java
// global/redis/RedisDistributedLock.java
Boolean ok = redis.opsForValue().setIfAbsent(lockKey, token, leaseTime);   // SET key token NX PX lease
...
redis.execute(lockReleaseScript, List.of(lockKey), token);
```

```lua
-- resources/scripts/lock_release.lua
if redis.call('GET', KEYS[1]) == ARGV[1] then
    return redis.call('DEL', KEYS[1])
end
return 0
```

**답변.** 분산 락은 여러 서버가 공유하는 저장소를 이용해 서버 간 상호 배제를 하는 방법입니다. 비관적 락도 DB 를 공유 저장소로 쓰는 일종의 분산 락이지만, 경쟁자가 DB 커넥션을 쥔 채 기다린다는 문제가 있었습니다. Redis 락은 경쟁을 DB 앞단에서 정리해서, 락을 얻은 요청만 DB 커넥션을 쓰게 합니다.

획득은 `SET lock:seat:42 {token} NX PX 5000` 한 명령입니다. `NX` 는 키가 없을 때만 성공한다는 뜻이라 한 클라이언트만 성공합니다. `PX 5000` 은 5초 뒤 자동 만료로, 락을 잡은 서버가 해제하기 전에 죽어도 영원히 잠기지 않게 합니다. `token` 은 락을 잡은 주체를 식별하는 무작위 값입니다.

해제를 그냥 `DEL` 로 하면 안 되는 이유가 있습니다. 서버 A 의 작업이 5초를 넘겨 락이 자동 만료되고, 그 사이 서버 B 가 같은 락을 잡았다고 해 봅시다. 뒤늦게 끝난 A 가 `DEL` 하면 B 의 락을 지워 버립니다. 그래서 "값이 내 토큰과 같을 때만 지운다" 를 해야 하는데, `GET` 과 `DEL` 을 따로 보내면 그 사이에 또 끼어들 틈이 생깁니다. Lua 스크립트는 Redis 안에서 다른 명령이 끼어들지 못하게 한 번에 실행되므로 이 둘을 원자적으로 묶을 수 있습니다. Redis 가 명령을 단일 스레드 이벤트 루프에서 하나씩 처리하기 때문에 가능한 일입니다.

**가장 중요한 순서: 락 → 트랜잭션 → 커밋 → 락 해제.**

```java
// reservation/application/strategy/RedisLockSeatHoldStrategy.java (이 클래스에는 @Transactional 이 없다)
return lock.executeWithLock("seat:" + command.seatId(), WAIT, LEASE, () -> {
    return txService.holdWithoutDbLock(command);   // 이 안에서 트랜잭션이 시작되고 커밋됨
});
```

만약 이 메서드 전체에 `@Transactional` 을 붙이면 순서가 "트랜잭션 시작 → 락 → 작업 → 락 해제 → 커밋" 이 됩니다. 락이 풀린 순간부터 커밋 전까지 짧은 틈에 다음 대기자가 들어와 아직 커밋되지 않은 좌석을 AVAILABLE 로 읽고 이중 점유할 수 있습니다. 그래서 락은 바깥 빈에, 트랜잭션은 안쪽 다른 빈(`SeatHoldTxService`)에 두었습니다. 같은 클래스 안에서 호출하면 트랜잭션 프록시를 거치지 않아 `@Transactional` 이 무시되기 때문입니다([05 문서](05-spring.md)의 self-invocation).

**꼬리 질문.**
- *작업이 lease 보다 오래 걸리면?* 락이 먼저 풀려 상호 배제가 깨집니다. 대응은 세 가지입니다. 작업 중 주기적으로 만료를 연장하는 워치독(Redisson 이 제공), 락을 얻을 때마다 증가하는 번호(펜싱 토큰)를 받아 저장소가 더 오래된 번호의 쓰기를 거부하게 하는 방법, 그리고 최종 방어선을 DB 에 두는 방법입니다. 이 프로젝트는 세 번째를 택했습니다. 락 안에서도 `Seat.hold()` 가 상태를 다시 검사하고 `@Version` 이 남아 있으므로, 락이 풀려도 이중 판매는 일어나지 않습니다. 분산 락은 "성능을 위한 직렬화" 이고, 정합성의 최종 책임은 DB 가 집니다.
- *Redis 가 여러 대(마스터-복제)면 안전한가요?* 마스터에 락을 쓰고 복제되기 전에 마스터가 죽으면 새 마스터에는 락이 없습니다. 이를 보완하려는 Redlock 알고리즘(독립된 N 대 중 과반에서 획득)이 있지만, 시계 오차와 GC 정지 때문에 안전하지 않다는 반론(Martin Kleppmann)도 유명합니다. 정합성이 절대적인 곳은 DB 제약을 함께 써야 한다는 결론으로 이어집니다.
- *락을 못 얻으면 어떻게 기다리나요?* 지수 백오프에 지터(무작위 흔들림)를 더해 다시 시도합니다(5ms, 10ms, 20ms … 최대 100ms). 모든 대기자가 같은 순간에 재시도하면 다시 한꺼번에 몰리는 현상(thundering herd)이 생기므로 시간을 흩어 놓습니다.

---

## Q4. 교착 상태(Deadlock)는 왜 생기고 어떻게 막나요?

> **면접 문서** [운영체제](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#87b6d990-707e) OS-051, OS-052, OS-053, OS-054 · [데이터베이스](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#ec702b6a-e3e8) DB-045<br>
> **CS 문서** [동기화](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#4d804264-c608) · [트랜잭션](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#8d3c8477-1d81)

**답변.** 교착 상태는 둘 이상의 흐름이 서로 상대가 가진 자원을 기다리며 영원히 멈추는 상태입니다. 네 가지 조건이 동시에 성립해야 생깁니다. 자원을 한 번에 하나만 쓸 수 있고(상호 배제), 자원을 가진 채 다른 자원을 기다리며(점유 대기), 남이 가진 자원을 빼앗을 수 없고(비선점), 기다림이 원형으로 이어지는 것(순환 대기)입니다. 하나만 깨도 교착은 생기지 않는데, 실무에서 가장 쉽게 깨는 조건이 순환 대기이고 방법은 "모든 곳에서 락을 같은 순서로 잡는 것" 입니다.

**이 프로젝트에서.** 좌석과 예약 두 행을 함께 바꾸는 작업이 세 곳(결제, 취소, 만료 배치) 있습니다. 결제가 좌석 → 예약 순으로 잠그고 취소가 예약 → 좌석 순으로 잠그면, 같은 예약에 대해 두 요청이 동시에 오는 순간 서로를 기다리게 됩니다. 그래서 세 곳 모두 **좌석 → 예약 → 쿠폰** 순서를 지킵니다.

```java
// payment/PaymentTxService.java  confirm()
Long seatId = reservationRepository.findSeatIdById(reservationId)...;   // 잠그지 않고 ID 만
Seat seat = seatRepository.findByIdForUpdate(seatId)...;                 // ① 좌석
Reservation reservation = reservationRepository.findByIdForUpdate(...);  // ② 예약
CouponIssue issue = couponIssueRepository.findForUpdate(...);            // ③ 쿠폰
```

```java
// reservation/application/SeatHoldTxService.java  expireHolds()
int seats = seatRepository.releaseExpiredHolds(now);   // ① 좌석 먼저
reservationRepository.expirePending(now);              // ② 예약 나중
```

첫 줄에서 예약 엔티티 전체가 아니라 좌석 ID 만 조회하는 데도 이유가 있습니다. 예약 엔티티를 먼저 잠금 없이 로딩하면, 뒤에서 같은 예약을 `FOR UPDATE` 로 조회해도 JPA 가 1차 캐시(영속성 컨텍스트)에 이미 있는 옛 객체를 그대로 돌려줍니다. 락은 걸리지만 값은 낡은 것을 보게 되는 함정이라, ID 만 먼저 읽었습니다.

**꼬리 질문.**
- *그래도 교착이 생기면?* InnoDB 는 대기 그래프에서 순환을 감지하면 한쪽 트랜잭션을 즉시 롤백시킵니다(`Deadlock found when trying to get lock`). 애플리케이션은 이 예외를 받으면 재시도하는 것이 일반적입니다. 순환이 아니라 단순히 오래 기다리는 경우는 `innodb_lock_wait_timeout`(기본 50초, `docker-compose.yml` 에서 10초로 줄임)이 끊어 줍니다.
- *자바 코드에서의 교착은 어떻게 진단하나요?* `jstack` 으로 스레드 덤프를 뜨면 JVM 이 "Found one Java-level deadlock" 으로 순환을 알려 줍니다.

---

## Q5. 선착순 쿠폰 100장을 정확히 100장만 발급하려면?

> **면접 문서** [Redis](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#8a29e968-d874) REDIS-003, REDIS-012<br>
> **CS 문서** [전략과 저장소](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#53b6b14b-d9d0)

```lua
-- resources/scripts/coupon_issue.lua
if redis.call('SISMEMBER', KEYS[1], ARGV[1]) == 1 then return -1 end   -- 이미 받음
if redis.call('SCARD', KEYS[1]) >= tonumber(ARGV[2]) then return 0 end  -- 소진
redis.call('SADD', KEYS[1], ARGV[1])
return 1
```

**답변.** DB 로 `count(*)` 를 세고 100 미만이면 INSERT 하는 방식은 Q1 의 Check-Then-Act 문제를 그대로 가집니다. 두 요청이 동시에 99 를 읽으면 101장이 나갑니다. 비관적 락으로 쿠폰 행을 잠그면 정확하지만 수천 명이 한 행 앞에 줄을 서게 됩니다.

이 프로젝트는 Redis Set 과 Lua 스크립트로 "중복 확인 + 수량 확인 + 발급 기록" 을 하나의 원자 연산으로 처리합니다. Redis 는 스크립트 하나를 실행하는 동안 다른 명령을 처리하지 않으므로 중간에 끼어드는 요청이 없습니다. 메모리 연산이라 DB 행 락보다 훨씬 빠르고, DB 에는 당첨이 확정된 사람만 INSERT 합니다. 이 스크립트는 실제 Redis 에서 200명이 동시에 요청하게 해서 정확히 100명만 성공하는 것을 확인했고, 통합 테스트(`CouponConcurrencyIT`)에서는 300명 동시 요청으로 같은 검증을 합니다.

**꼬리 질문.**
- *Redis 에는 기록됐는데 DB INSERT 가 실패하면?* `SREM` 으로 Redis 기록을 되돌립니다(보상). 그 사이에 서버가 죽으면 Redis 에만 남는 불일치가 생길 수 있습니다. 트래픽이 아주 크면 발급 확정 이벤트를 Kafka 로 보내고 컨슈머가 재시도하며 DB 에 쓰게 해서, Redis 를 "판정", Kafka 를 "기록 보장" 으로 역할을 나눕니다.
- *`DECR` 로 남은 수량만 줄이면 안 되나요?* 수량 제한만 필요하면 `DECR` 결과가 0 이상인지로 충분합니다. 하지만 "한 사람당 한 장" 조건까지 원자적으로 보려면 발급자 집합이 필요해서 Set 을 썼습니다.
