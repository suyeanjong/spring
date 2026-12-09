# 05. 스프링 — DI, AOP 프록시, 트랜잭션 경계, 필터 순서

---

## Q1. IoC 와 DI 는 무엇이고, 왜 생성자 주입을 쓰나요?

> **면접 문서** [개발 상식과 기타](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#21ac170f-1aa4) ETC-064, ETC-021<br>
> **CS 문서** [아키텍처](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#42ef0265-e64d)

**답변.** 제어의 역전(IoC)은 객체를 누가 만들고 언제 연결할지를 개발자 코드가 아니라 프레임워크(스프링 컨테이너)가 정하는 것입니다. 의존성 주입(DI)은 그 구체적인 방법으로, 객체가 필요한 협력 객체를 스스로 `new` 하지 않고 외부에서 받습니다. 그 덕분에 구현을 바꿔 끼우기 쉽고(테스트에서 가짜 구현 주입), 객체 간 결합이 인터페이스 수준으로 느슨해집니다.

```java
// payment/PaymentService.java
public PaymentService(IdempotencyStore idempotencyStore, PaymentTxService txService,
                      PaymentGateway gateway, ObjectMapper objectMapper, TicketingMetrics metrics) { ... }
```

`PaymentService` 는 `PaymentGateway` 인터페이스만 알고, 실제로는 `FakePaymentGateway` 가 주입됩니다. 실제 PG 연동으로 바꿀 때 `PaymentService` 코드는 그대로입니다.

이 프로젝트는 모든 의존성을 생성자로 받고 필드를 `final` 로 선언했습니다. 생성자 주입은 객체가 만들어지는 순간 필요한 의존성이 모두 채워져 있음을 보장하고(불완전한 객체가 없음), `final` 로 이후 바뀌지 않음을 보장하며, 스프링 없이도 `new` 로 만들어 단위 테스트할 수 있습니다. `JwtProviderTest` 가 스프링 컨텍스트 없이 `new JwtProvider(props, fixedClock)` 으로 테스트하는 것이 그 예입니다. 또 순환 의존이 있으면 애플리케이션 시작 시점에 바로 실패해서 설계 문제를 일찍 알려 줍니다.

**시간도 주입한다.** `LocalDateTime.now()` 를 코드 곳곳에서 직접 부르면 "5분 뒤" 를 테스트할 방법이 없습니다. 그래서 `Clock` 을 빈으로 등록해(`global/config/ClockConfig.java`) 주입받고, 테스트에서는 고정된 시계를 넣습니다.

---

## Q2. 스프링 AOP 는 어떻게 동작하나요? `@Transactional` 이 무시되는 경우는?

> **면접 문서** [Java](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#9723f51a-6224) JAVA-031, JAVA-032<br>
> **CS 문서** [아키텍처](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#42ef0265-e64d)

**답변.** AOP(관점 지향 프로그래밍)는 트랜잭션, 로깅, 캐시처럼 여러 곳에 공통으로 필요한 부가 기능(횡단 관심사)을 비즈니스 코드에서 분리하는 기법입니다. 스프링은 이를 **프록시** 로 구현합니다. `@Transactional` 이 붙은 빈을 등록할 때 원본 객체 대신 원본을 감싼 프록시 객체를 컨테이너에 넣고, 다른 빈은 이 프록시를 주입받습니다. 프록시는 메서드 호출을 가로채 "트랜잭션 시작 → 원본 메서드 호출 → 커밋 또는 롤백" 을 수행합니다. 인터페이스가 없는 클래스는 CGLIB 으로 클래스를 상속한 프록시를 만듭니다.

이 구조 때문에 생기는 대표적인 함정이 **자기 호출(self-invocation)** 입니다. 같은 클래스 안에서 `this.method()` 로 부르면 프록시를 거치지 않고 원본 객체의 메서드를 직접 부르므로, 그 메서드의 `@Transactional` 은 동작하지 않습니다. 같은 이유로 `private` 메서드에 붙인 `@Transactional` 도 프록시가 가로챌 수 없어 무시됩니다.

**이 프로젝트에서 — 일부러 클래스를 나눈 이유.** Redis 분산 락은 "락 획득 → 트랜잭션 → 커밋 → 락 해제" 순서가 필요합니다([02 문서](02-concurrency-lock.md)). 락을 잡는 메서드와 트랜잭션 메서드가 같은 클래스에 있으면 자기 호출이 되어 트랜잭션이 걸리지 않습니다. 그래서 트랜잭션 경계를 가진 메서드를 별도 빈 `SeatHoldTxService` 로 분리하고, 락을 잡는 `RedisLockSeatHoldStrategy` 가 그 빈을 주입받아 부릅니다. 결제도 같은 구조입니다(`PaymentService` → `PaymentTxService`).

```java
// reservation/application/SeatHoldTxService.java (클래스 주석)
// 같은 클래스 안에서 this.holdXxx() 로 부르면 프록시를 거치지 않아 트랜잭션이 시작되지 않는다(self-invocation 문제).
```

---

## Q3. 트랜잭션 경계는 어디에 두어야 하나요?

> **면접 문서** [데이터베이스](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#ec702b6a-e3e8) DB-015, DB-016<br>
> **CS 문서** [트랜잭션](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#8d3c8477-1d81)

**답변.** 트랜잭션은 짧을수록 좋습니다. 트랜잭션이 열려 있는 동안 DB 커넥션을 점유하고, 잠금 읽기를 했다면 행 락도 붙잡고 있기 때문입니다. 원칙은 "DB 일관성이 필요한 최소 범위만 트랜잭션으로 묶고, 외부 시스템 호출은 밖으로 뺀다" 입니다.

**이 프로젝트의 결제 흐름.**

```java
// payment/PaymentService.java  (이 클래스에는 @Transactional 이 없다)
Optional<String> previous = idempotencyStore.begin(...);                 // ① Redis
PaymentTxService.Quote quote = txService.quote(...);                     // ② 짧은 읽기 전용 트랜잭션
PaymentGateway.Approval approval = gateway.approve(key, quote.payAmount()); // ③ 외부 PG — 트랜잭션 밖
try {
    response = txService.confirm(...);                                    // ④ 짧은 쓰기 트랜잭션(락 + 재검증)
} catch (RuntimeException e) {
    gateway.cancel(approval.transactionId());                             // ⑤ 보상
    throw e;
}
```

만약 메서드 전체를 하나의 트랜잭션으로 묶으면, PG 가 응답하는 수백 ms~수 초 동안 DB 커넥션과 좌석 행 락을 붙잡게 됩니다. 결제가 몰리면 커넥션 풀이 바닥나고, 결제와 상관없는 공연 조회까지 커넥션을 못 얻어 장애가 번집니다. 그래서 ②와 ④를 짧은 트랜잭션 두 개로 나누고 ③을 그 사이에 두었습니다.

나눈 대가는 ②와 ④ 사이에 상황이 바뀔 수 있다는 것입니다(그 사이 예약 만료, 쿠폰 다른 곳에서 사용). 그래서 ④에서 락을 걸고 모든 조건을 처음부터 다시 검사하고, ④가 실패하면 이미 승인된 PG 결제를 취소합니다(⑤, 보상 트랜잭션). 이 "검사 → 외부 호출 → 재검사 후 확정, 실패 시 보상" 이 분산 환경에서 트랜잭션을 다루는 기본 패턴입니다([08 문서](08-distributed-system.md)의 Saga).

**꼬리 질문.**
- *`readOnly = true` 는 무엇을 하나요?* 하이버네이트가 엔티티 스냅샷을 만들지 않고 변경 감지(dirty checking)와 flush 를 건너뛰어 메모리와 CPU 를 아낍니다. MySQL 드라이버에는 읽기 전용 힌트가 전달되고, 읽기 전용 복제본으로 라우팅하는 설정의 기준이 되기도 합니다.
- *체크 예외가 나면 롤백되나요?* 기본적으로 스프링은 `RuntimeException` 과 `Error` 에서만 롤백하고 체크 예외에서는 커밋합니다. 이 프로젝트의 비즈니스 예외(`BusinessException`)는 `RuntimeException` 이라 롤백됩니다. 체크 예외에서도 롤백하려면 `rollbackFor` 를 지정합니다.

---

## Q4. 트랜잭션 전파(Propagation)는 무엇이고 어디에 썼나요?

> **면접 문서** [시스템 설계](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#d7478676-5a4e) SD-028, SD-029<br>
> **CS 문서** [이벤트 설계](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#e00a64d1-cced)

**답변.** 전파 속성은 "이미 트랜잭션이 진행 중일 때 이 메서드가 호출되면 어떻게 할지" 를 정합니다. 기본값 `REQUIRED` 는 진행 중인 트랜잭션에 참여하고 없으면 새로 시작합니다. `REQUIRES_NEW` 는 항상 새 트랜잭션을 따로 시작하고(바깥 트랜잭션은 잠시 보류), `MANDATORY` 는 진행 중인 트랜잭션이 반드시 있어야 하며 없으면 예외를 던집니다.

```java
// outbox/OutboxRecorder.java
@Transactional(propagation = Propagation.MANDATORY)
public void record(String aggregateType, Object aggregateId, String eventType, Object payload) { ... }
```

**이 프로젝트에서.** 이벤트를 outbox 테이블에 기록하는 메서드는 반드시 비즈니스 변경과 **같은** 트랜잭션 안에서 실행되어야 합니다. 그래야 결제가 롤백될 때 이벤트 기록도 함께 사라집니다. 누군가 실수로 트랜잭션 밖에서 이 메서드를 부르면, 기본값 `REQUIRED` 였다면 혼자 새 트랜잭션을 만들어 이벤트만 커밋해 버립니다(결제는 없는데 "결제 완료" 이벤트가 나감). `MANDATORY` 로 두면 그 실수가 즉시 예외로 드러납니다. 전파 속성을 "의도를 강제하는 장치" 로 쓴 예입니다.

---

## Q5. 필터, 인터셉터, 스프링 시큐리티는 어떤 순서로 실행되나요?

> **면접 문서** [개발 상식과 기타](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#21ac170f-1aa4) ETC-022 · [Java](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#9723f51a-6224) JAVA-023<br>
> **CS 문서** [웹 서버](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#fb20d028-6a48)

**답변.** 요청은 서블릿 컨테이너(톰캣) → 서블릿 필터 체인 → 디스패처 서블릿 → 핸들러 인터셉터 → 컨트롤러 순으로 들어갑니다. 필터는 서블릿 스펙이라 스프링 MVC 바깥에서 모든 요청을 다루고, 인터셉터는 스프링 MVC 안에서 어떤 컨트롤러로 갈지 정해진 뒤 실행됩니다. 스프링 시큐리티는 `DelegatingFilterProxy` 라는 필터 하나로 등록되어(기본 순서 -100) 그 안에 자체 필터 체인을 가집니다.

```java
// global/ratelimit/RateLimitConfig.java
bean.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);   // 시큐리티 필터(-100)보다 먼저
```

**이 프로젝트에서.** 레이트 리밋 필터를 시큐리티보다 앞에 두었습니다. 인증 필터는 JWT 서명을 검증하고 Redis 블랙리스트를 조회하는데, 공격 트래픽이 그 비용을 쓰기 전에 걸러야 하기 때문입니다. 그래서 `@Component` 로 자동 등록하지 않고 `FilterRegistrationBean` 으로 순서를 명시했습니다. JWT 인증 필터는 시큐리티 체인 안에서 `UsernamePasswordAuthenticationFilter` 앞에 넣었습니다(`auth/SecurityConfig.java`). 인증 정보는 `SecurityContextHolder` 에 저장되는데, 기본적으로 `ThreadLocal` 이라 요청을 처리하는 스레드에 묶입니다. 가상 스레드에서도 `ThreadLocal` 은 가상 스레드별로 동작합니다.

---

## Q6. `@Cacheable` 은 어떻게 동작하나요?

> **면접 문서** [시스템 설계](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#d7478676-5a4e) SD-099<br>
> **CS 문서** [전략과 저장소](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#53b6b14b-d9d0)

```java
// concert/application/ConcertService.java
@Cacheable(cacheNames = CacheNames.CONCERT, key = "#concertId", sync = true)
@Transactional(readOnly = true)
public ConcertResponse getConcert(Long concertId) { ... }
```

**답변.** `@Cacheable` 도 AOP 프록시로 동작합니다. 프록시가 캐시에서 키를 먼저 찾고, 있으면 메서드를 실행하지 않고 캐시 값을 돌려주며, 없으면 메서드를 실행한 결과를 캐시에 넣습니다. 그래서 자기 호출 함정이 똑같이 적용됩니다. `sync = true` 는 캐시가 비어 있을 때 같은 키로 동시에 들어온 요청 중 한 스레드만 메서드를 실행하고 나머지는 그 결과를 기다리게 해서, 캐시 만료 순간 DB 로 요청이 몰리는 것을 한 서버 안에서 막아 줍니다. 엔티티 대신 불변 DTO(`record ConcertResponse`)를 캐시하는 이유는, 엔티티에는 지연 로딩 프록시나 영속성 컨텍스트 상태가 얽혀 있어 직렬화하기 위험하기 때문입니다. 캐시 전략 전반은 [06 문서](06-redis-cache.md)에서 다룹니다.

---

## Q7. 설정 값은 어떻게 관리하나요?

> **면접 문서** [Kubernetes](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#13d1791d-4a67) K8S-053, K8S-055<br>
> **CS 문서** [빌드와 배포](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#3dd15dca-31de)

**답변.** `@Value("${...}")` 를 여기저기 흩뿌리면 설정 키 오타를 실행해 보기 전엔 알 수 없고, 어떤 설정이 있는지 한눈에 보기도 어렵습니다. 이 프로젝트는 `ticketing.*` 설정 전체를 `@ConfigurationProperties` 레코드 하나로 묶었습니다(`global/config/TicketingProperties.java`). `Duration` 같은 타입으로 바로 변환되고(`5m` → 5분), 관련 설정이 한 파일에 모여 문서 역할을 합니다. 비밀 값(DB 비밀번호, JWT 키)은 `${JWT_SECRET:...}` 처럼 환경 변수로 받아 저장소에 남기지 않고, 쿠버네티스에서는 Secret 으로 주입합니다(`k8s/app.yaml`).
