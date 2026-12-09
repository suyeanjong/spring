# 03. 데이터베이스 — 인덱스, 트랜잭션, 격리 수준, InnoDB 락

이 문서는 `src/main/resources/db/migration/V1__init.sql` 의 스키마 한 줄 한 줄이 왜 그렇게 생겼는지를 설명하면서 DB 면접 주제를 다룹니다.

---

## Q1. 인덱스는 왜 빠르고, 어떤 자료구조인가요?

> **면접 문서** [데이터베이스](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#ec702b6a-e3e8) DB-025, DB-026, DB-029, DB-031, DB-035, DB-037<br>
> **CS 문서** [인덱스](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#221a1dc9-3e34)

**답변.** 인덱스가 없으면 DB 는 조건에 맞는 행을 찾기 위해 테이블 전체를 읽어야 합니다(풀 스캔, O(N)). 인덱스는 특정 컬럼 값을 정렬된 상태로 따로 보관해 두고 찾는 값까지 빠르게 내려가게 해 주는 자료구조이고, MySQL InnoDB 는 B+Tree 를 씁니다. B+Tree 는 한 노드에 수백 개의 키를 담는 아주 넓고 낮은 트리라서, 수천만 행이어도 높이가 3~4 정도입니다. 디스크(또는 버퍼 풀) 페이지를 3~4번만 읽으면 원하는 행에 도달하므로 O(log N) 으로 찾습니다. 실제 데이터는 리프 노드에만 있고 리프 노드끼리 연결 리스트로 이어져 있어서, `BETWEEN` 이나 `ORDER BY` 같은 범위 탐색도 리프를 따라 순서대로 읽으면 됩니다. 이 점이 해시 인덱스(동등 비교만 O(1), 범위 탐색 불가)와의 차이입니다.

InnoDB 에서는 기본 키(PK)로 만든 인덱스가 곧 테이블 자체입니다(클러스터드 인덱스). PK 리프 노드에 행 전체가 들어 있습니다. 다른 인덱스(세컨더리 인덱스)의 리프에는 행 대신 PK 값이 들어 있어서, 세컨더리 인덱스로 찾은 뒤 PK 인덱스를 한 번 더 타야 행을 읽을 수 있습니다.

**대가.** 인덱스는 쓰기를 느리게 합니다. INSERT·UPDATE·DELETE 때마다 인덱스 트리도 함께 고쳐야 하고 저장 공간도 더 씁니다. 그래서 "자주 실행되는 조회의 WHERE·ORDER BY 에 맞춰 꼭 필요한 것만" 만듭니다.

---

## Q2. 복합 인덱스의 컬럼 순서는 어떻게 정하나요?

> **면접 문서** [데이터베이스](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#ec702b6a-e3e8) DB-033, DB-034, DB-053, DB-054, DB-076<br>
> **CS 문서** [인덱스](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#221a1dc9-3e34)

```sql
-- V1__init.sql
KEY idx_seat_concert_status (concert_id, status),
KEY idx_seat_status_held_until (status, held_until),
KEY idx_reservation_member_created (member_id, created_at),
```

**답변.** 복합 인덱스 `(A, B)` 는 A 로 먼저 정렬하고, A 가 같은 것끼리 B 로 정렬한 B+Tree 입니다. 전화번호부가 성으로 먼저, 같은 성 안에서 이름으로 정렬된 것과 같습니다. 그래서 왼쪽 컬럼부터 차례로 조건이 있어야 인덱스를 탈 수 있습니다(leftmost prefix rule). `WHERE A = ?` 나 `WHERE A = ? AND B = ?` 는 인덱스를 쓰지만, `WHERE B = ?` 만으로는 쓸 수 없습니다. 이름만 알고 전화번호부에서 사람을 찾을 수 없는 것과 같습니다.

순서를 정하는 기준은 대체로 이렇습니다. 동등 조건(`=`)에 쓰이는 컬럼을 앞에, 범위 조건(`<`, `>`, `BETWEEN`)이나 정렬에 쓰이는 컬럼을 뒤에 둡니다. 범위 조건이 나온 컬럼 다음부터는 인덱스로 범위를 좁히는 데 쓰이지 못하기 때문입니다.

**이 프로젝트에서.**

- `idx_seat_concert_status (concert_id, status)` — "이 공연의 빈 좌석" 조회(`SeatRepository.findByConcertIdAndStatusOrderBySeatNo`)는 두 조건 모두 동등 비교라 둘 다 인덱스로 좁힙니다.
- `idx_seat_status_held_until (status, held_until)` — 만료 배치의 `WHERE status = 'HELD' AND held_until <= now` 는 동등 조건 `status` 를 앞에, 범위 조건 `held_until` 을 뒤에 두었습니다. 순서를 반대로 `(held_until, status)` 로 하면 `held_until` 범위로 훑은 뒤 `status` 는 하나씩 걸러야 합니다.
- `idx_reservation_member_created (member_id, created_at)` — "내 예약 최신순 20개" 는 `member_id` 로 좁힌 뒤 `created_at` 이 이미 정렬되어 있으므로 별도 정렬(filesort) 없이 뒤에서부터 20개만 읽고 끝납니다.
- `idx_outbox_status_id (status, id)` — 릴레이의 `WHERE status = 'PENDING' ORDER BY id LIMIT 100` 도 같은 원리입니다.

**꼬리 질문.**
- *커버링 인덱스란?* 쿼리에 필요한 컬럼이 전부 인덱스 안에 있어서 PK 인덱스로 돌아가 행을 읽을 필요가 없는 경우입니다. `EXPLAIN` 의 `Extra` 에 `Using index` 로 나타납니다. 예를 들어 `SELECT status FROM seat WHERE concert_id = 1` 은 `idx_seat_concert_status` 만으로 끝납니다(세컨더리 인덱스 리프에 PK 도 있으므로 `id` 까지 커버됩니다).
- *카디널리티가 낮은 컬럼(status 처럼 값이 3종류)에 인덱스를 거는 건 의미 없지 않나요?* 단독으로는 효과가 적습니다. 하지만 복합 인덱스의 일부일 때나, 값의 분포가 치우쳐 있을 때(HELD 는 전체 좌석 중 극히 일부) 범위를 크게 줄여 줍니다. 옵티마이저는 통계를 보고 판단하므로 `EXPLAIN` 으로 확인하는 것이 원칙입니다.
- *인덱스가 있는데 안 타는 경우는?* 인덱스 컬럼을 함수나 연산으로 가공할 때(`WHERE DATE(created_at) = ...`), 타입이 맞지 않아 암묵적 변환이 일어날 때, `LIKE '%abc'` 처럼 앞이 와일드카드일 때, 옵티마이저가 풀 스캔이 더 싸다고 판단할 때(조건에 맞는 행이 대부분일 때)입니다.

---

## Q3. 트랜잭션과 ACID 를 설명해 주세요.

> **면접 문서** [데이터베이스](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#ec702b6a-e3e8) DB-010, DB-011, DB-012, DB-014, DB-015<br>
> **CS 문서** [트랜잭션](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#8d3c8477-1d81)

**답변.** 트랜잭션은 "전부 성공하거나 전부 없던 일이 되어야 하는" 작업의 묶음입니다. 결제 확정을 예로 들면, 좌석을 SOLD 로, 예약을 CONFIRMED 로, 결제 행 INSERT, 쿠폰 사용 처리, 이벤트 기록까지 다섯 가지 변경이 하나의 트랜잭션입니다(`PaymentTxService.confirm`). 이 중 하나만 반영되면 "돈은 냈는데 좌석이 없는" 상태가 됩니다.

트랜잭션이 지켜야 하는 성질이 ACID 입니다. **원자성(Atomicity)** 은 전부 반영되거나 전부 취소되는 것으로, InnoDB 는 바꾸기 전 값을 언두 로그(undo log)에 남겨 두었다가 롤백 시 되돌립니다. **일관성(Consistency)** 은 트랜잭션 전후로 제약 조건(UNIQUE, FK 등)이 항상 지켜지는 것입니다. **격리성(Isolation)** 은 동시에 실행되는 트랜잭션들이 서로의 중간 상태를 보지 않는 것이고, 어느 정도까지 격리할지는 격리 수준으로 조절합니다. **지속성(Durability)** 은 커밋된 결과가 장애 후에도 남는 것으로, InnoDB 는 변경 내용을 리두 로그(redo log)에 먼저 디스크에 쓰고(WAL, Write-Ahead Logging) 데이터 페이지는 나중에 씁니다. 커밋 시점에 순차 쓰기인 로그만 디스크에 내리면 되므로 빠르면서도 안전합니다.

**이 프로젝트에서 "일관성" 의 최종 방어선.** 애플리케이션 코드의 검사는 경쟁 조건으로 뚫릴 수 있으므로, 절대 깨지면 안 되는 규칙은 DB 제약으로도 걸었습니다.

```sql
UNIQUE KEY uk_member_email (email),                           -- 같은 이메일 동시 가입
UNIQUE KEY uk_payment_idempotency (member_id, idempotency_key), -- 같은 멱등 키 이중 결제
UNIQUE KEY uk_payment_reservation (reservation_id),           -- 한 예약에 결제 두 번
UNIQUE KEY uk_coupon_issue (coupon_id, member_id),            -- 쿠폰 중복 발급
```

```java
// auth/AuthService.java
if (memberRepository.existsByEmail(email)) { throw ...EMAIL_DUPLICATED; }   // 빠른 실패용
try {
    memberRepository.saveAndFlush(new Member(...));
} catch (DataIntegrityViolationException e) {                                // 진짜 방어선
    throw new BusinessException(ErrorCode.EMAIL_DUPLICATED, e);
}
```

`existsByEmail` 만으로는 두 요청이 동시에 "없음" 을 보고 둘 다 INSERT 할 수 있습니다. 그 경우 두 번째 INSERT 는 UNIQUE 제약에 걸려 예외가 나고, 이를 같은 에러 코드로 바꿔 줍니다.

---

## Q4. 격리 수준과 각 수준에서 생기는 이상 현상을 설명해 주세요.

> **면접 문서** [데이터베이스](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#ec702b6a-e3e8) DB-013, DB-017, DB-020, DB-021<br>
> **CS 문서** [트랜잭션](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#8d3c8477-1d81)

**답변.** 격리 수준은 "동시에 실행되는 다른 트랜잭션의 변경을 얼마나 볼 수 있느냐" 를 정합니다. 낮을수록 동시성이 높고 이상 현상이 많아집니다.

| 격리 수준 | Dirty Read | Non-Repeatable Read | Phantom Read |
|---|---|---|---|
| READ UNCOMMITTED | 발생 | 발생 | 발생 |
| READ COMMITTED | - | 발생 | 발생 |
| REPEATABLE READ (MySQL 기본) | - | - | 표준상 발생, InnoDB 는 대부분 방지 |
| SERIALIZABLE | - | - | - |

**Dirty Read** 는 다른 트랜잭션이 아직 커밋하지 않은 값을 읽는 것입니다. 그 트랜잭션이 롤백하면 존재한 적 없는 값을 본 셈이 됩니다. **Non-Repeatable Read** 는 같은 트랜잭션 안에서 같은 행을 두 번 읽었는데 그 사이 다른 트랜잭션의 커밋으로 값이 달라지는 것입니다. **Phantom Read** 는 같은 조건으로 두 번 조회했는데 그 사이 다른 트랜잭션이 INSERT 한 행이 새로 나타나는 것입니다.

**InnoDB 는 어떻게 REPEATABLE READ 를 구현하나요 — MVCC.** InnoDB 는 행을 고칠 때 이전 버전을 언두 로그에 남기고, 각 트랜잭션은 시작 시점(정확히는 첫 읽기 시점)의 스냅샷을 봅니다. 일반 `SELECT` 는 락 없이 이 스냅샷을 읽습니다(일관된 읽기, consistent read). 그래서 읽기와 쓰기가 서로를 막지 않습니다. 이것이 MVCC(다중 버전 동시성 제어)입니다.

**함정 — 스냅샷 읽기로 검사하고 쓰면 갱신 손실이 생긴다.** MVCC 의 일반 `SELECT` 는 "과거의 값" 을 보기 때문에, 그 값을 보고 판단한 뒤 UPDATE 하면 그 사이 다른 트랜잭션의 커밋을 덮어쓸 수 있습니다(lost update). 그래서 읽은 값을 근거로 쓰기를 할 때는 잠금 읽기(`SELECT ... FOR UPDATE`)를 씁니다. 잠금 읽기는 스냅샷이 아니라 **가장 최근에 커밋된 값** 을 읽고 락을 겁니다.

```java
// reservation/domain/ReservationRepository.java
/**
 * 잠금 읽기(locking read)는 MVCC 스냅샷이 아니라 "가장 최근에 커밋된 값" 을 읽는다.
 * 그래서 다른 트랜잭션(만료 배치)이 방금 EXPIRED 로 바꾼 것을 놓치지 않는다.
 */
@Lock(LockModeType.PESSIMISTIC_WRITE)
Optional<Reservation> findByIdForUpdate(@Param("id") Long id);
```

결제 확정은 예약이 PENDING 인지 확인한 뒤 CONFIRMED 로 바꿉니다. 만약 일반 조회로 PENDING 을 확인했는데 그 사이 만료 배치가 EXPIRED 로 바꾸고 커밋했다면, 결제가 그 위에 CONFIRMED 를 덮어쓰게 됩니다. 잠금 읽기로 읽으면 배치의 커밋 결과(EXPIRED)를 보거나, 배치가 아직 진행 중이면 끝날 때까지 기다립니다.

**꼬리 질문.**
- *InnoDB REPEATABLE READ 에서 팬텀이 대부분 안 생기는 이유는?* 일반 `SELECT` 는 스냅샷을 보므로 새 행이 안 보이고, 잠금 읽기는 인덱스 레코드와 그 앞의 빈 구간까지 함께 잠그는 넥스트 키 락으로 범위 사이의 INSERT 자체를 막기 때문입니다. 다만 일반 SELECT 와 잠금 읽기를 섞으면 팬텀처럼 보이는 경우가 있습니다.
- *격리 수준을 SERIALIZABLE 로 올리면 다 해결되지 않나요?* InnoDB 의 SERIALIZABLE 은 모든 일반 SELECT 를 공유 락 읽기로 바꿉니다. 정확하지만 읽기끼리도 쓰기와 충돌해 동시성이 크게 떨어집니다. 필요한 곳에만 잠금 읽기를 쓰는 것이 보통입니다.

---

## Q5. InnoDB 의 레코드 락, 갭 락, 넥스트 키 락은 무엇인가요?

> **면접 문서** [데이터베이스](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#ec702b6a-e3e8) DB-046, DB-047<br>
> **CS 문서** [트랜잭션](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#8d3c8477-1d81)

**답변.** InnoDB 의 행 락은 사실 행이 아니라 **인덱스 레코드** 에 겁니다. 레코드 락은 인덱스 레코드 하나를 잠그고, 갭 락은 인덱스 레코드 사이의 "빈 공간" 을 잠가 그 사이에 INSERT 를 막으며, 넥스트 키 락은 레코드 락 + 그 앞의 갭 락입니다. REPEATABLE READ 에서 범위 조건으로 잠금 읽기를 하면 넥스트 키 락이 걸려 팬텀을 막습니다.

**이 프로젝트에서.** 좌석 점유는 PK 동등 조건(`WHERE id = ?`)으로 `FOR UPDATE` 하므로 그 레코드 하나만 잠깁니다. 다른 좌석을 고르는 사용자는 전혀 영향을 받지 않습니다. 반면 만료 배치의 벌크 UPDATE 는 `idx_seat_status_held_until` 범위를 훑으므로 그 범위에 넥스트 키 락이 걸립니다. 좌석 테이블에는 INSERT 가 없어서 갭 락의 부작용이 작지만, 인덱스가 없었다면 테이블 전체를 훑으며 모든 행을 잠갔을 것입니다. **인덱스는 성능뿐 아니라 락의 범위도 결정한다** 는 점이 핵심입니다.

---

## Q6. JPA 를 쓸 때 주의할 DB 관련 함정은?

> **면접 문서** [데이터베이스](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#ec702b6a-e3e8) DB-075<br>
> **CS 문서** [관계 모델](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#b811940b-b676)

**① 영속성 컨텍스트와 벌크 연산.** JPA 는 조회한 엔티티를 트랜잭션 동안 1차 캐시(영속성 컨텍스트)에 보관하고, 같은 ID 를 다시 조회하면 DB 대신 캐시의 객체를 돌려줍니다. 그런데 JPQL 벌크 UPDATE 는 1차 캐시를 거치지 않고 DB 를 직접 고칩니다. 그래서 벌크 UPDATE 뒤에 같은 엔티티를 조회하면 옛 값이 보입니다.

```java
// concert/domain/SeatRepository.java
@Modifying(clearAutomatically = true, flushAutomatically = true)
@Query("update Seat s set s.status = ...AVAILABLE, ..., s.version = s.version + 1 where ...")
int releaseExpiredHolds(@Param("now") LocalDateTime now);
```

`flushAutomatically` 는 벌크 연산 전에 아직 DB 에 안 보낸 변경을 먼저 보내고, `clearAutomatically` 는 벌크 연산 후 1차 캐시를 비워 다음 조회가 DB 에서 새로 읽게 합니다. `version` 을 직접 올리는 이유는, 이 좌석을 낙관적 락으로 들고 있던 다른 트랜잭션이 배치의 변경을 덮어쓰지 못하게 하기 위해서입니다.

**② N+1 문제.** 연관 엔티티를 지연 로딩하면 목록 N 개를 조회한 뒤 각각의 연관 엔티티를 1번씩 더 조회해 쿼리가 N+1 번 나갑니다. 이 프로젝트는 엔티티 간 연관 관계 매핑 대신 ID 로 참조해서(`Reservation.seatId`) 문제 자체를 피했고, 필요할 경우를 대비해 `hibernate.default_batch_fetch_size: 100`(지연 로딩을 IN 절로 묶어 한 번에)을 설정했습니다. 대안은 fetch join 입니다.

**③ IDENTITY 전략과 쓰기 지연.** `GenerationType.IDENTITY` 는 DB 가 AUTO_INCREMENT 로 ID 를 만들기 때문에, JPA 가 ID 를 알려면 `save()` 즉시 INSERT 를 보내야 합니다. 그래서 IDENTITY 엔티티는 INSERT 를 모아 보내는 배치 INSERT 가 되지 않습니다. 대량 INSERT 가 필요하면 JDBC 배치나 다른 ID 전략을 씁니다.

---

## Q7. 정규화와 반정규화, 이 스키마는 어떻게 했나요?

> **면접 문서** [데이터베이스](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#ec702b6a-e3e8) DB-060, DB-061, DB-063<br>
> **CS 문서** [관계 모델](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#b811940b-b676)

**답변.** 정규화는 중복을 없애 한 사실을 한 곳에만 저장하도록 테이블을 나누는 것이고, 갱신 이상(한 곳만 고쳐서 데이터가 어긋나는 문제)을 막습니다. 반정규화는 조회 성능을 위해 의도적으로 중복을 허용하는 것입니다.

**이 프로젝트에서.** `reservation.amount` 는 `seat.price` 의 복사본입니다. 정규화 관점에선 중복이지만, 예약 시점의 가격을 기록하는 것이므로 의미가 다릅니다. 나중에 좌석 가격이 바뀌어도 이미 잡은 예약 금액은 바뀌면 안 되기 때문입니다(이력 데이터). `payment.amount/discount` 도 같은 이유입니다. 반대로 좌석 상태는 `seat.status` 한 곳에만 두고 예약 테이블에서 유추하지 않았습니다. "지금 이 좌석이 팔렸나" 를 두 곳에서 관리하면 서로 어긋날 수 있기 때문입니다.
