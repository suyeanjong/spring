# 01. 운영체제 — 프로세스, 스레드, 가상 스레드

이 문서는 "요청 하나가 서버 안에서 어떤 실행 단위 위에서 돌아가는가" 를 따라갑니다. 예매 오픈 순간 수천 개의 요청이 동시에 들어올 때 서버가 버티느냐는 결국 실행 단위(스레드)를 몇 개, 어떻게 쓰느냐의 문제이기 때문입니다.

---

## Q1. 프로세스와 스레드의 차이는 무엇인가요?

> **면접 문서** [운영체제](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#87b6d990-707e) OS-013, OS-014 · [Java](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#9723f51a-6224) JAVA-019<br>
> **CS 문서** [프로세스와 스레드](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#dcb9d1cc-9895)

**답변.** 프로세스는 운영체제가 자원을 할당하는 단위이고, 스레드는 그 프로세스 안에서 CPU 가 실제로 실행하는 흐름의 단위입니다. 프로세스는 각자 독립된 가상 주소 공간(코드·데이터·힙·스택)을 가지므로 한 프로세스가 죽어도 다른 프로세스에 영향이 없지만, 프로세스끼리 데이터를 주고받으려면 파이프나 소켓 같은 IPC(프로세스 간 통신)가 필요합니다. 스레드는 같은 프로세스의 코드·데이터·힙을 공유하고 스택과 레지스터만 따로 가집니다. 그래서 만들고 전환하는 비용이 싸고 메모리로 바로 데이터를 공유할 수 있지만, 같은 데이터를 동시에 고치면 경쟁 조건(race condition)이 생기므로 동기화가 필요합니다.

**이 프로젝트에서.** 스프링 부트 애플리케이션은 JVM 프로세스 하나이고, HTTP 요청 하나는 스레드 하나가 처음부터 끝까지 맡습니다(thread-per-request 모델). 모든 요청 스레드가 같은 힙의 빈(Bean)을 공유하기 때문에, 빈은 상태를 갖지 않게(stateless) 만들었습니다. 상태가 필요한 곳은 `ConcurrentHashMap` 처럼 동시성을 고려한 자료구조를 씁니다.

```java
// coupon/CouponService.java
private final Map<Long, Integer> quantityCache = new ConcurrentHashMap<>();
...
int quantity = quantityCache.computeIfAbsent(couponId, id -> couponRepository.findById(id)...);
```

여러 요청 스레드가 동시에 이 맵을 읽고 쓰므로 일반 `HashMap` 을 쓰면 내부 구조가 깨질 수 있습니다. `ConcurrentHashMap.computeIfAbsent` 는 같은 키에 대해 계산 함수가 한 번만 실행되도록 보장하므로, 쿠폰 수량을 DB 에서 읽는 일이 키마다 한 번만 일어납니다.

**꼬리 질문.**
- *멀티 프로세스 대신 멀티 스레드를 쓰는 이유는?* 문맥 교환 비용이 적고(주소 공간을 바꾸지 않으므로 TLB 를 비울 필요가 없음) 메모리를 공유해 통신이 빠르기 때문입니다. 대신 한 스레드의 치명적 오류가 프로세스 전체를 죽일 수 있다는 위험을 감수합니다.
- *스레드마다 스택이 따로 있는 이유는?* 각 스레드가 서로 다른 함수 호출 흐름을 가지므로 지역 변수와 복귀 주소를 따로 저장해야 하기 때문입니다.

---

## Q2. 문맥 교환(Context Switching)이란 무엇이고 왜 비용이 드나요?

> **면접 문서** [운영체제](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#87b6d990-707e) OS-035, OS-036, OS-038<br>
> **CS 문서** [프로세스와 스레드](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#dcb9d1cc-9895)

**답변.** CPU 가 실행하던 스레드를 멈추고 다른 스레드를 실행하려면, 현재 스레드의 레지스터·프로그램 카운터·스택 포인터를 메모리(PCB/TCB)에 저장하고 다음 스레드의 값을 복원해야 합니다. 이 저장·복원 작업 자체도 시간이 들지만, 더 큰 비용은 간접 비용입니다. 새로 실행되는 스레드는 CPU 캐시에 자기 데이터가 없어서 캐시 미스가 연달아 나고, 프로세스가 바뀌는 경우에는 주소 변환 캐시(TLB)까지 비워집니다. 또 OS 스레드의 전환은 커널 모드로 들어가야 하므로 시스템 콜 비용이 붙습니다.

**이 프로젝트에서.** 그래서 요청마다 OS 스레드를 하나씩 붙잡는 기존 모델은 동시 요청이 수천 개가 되면 문맥 교환과 스레드 메모리(스레드당 기본 스택 약 1MB)가 병목이 됩니다. 다음 질문의 가상 스레드가 이 문제에 대한 답입니다.

---

## Q3. 가상 스레드(Virtual Thread)는 무엇이고 왜 썼나요?

> **면접 문서** [Java](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#9723f51a-6224) JAVA-041, JAVA-042 · [운영체제](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#87b6d990-707e) OS-046<br>
> **CS 문서** [프로세스와 스레드](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#dcb9d1cc-9895)

```yaml
# src/main/resources/application.yml
spring:
  threads:
    virtual:
      enabled: true
```

**답변.** 가상 스레드는 JDK 21 에 정식 도입된, JVM 이 관리하는 가벼운 스레드입니다. 기존 자바 스레드(플랫폼 스레드)는 OS 스레드와 1:1 로 묶여 있었지만, 가상 스레드는 소수의 OS 스레드(캐리어 스레드) 위에 M:N 으로 올라탑니다. 가상 스레드가 DB 응답이나 외부 API 응답을 기다리는 블로킹 I/O 를 만나면, JVM 이 그 가상 스레드의 스택을 힙으로 옮겨 두고(unmount) 캐리어 스레드를 다른 가상 스레드에게 넘깁니다. 응답이 오면 다시 캐리어 위에 올려(mount) 이어서 실행합니다. 이 전환은 커널을 거치지 않는 JVM 내부 작업이라 OS 문맥 교환보다 훨씬 싸고, 가상 스레드 하나의 메모리도 수 KB 수준이라 수십만 개를 만들 수 있습니다.

위 설정 한 줄로 톰캣의 요청 처리, `@Scheduled` 작업, `@Async` 가 모두 가상 스레드에서 돌아갑니다. 이 서비스는 대부분의 시간을 DB·Redis·Kafka·결제 대행사 응답을 기다리는 데 쓰는 I/O 중심 서비스라 효과가 큽니다.

```java
// payment/FakePaymentGateway.java — 결제 대행사 호출 지연을 흉내
Thread.sleep(ThreadLocalRandom.current().nextLong(50, 150));
```

플랫폼 스레드였다면 이 100ms 동안 OS 스레드 하나가 아무 일도 못 하고 묶여 있습니다. 가상 스레드에서는 `sleep` 이 시작되는 순간 캐리어 스레드가 풀려 다른 요청을 처리합니다.

**주의할 점(꼬리 질문 단골).**
- *피닝(pinning)이란?* 가상 스레드가 `synchronized` 블록 안에서 블로킹되면 JDK 21~23 에서는 캐리어에서 내려오지 못하고 캐리어 스레드까지 붙잡습니다. 이걸 피닝이라고 합니다. 그래서 오래 기다리는 코드에서는 `synchronized` 대신 `ReentrantLock` 을 쓰는 게 권장되고, MySQL 드라이버(Connector/J 9.x)도 내부 동기화를 `ReentrantLock` 으로 바꿨습니다. JDK 24 부터는 `synchronized` 피닝이 대부분 해소되었습니다.
- *가상 스레드면 커넥션 풀은 무한히 늘려도 되나요?* 아닙니다. 스레드는 싸졌지만 DB 커넥션은 여전히 비싼 자원입니다. 수천 개의 가상 스레드가 동시에 DB 에 가면 커넥션 풀(20개) 앞에서 줄을 서게 되고, 오히려 DB 쪽에서 병목이 납니다. 그래서 대기열(Redis)로 DB 에 들어가는 속도 자체를 제한합니다([08 문서](08-distributed-system.md)).
- *CPU 연산이 많은 작업에도 유리한가요?* 아닙니다. 가상 스레드는 "기다리는 시간" 을 다른 일에 쓰게 해 주는 것이지 CPU 를 더 주는 게 아닙니다. 계산 위주 작업은 코어 수만큼의 플랫폼 스레드 풀이 적합합니다.

---

## Q4. 스레드 풀과 커넥션 풀 크기는 어떻게 정하나요?

> **면접 문서** [운영체제](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#87b6d990-707e) OS-073 · [Java](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#9723f51a-6224) JAVA-024 · [데이터베이스](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#ec702b6a-e3e8) DB-070, DB-071<br>
> **CS 문서** [프로세스와 스레드](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#dcb9d1cc-9895)

```yaml
# src/main/resources/application.yml
spring:
  datasource:
    hikari:
      maximum-pool-size: ${DB_POOL_SIZE:20}
      connection-timeout: 3000
```

**답변.** 풀을 쓰는 이유는 생성 비용이 큰 자원(스레드, TCP 연결 + DB 인증)을 미리 만들어 두고 재사용하기 위해서입니다. 크기를 정할 때 쓰는 기본 도구는 리틀의 법칙(Little's Law)입니다. 시스템 안에 동시에 머무는 요청 수 L 은 초당 도착률 λ 와 한 요청의 평균 체류 시간 W 의 곱, 즉 L = λ × W 입니다. 예를 들어 DB 를 쓰는 트랜잭션이 초당 1,000 건이고 한 트랜잭션이 커넥션을 평균 10ms 잡는다면, 동시에 필요한 커넥션은 1,000 × 0.01 = 10 개입니다. 여유를 두어 20 개로 잡았습니다.

커넥션 풀은 크게 잡을수록 좋은 게 아닙니다. DB 서버 입장에서는 커넥션마다 메모리와 스레드를 쓰고, 동시에 실행되는 쿼리가 늘수록 락 경합과 문맥 교환이 늘어 전체 처리량이 오히려 떨어집니다. HikariCP 문서의 경험식은 `코어 수 × 2 + 디스크 수` 정도입니다.

`connection-timeout: 3000` 은 커넥션을 3초 안에 못 얻으면 실패시키는 설정입니다. 무한정 기다리게 두면 요청 스레드가 계속 쌓이고, 클라이언트는 이미 타임아웃으로 떠났는데 서버만 일을 하는 상황이 됩니다. 빨리 실패시키는 것(fail-fast)이 장애가 번지는 것을 막습니다.

**이 프로젝트에서.** 커넥션 점유 시간을 줄이는 설계를 함께 했습니다. 컨트롤러 → 서비스 전체에 트랜잭션을 걸지 않고, 대기열 확인(Redis)·공연 조회(캐시)처럼 DB 가 필요 없는 검사를 먼저 끝낸 뒤 좌석을 바꾸는 짧은 구간에만 트랜잭션을 엽니다(`reservation/application/ReservationService.java`). 결제에서도 외부 결제 대행사 호출은 트랜잭션 밖에서 합니다([05 문서](05-spring.md)의 트랜잭션 경계 참고). 커넥션 풀 상태는 Grafana 의 "DB 커넥션 풀" 패널에서 `pending`(커넥션을 기다리는 요청 수)으로 바로 보입니다.

**꼬리 질문.**
- *OSIV 를 끈 이유는?* Open Session In View 가 켜져 있으면 영속성 컨텍스트와 DB 커넥션이 HTTP 응답을 다 쓸 때까지 유지됩니다. 뷰 렌더링이나 직렬화 동안에도 커넥션을 잡고 있게 되므로 `spring.jpa.open-in-view: false` 로 껐습니다.

---

## Q5. 동기/비동기, 블로킹/논블로킹의 차이는?

> **면접 문서** [운영체제](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#87b6d990-707e) OS-119, OS-120, OS-121, OS-122<br>
> **CS 문서** [시스템 인터페이스](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#8c33f162-41ac)

**답변.** 블로킹/논블로킹은 "호출한 함수가 결과가 준비될 때까지 제어권을 돌려주지 않느냐" 의 문제이고, 동기/비동기는 "결과가 준비되었는지를 호출한 쪽이 직접 챙기느냐(동기), 완료를 통지받느냐(비동기)" 의 문제입니다. JDBC 호출은 동기·블로킹입니다. 쿼리 결과가 올 때까지 호출한 스레드가 멈춰 있습니다.

**이 프로젝트에서.** 두 가지 방식으로 블로킹의 비용을 줄였습니다. 첫째, 가상 스레드로 블로킹 코드는 그대로 둔 채 기다리는 동안 OS 스레드를 놓아 주게 했습니다(코드 스타일은 동기, 자원 사용은 논블로킹에 가까움). 둘째, 결제 후 알림 생성처럼 사용자가 결과를 기다릴 필요가 없는 일은 Kafka 로 넘겨 비동기로 처리했습니다([07 문서](07-kafka-messaging.md)). 결제 API 의 응답 시간에는 알림 생성 시간이 포함되지 않습니다.
