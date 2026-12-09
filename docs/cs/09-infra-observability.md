# 09. 인프라와 관측성 — Docker, Kubernetes, CI, Prometheus

---

## Q1. Docker 이미지는 어떻게 만들었고, 왜 그렇게 했나요?

> **면접 문서** [Docker](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#1666b27c-bf23) DOCKER-002, DOCKER-004, DOCKER-005, DOCKER-014, DOCKER-019, DOCKER-021, DOCKER-022, DOCKER-057<br>
> **CS 문서** [컨테이너](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#c757050a-b6f2)

```dockerfile
# Dockerfile (요약)
FROM eclipse-temurin:21-jdk AS build
...
RUN ./gradlew bootJar --no-daemon -x test \
 && java -Djarmode=tools -jar build/libs/*.jar extract --layers --launcher --destination extracted

FROM eclipse-temurin:21-jre
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./
USER app
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
```

**답변.** 컨테이너는 가상 머신과 달리 게스트 OS 없이 호스트 커널을 공유하고, 리눅스의 네임스페이스(프로세스·네트워크·파일시스템을 격리해 보이게 함)와 cgroup(CPU·메모리 사용량 제한)으로 격리된 프로세스입니다. 그래서 가볍고 빨리 뜹니다. 이미지는 읽기 전용 레이어를 쌓은 구조이고, Dockerfile 의 명령 하나가 레이어 하나가 됩니다. 레이어는 캐시되어, 내용이 바뀌지 않은 레이어는 다시 빌드하거나 다시 내려받지 않습니다.

이 Dockerfile 은 두 가지 기법을 씁니다. 첫째, **멀티 스테이지 빌드** 입니다. JDK 와 Gradle 캐시가 있는 빌드 단계와, JRE 만 있는 실행 단계를 나눠 최종 이미지에 빌드 도구가 남지 않습니다. 이미지가 작아지고 공격 표면도 줄어듭니다. 둘째, **레이어 분리** 입니다. 스프링 부트 jar 를 "외부 라이브러리 → 로더 → 스냅샷 라이브러리 → 우리 코드" 순으로 풀어 각각 다른 레이어로 복사합니다. 자주 바뀌지 않는 것을 아래에 두었으므로, 코드만 고친 배포에서는 맨 위의 작은 레이어만 새로 빌드되고 서버도 그 레이어만 내려받습니다.

그 밖에 root 가 아닌 사용자로 실행해 컨테이너 탈출 시 피해를 줄였고, `MaxRAMPercentage=75` 로 JVM 이 컨테이너 메모리 한도의 75%를 힙으로 쓰게 했습니다(나머지는 메타스페이스·스레드 스택·다이렉트 버퍼용). `ExitOnOutOfMemoryError` 는 OOM 이 나면 어정쩡하게 살아 있지 말고 바로 죽어서, 쿠버네티스가 새로 띄우게 합니다.

---

## Q2. 쿠버네티스의 Liveness, Readiness, Startup 프로브는 어떻게 다른가요?

> **면접 문서** [Kubernetes](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#13d1791d-4a67) K8S-096, K8S-097, K8S-098, K8S-100<br>
> **CS 문서** [컨테이너](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#c757050a-b6f2)

```yaml
# k8s/app.yaml
startupProbe:   { httpGet: { path: /actuator/health/liveness,  port: 8080 }, failureThreshold: 30 }
livenessProbe:  { httpGet: { path: /actuator/health/liveness,  port: 8080 } }
readinessProbe: { httpGet: { path: /actuator/health/readiness, port: 8080 } }
```

**답변.** **Liveness** 가 실패하면 쿠버네티스는 컨테이너를 재시작합니다. "프로세스가 고장 나서 재시작해야만 낫는 상태" 일 때만 실패해야 합니다. **Readiness** 가 실패하면 재시작하지 않고 Service 의 엔드포인트에서 빼서 트래픽만 끊습니다. 시작 중이거나 종료 중이거나 잠시 과부하인 상태를 나타냅니다. **Startup** 은 시작이 끝날 때까지 다른 두 프로브를 미룹니다. 이 앱은 시작할 때 Flyway 마이그레이션과 커넥션 풀 준비를 하므로, startup 프로브 없이 liveness 가 일찍 돌면 시작도 못 끝내고 계속 재시작될 수 있습니다.

가장 흔한 실수는 **liveness 에 DB 상태를 넣는 것** 입니다. DB 가 잠깐 느려지면 모든 파드의 liveness 가 실패해 전부 재시작되고, 재시작하면서 한꺼번에 DB 에 다시 붙어 상황을 악화시킵니다. 스프링 부트의 `/actuator/health/liveness` 는 기본적으로 외부 의존성을 보지 않고 애플리케이션 내부 상태만 보므로 그대로 썼습니다.

---

## Q3. 무중단 배포와 우아한 종료(Graceful Shutdown)는 어떻게 하나요?

> **면접 문서** [Kubernetes](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#13d1791d-4a67) K8S-022, K8S-023, K8S-075, K8S-077, K8S-115 · [Docker](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#1666b27c-bf23) DOCKER-095<br>
> **CS 문서** [빌드와 배포](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#3dd15dca-31de)

**답변.** 롤링 업데이트는 새 버전 파드를 하나씩 띄우고 준비되면 옛 버전을 하나씩 내립니다. `maxUnavailable: 0`, `maxSurge: 1` 로 설정하면 항상 기존 개수 이상의 파드가 트래픽을 받으므로 배포 중에도 처리 용량이 줄지 않습니다.

옛 파드를 내릴 때가 까다롭습니다. 쿠버네티스는 파드를 엔드포인트에서 빼는 일과 컨테이너에 종료 신호(SIGTERM)를 보내는 일을 **동시에** 시작합니다. 엔드포인트 제거가 모든 노드와 Ingress 에 퍼지기 전에 앱이 먼저 종료되면, 그 사이 들어온 요청이 실패합니다. 그래서 세 가지를 맞췄습니다.

```yaml
lifecycle:
  preStop:
    exec: { command: ["sh", "-c", "sleep 10"] }   # ① 엔드포인트 제거가 퍼질 시간을 번다
terminationGracePeriodSeconds: 40                  # ③ 전체 종료 유예 시간
```

```yaml
# application.yml
server:
  shutdown: graceful                               # ② 새 요청은 거절, 처리 중인 요청은 마저 끝냄
spring:
  lifecycle:
    timeout-per-shutdown-phase: 20s
```

① `preStop` 의 10초 동안 앱은 정상적으로 요청을 받으며 트래픽이 다른 파드로 옮겨 가길 기다립니다. ② 그 뒤 SIGTERM 을 받으면 스프링이 새 요청을 받지 않고 처리 중인 요청을 최대 20초 동안 마무리합니다. ③ 전체 유예 시간 40초는 ①+②보다 길어야 하고, 넘으면 쿠버네티스가 강제 종료(SIGKILL)합니다.

**PodDisruptionBudget(`minAvailable: 2`)** 은 노드 점검 같은 자발적 중단 때 동시에 내려갈 수 있는 파드 수를 제한해, 점검 중에도 최소 2개가 살아 있게 합니다.

**HPA(수평 파드 오토스케일러)** 는 CPU 사용률 60%를 기준으로 파드 수를 3~10개 사이에서 조절합니다. 줄일 때는 5분간 안정화 기간을 둬서, 트래픽이 잠깐 줄었다고 바로 줄였다가 다시 늘리는 진동(flapping)을 막습니다. 다만 예매 오픈처럼 시각을 아는 폭증은 HPA 가 반응하기 전에 끝나므로, 미리 파드를 늘려 두는(예약 스케일링) 편이 현실적입니다.

---

## Q4. CI 파이프라인은 어떻게 구성했나요?

> **면접 문서** [개발 상식과 기타](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#21ac170f-1aa4) ETC-005, ETC-061<br>
> **CS 문서** [빌드와 배포](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#3dd15dca-31de) · [테스트](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#665f9969-62bd)

**답변.** `.github/workflows/ci.yml` 은 모든 푸시와 PR 에서 빌드와 전체 테스트를 실행합니다. GitHub Actions 의 우분투 러너에는 Docker 가 있으므로 Testcontainers 가 MySQL·Redis·Kafka 컨테이너를 띄워 통합 테스트까지 돌립니다. H2 같은 인메모리 DB 로 대신하지 않은 이유는, `FOR UPDATE SKIP LOCKED`, InnoDB 락 동작, MySQL 문법 같은 이 프로젝트의 핵심을 실제 엔진에서만 검증할 수 있기 때문입니다. main 브랜치에 푸시되고 테스트가 통과하면 Docker 이미지를 빌드해 GitHub Container Registry 에 커밋 해시 태그로 올립니다. 해시 태그를 쓰면 어떤 이미지가 어떤 코드인지 정확히 추적되고 롤백도 쉽습니다.

**테스트 구성.**
- 단위 테스트(스프링 없음): `SeatTest`, `ReservationTest`(도메인 상태 전이), `JwtProviderTest`(만료·위조 토큰). 빠르고, 도메인 규칙을 문서처럼 보여 줍니다.
- 통합 테스트(`@Tag("integration")`): `SeatHoldConcurrencyIT`(3가지 락 전략 × 100명 동시 요청 → 정확히 1명 성공), `CouponConcurrencyIT`(300명 → 정확히 100장), `PaymentFlowIT`(멱등 결제, 쿠폰, 만료, 취소, Kafka 를 거친 알림 도착), `IdempotentConsumerIT`, `AuthApiIT`(토큰 회전·재사용 탐지·로그아웃), `WaitingQueueIT`, `RedisDistributedLockIT`. Docker 가 없는 환경에서는 `./gradlew test -PskipIT` 로 단위 테스트만 돌립니다.

---

## Q5. 모니터링은 무엇을, 어떻게 보나요?

> **면접 문서** [개발 상식과 기타](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#21ac170f-1aa4) ETC-067<br>
> **CS 문서** [관찰성](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#d45cf4ff-3d30)

**답변.** 관측성(observability)의 세 축은 메트릭(수치의 시계열), 로그(개별 사건의 기록), 트레이스(요청 하나가 여러 시스템을 거친 경로)입니다. 이 프로젝트는 메트릭을 중심으로 구성했습니다. 스프링 부트 액추에이터와 Micrometer 가 `/actuator/prometheus` 로 지표를 노출하면, Prometheus 가 5초마다 긁어 가고(pull 방식), Grafana 가 대시보드로 보여 줍니다(`infra/grafana/dashboards/ticketing.json`, `docker compose up` 시 자동 등록).

무엇을 볼지는 두 가지 틀로 정했습니다. 요청 중심의 **RED**(Rate 처리량, Errors 오류율, Duration 응답 시간)는 "사용자가 겪는 품질" 이고, 자원 중심의 **USE**(Utilization 사용률, Saturation 포화도, Errors)는 "어디가 병목인지" 입니다.

| 패널 | 지표 | 의미 |
|---|---|---|
| HTTP 처리량 / p95 | `http_server_requests_seconds_*` | RED |
| 좌석 점유 (전략·결과별), p99 | `ticketing_seat_hold_seconds_*` | 락 전략별 성공률·지연 비교 |
| 대기열 인원 | `ticketing_queue_waiting` | 유입과 처리 속도의 차이 |
| 쿠폰 발급, 레이트 리밋 거절 | `ticketing_coupon_issue_total`, `ticketing_ratelimit_rejected_total` | 비즈니스 이벤트 |
| Outbox 발행 / 실패 / 결제 보상 | `ticketing_outbox_*`, `ticketing_payment_compensated_total` | 비동기 파이프라인 건강도 |
| DB 커넥션 풀 | `hikaricp_connections_active/idle/pending` | USE — `pending` 이 0 보다 크면 커넥션이 포화 |
| JVM 힙, GC 정지 | `jvm_memory_used_bytes`, `jvm_gc_pause_seconds_*` | 메모리 압박 |

**꼬리 질문.**
- *평균 응답 시간 대신 p95, p99 를 보는 이유는?* 평균은 소수의 매우 느린 요청을 가립니다. 100명 중 99명이 10ms, 1명이 5초면 평균은 약 60ms 로 괜찮아 보이지만 그 1명은 5초를 기다렸습니다. 백분위수는 "가장 느린 쪽 사용자들의 경험" 을 보여 줍니다. 여러 서버의 백분위수는 평균을 낼 수 없으므로, 서버마다 히스토그램 버킷을 내보내고 Prometheus 에서 합친 뒤 `histogram_quantile` 로 계산합니다(`percentiles-histogram: true` 설정).
- *메트릭 태그에 회원 ID 를 넣으면 안 되는 이유는?* 태그 값 조합마다 별도의 시계열이 만들어집니다. 회원 ID 처럼 값이 무한히 많은 태그(높은 카디널리티)를 달면 시계열이 폭발해 Prometheus 메모리가 터집니다. 이 프로젝트는 전략 이름, 결과처럼 값의 종류가 몇 개뿐인 것만 태그로 씁니다. 개별 사용자 추적은 로그와 트레이스의 몫입니다.

---

## Q6. 부하 테스트는 어떻게 하나요?

> **면접 문서** [개발 상식과 기타](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#21ac170f-1aa4) ETC-061<br>
> **CS 문서** [테스트](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#665f9969-62bd) · [관찰성](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#d45cf4ff-3d30)

**답변.** `loadtest/ticketing.js` 는 k6 스크립트입니다. 가상 사용자 200명이 가입·로그인한 뒤 인기 좌석 50석에 몰려 무작위로 점유를 시도합니다. 성공은 최대 50건이어야 하고 나머지는 409 여야 하며, 5xx 가 한 건이라도 나오면 실패로 판정합니다(임계값 `server_error: count==0`). `-e STRATEGY=OPTIMISTIC` 처럼 전략을 바꿔 가며 돌리고 Grafana 의 "좌석 점유 p99 (전략별)" 과 "DB 커넥션 풀 pending" 을 비교하면, 비관적 락은 커넥션 대기가 늘고 낙관적 락은 실패가 빨리 돌아오는 차이를 직접 볼 수 있습니다. 이 수치는 면접에서 "왜 그 락을 골랐나요?" 에 대한 근거가 됩니다.
