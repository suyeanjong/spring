# 04. 네트워크·HTTP·인증 — TCP, 멱등성, 상태 코드, JWT

이 문서는 클라이언트의 요청이 서버에 닿기까지(TCP·HTTP), 그리고 서버가 "누가 보낸 요청인지" 를 확인하기까지(인증)를 다룹니다.

---

## Q1. TCP 3-way handshake 와 4-way handshake 를 설명해 주세요.

> **면접 문서** [네트워크](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#930b8fd7-f014) NET-035, NET-039, NET-042, NET-044, NET-048, NET-052<br>
> **CS 문서** [전송과 소켓](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#bf8a4589-2401)

**답변.** TCP 는 데이터를 보내기 전에 양쪽이 서로 받을 준비가 됐는지, 그리고 각자 어떤 순서 번호(sequence number)로 시작할지를 맞추는 연결 수립 과정을 거칩니다. 클라이언트가 자기 초기 순서 번호를 담아 SYN 을 보내고, 서버가 그 번호 + 1 을 확인(ACK)하면서 자기 초기 순서 번호를 담은 SYN 을 함께 보내고(SYN+ACK), 클라이언트가 서버 번호 + 1 을 ACK 하면 연결이 열립니다. 세 번이 필요한 이유는 양방향 각각에 대해 "내 번호를 보냈다 → 상대가 받았다" 를 확인해야 하는데, 가운데 서버의 SYN 과 ACK 를 하나로 합칠 수 있기 때문입니다.

서버 쪽에서 보면, SYN 을 받은 연결은 SYN 큐(반쯤 열린 연결)에, 3-way 가 끝난 연결은 accept 큐(백로그)에 들어가 애플리케이션이 `accept()` 로 꺼내 가기를 기다립니다. 예매 오픈처럼 연결이 한꺼번에 몰리면 이 큐가 차서 새 연결이 거절될 수 있습니다(톰캣의 `server.tomcat.accept-count` 가 이 백로그 크기입니다).

연결 종료는 4번입니다. 한쪽이 "더 보낼 데이터 없음" 으로 FIN 을 보내면 상대는 ACK 하지만, 상대는 아직 보낼 데이터가 남았을 수 있으므로 다 보낸 뒤 자기 FIN 을 따로 보냅니다(반만 닫힌 상태, half-close). 그래서 열 때와 달리 ACK 와 FIN 을 합치지 못해 4번이 됩니다. 먼저 닫은 쪽은 마지막 ACK 를 보낸 뒤 TIME_WAIT 상태로 잠시(2MSL) 기다리는데, 마지막 ACK 가 유실되어 상대가 FIN 을 다시 보낼 경우에 대비하고, 늦게 도착한 옛 연결의 패킷이 같은 포트를 쓰는 새 연결에 섞이지 않게 하기 위해서입니다.

**이 프로젝트와의 연결.** 연결 수립이 비싸기 때문에 이 서비스는 모든 외부 자원과의 연결을 재사용합니다. DB 는 HikariCP 커넥션 풀, Redis 는 Lettuce 의 공유 커넥션(하나의 TCP 연결 위에서 여러 명령을 파이프라인으로 보냄), Kafka 는 프로듀서가 브로커별로 유지하는 연결을 씁니다. HTTP/1.1 의 Keep-Alive 도 같은 목적입니다.

**꼬리 질문.**
- *TCP 와 UDP 의 차이는?* TCP 는 연결 지향, 순서 보장, 재전송, 흐름 제어(수신 측 버퍼에 맞춰 속도 조절), 혼잡 제어(네트워크 상태에 맞춰 속도 조절)를 제공합니다. UDP 는 이런 보장 없이 데이터그램을 그대로 보내 지연이 작습니다. HTTP/3(QUIC)은 UDP 위에 신뢰성을 직접 구현해 TCP 의 연결 수립 지연과 HOL 블로킹 문제를 줄였습니다.

---

## Q2. HTTP 메서드의 "안전함" 과 "멱등성" 은 무엇인가요?

> **면접 문서** [네트워크](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#930b8fd7-f014) NET-017, NET-018, NET-020<br>
> **CS 문서** [통신 방식](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#a42b2076-cdb3)

**답변.** 안전한(safe) 메서드는 서버 상태를 바꾸지 않는 메서드로 GET, HEAD, OPTIONS 가 해당합니다. 멱등한(idempotent) 메서드는 같은 요청을 여러 번 보내도 서버 상태가 한 번 보낸 것과 같은 메서드로, 안전한 메서드에 더해 PUT 과 DELETE 가 해당합니다. PUT 은 "이 값으로 덮어쓰기" 라 몇 번 해도 결과가 같고, DELETE 는 첫 번째에 지워지면 이후엔 이미 없는 상태가 유지됩니다. POST 는 멱등하지 않습니다. "결제하기" POST 를 두 번 보내면 두 번 결제될 수 있습니다.

멱등성이 중요한 이유는 네트워크에서 "요청이 실패했는지, 응답만 사라졌는지" 를 클라이언트가 구분할 수 없기 때문입니다. 타임아웃이 나면 클라이언트는 다시 보내야 하는데, 멱등한 요청은 안심하고 재시도할 수 있지만 POST 는 그렇지 않습니다.

**이 프로젝트에서 — POST 를 멱등하게 만들기.** 결제 API 는 POST 지만 `Idempotency-Key` 헤더로 멱등성을 부여했습니다. 클라이언트가 결제 시도마다 UUID 를 하나 만들어 재시도할 때도 같은 값을 보냅니다.

```java
// payment/IdempotencyStore.java
Boolean acquired = redis.opsForValue().setIfAbsent(redisKey, "P|" + fingerprint, PROCESSING_TTL);
if (Boolean.TRUE.equals(acquired)) return Optional.empty();   // 처음 온 요청 → 처리 진행
String value = redis.opsForValue().get(redisKey);
...
if (!parts[1].equals(fingerprint)) throw ...IDEMPOTENCY_KEY_REUSED;   // 같은 키, 다른 내용
if ("P".equals(parts[0]))           throw ...IDEMPOTENCY_IN_PROGRESS;  // 아직 처리 중
return Optional.of(parts[2]);                                          // 완료됨 → 저장된 응답 그대로
```

키를 처음 본 요청만 `SET NX` 에 성공해 결제를 진행하고, 상태를 "처리 중(P)" 으로 기록합니다. 처리 중에 같은 키가 또 오면(버튼 연타) 409 로 거절하고, 처리가 끝난 뒤 오면(타임아웃 후 재시도) 결제를 다시 하지 않고 저장해 둔 첫 응답을 그대로 돌려줍니다. 클라이언트는 "응답을 못 받았던 첫 결제" 의 결과를 재시도로 받아 보게 됩니다. 요청 본문 요약(fingerprint)을 함께 저장해, 같은 키로 다른 예약을 결제하려는 클라이언트 버그도 422 로 막습니다. Redis 기록이 유실되는 경우까지 대비해 DB 에도 `UNIQUE (member_id, idempotency_key)` 를 걸었습니다.

결제 대행사(PG) 호출에도 같은 키를 넘깁니다(`gateway.approve(idempotencyKey, amount)`). 서버와 PG 사이에서도 같은 문제(응답 유실 후 재시도)가 생기기 때문에, 멱등성은 호출 체인 전체에서 이어져야 합니다.

---

## Q3. 이 API 는 어떤 상태 코드를 왜 쓰나요?

> **면접 문서** [네트워크](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#930b8fd7-f014) NET-013, NET-014, NET-015<br>
> **CS 문서** [인터넷과 웹](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#cd0f38aa-c96e)

**답변.** 상태 코드는 클라이언트가 "다음에 뭘 해야 하는지" 를 알려 주는 계약입니다. 4xx 는 클라이언트가 요청을 바꿔야 하는 경우, 5xx 는 서버 문제라 같은 요청을 나중에 다시 보내 볼 수 있는 경우입니다. 이 프로젝트는 모든 에러를 RFC 9457 Problem Details 형식(`type`, `title`, `status`, `detail`)에 기계가 읽을 수 있는 `code` 를 더해 돌려줍니다(`global/error/GlobalExceptionHandler.java`).

| 상황 | 코드 | 이유 |
|---|---|---|
| 좌석 점유 성공 | 201 Created | 예약이라는 새 자원이 생겼으므로 |
| 토큰 없음/만료/위조 | 401 Unauthorized | "누구인지 모름" → 다시 로그인 |
| 남의 예약 결제, 대기열 미통과 | 403 Forbidden | "누구인지는 알지만 권한 없음" |
| 이미 선택된 좌석, 쿠폰 소진 | 409 Conflict | 요청은 올바르나 현재 자원 상태와 충돌 |
| 같은 멱등 키로 다른 요청 | 422 Unprocessable Content | 형식은 맞지만 의미상 처리 불가 |
| 레이트 리밋 초과 | 429 Too Many Requests + `Retry-After` | 언제 다시 보내면 되는지 알려 줌 |
| 예상 못한 서버 오류 | 500 | 내부 정보(스택 트레이스)는 숨기고 로그로만 남김 |

**꼬리 질문.**
- *로그인 실패 시 "없는 이메일" 과 "틀린 비밀번호" 를 구분해 알려 주면 안 되나요?* 구분하면 공격자가 어떤 이메일이 가입되어 있는지 알아낼 수 있습니다(계정 열거). 그래서 둘 다 같은 `INVALID_CREDENTIALS` 로 응답합니다(`AuthService.login`).

---

## Q4. 세션 인증과 토큰(JWT) 인증의 차이는? 왜 JWT 를 썼나요?

> **면접 문서** [네트워크](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#930b8fd7-f014) NET-022, NET-024, NET-030 · [개발 상식과 기타](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#21ac170f-1aa4) ETC-036, ETC-037, ETC-038, ETC-039 · [보안](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#2789dd71-c184) SEC-003, SEC-008, SEC-009, SEC-015<br>
> **CS 문서** [인증과 인가](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#eb8c864c-cfc3) · [웹 보안](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#9dace746-1077)

**답변.** 세션 인증은 로그인하면 서버가 세션 저장소에 사용자 정보를 저장하고 클라이언트에는 세션 ID 만 쿠키로 줍니다. 요청마다 서버가 세션 ID 로 저장소를 조회해 누군지 확인합니다. 상태가 서버에 있으므로 언제든 세션을 지워 강제 로그아웃할 수 있지만, 서버가 여러 대면 세션을 공유해야 합니다(스티키 세션 또는 Redis 세션 저장소).

JWT 는 서버가 사용자 정보(claims)를 담은 토큰에 서명해서 클라이언트에 주고, 서버는 요청마다 서명만 검증합니다. 서버가 아무것도 저장하지 않으므로(무상태) 어떤 서버로 요청이 가도 바로 검증할 수 있어 수평 확장에 유리합니다. JWT 는 `헤더.페이로드.서명` 세 부분을 Base64URL 로 인코딩한 것으로, **페이로드는 암호화가 아니라 인코딩일 뿐** 이라 누구나 읽을 수 있습니다. 그래서 비밀번호 같은 민감 정보는 넣지 않습니다. 서명은 페이로드가 바뀌지 않았다는 것(무결성)만 보장합니다.

JWT 의 가장 큰 약점은 **발급한 토큰을 중간에 무효화할 수 없다** 는 점입니다. 서버가 상태를 안 가지니 "이 토큰은 이제 쓰지 마" 라고 기록할 곳이 없습니다. 이 프로젝트는 이 약점을 세 가지로 보완했습니다.

**① 짧은 수명의 액세스 토큰 + 긴 수명의 리프레시 토큰.** 액세스 토큰은 15분만 유효합니다. 탈취되어도 피해 시간이 짧습니다. 15분마다 다시 로그인하게 할 수는 없으므로, 14일짜리 리프레시 토큰으로 새 액세스 토큰을 받습니다. 리프레시 토큰은 JWT 가 아니라 서버(Redis)에 저장하는 무작위 문자열이라 언제든 폐기할 수 있습니다. "검증은 무상태로 빠르게, 폐기 가능성은 리프레시 쪽 상태로" 라는 절충입니다.

**② 리프레시 토큰 회전(Rotation) + 재사용 탐지.**

```java
// auth/TokenStore.java  rotate()
String value = redis.opsForValue().getAndDelete(key(refreshToken));   // GETDEL: 읽고 즉시 삭제
if (value == null) {
    String reusedFamily = redis.opsForValue().get(usedKey(refreshToken));
    if (reusedFamily != null) {
        revokeFamily(reusedFamily);                                      // 탈취 의심 → 계열 전체 폐기
        throw new BusinessException(ErrorCode.TOKEN_REUSE_DETECTED);
    }
    throw new BusinessException(ErrorCode.INVALID_TOKEN);
}
redis.opsForValue().set(usedKey(refreshToken), familyId, refreshTtl);   // 쓴 토큰은 "사용됨" 으로 기록
return new Rotated(memberId, issueInFamily(memberId, familyId));         // 새 토큰 발급
```

리프레시할 때마다 새 리프레시 토큰을 주고 옛 것은 "사용됨" 으로 옮깁니다. 정상 사용자는 항상 최신 토큰만 씁니다. 그런데 누군가 "사용됨" 토큰을 다시 내민다면, 공격자와 사용자 중 한쪽이 옛 토큰을 들고 있다는 뜻이므로 그 로그인(계열, family)에서 나온 토큰을 전부 폐기해 둘 다 다시 로그인하게 합니다. `GETDEL` 로 읽기와 삭제를 한 명령으로 처리해, 같은 토큰으로 동시에 두 번 리프레시해도 한쪽만 성공합니다. `AuthApiIT` 테스트가 이 시나리오를 검증합니다.

**③ 로그아웃 시 액세스 토큰 블랙리스트.** 로그아웃하면 액세스 토큰의 고유 ID(`jti`)를 Redis 에 남은 만료 시간만큼만 저장하고, 인증 필터가 요청마다 확인합니다. 만료 시간이 지나면 토큰 자체가 무효이므로 블랙리스트도 자동으로 사라집니다(TTL). 이 확인 때문에 완전한 무상태는 아니게 되지만, Redis 의 키 존재 확인 한 번(O(1))이라 비용이 작습니다.

**꼬리 질문.**
- *HS256 과 RS256 의 차이는?* HS256 은 하나의 비밀 키로 서명과 검증을 모두 하는 대칭 방식이라, 검증하는 모든 서버가 서명도 할 수 있습니다. RS256 은 개인 키로 서명하고 공개 키로 검증하는 비대칭 방식이라, 인증 서버만 개인 키를 갖고 다른 서비스는 공개 키로 검증만 합니다. 서비스가 하나인 이 프로젝트는 HS256 을 썼고, 키는 256비트 이상이어야 합니다(`Keys.hmacShaKeyFor` 가 짧은 키를 거부합니다).
- *JWT 를 쓰는데 CSRF 방어를 끈 이유는?* CSRF 는 브라우저가 쿠키를 자동으로 실어 보내는 성질을 악용하는 공격입니다. 이 API 는 토큰을 `Authorization` 헤더로 받고, 이 헤더는 브라우저가 자동으로 붙이지 않으므로 CSRF 대상이 아닙니다. 토큰을 쿠키에 담는 방식이라면 CSRF 방어(SameSite 쿠키, CSRF 토큰)가 다시 필요합니다.
- *비밀번호는 어떻게 저장하나요?* BCrypt 로 해시합니다. BCrypt 는 사용자마다 다른 무작위 솔트를 섞어 같은 비밀번호도 다른 해시가 되게 하고(레인보우 테이블 무력화), 일부러 느리게 설계되어(cost 10 = 2^10 라운드) DB 가 유출되어도 무차별 대입 비용이 큽니다. SHA-256 같은 일반 해시는 너무 빨라서 비밀번호 저장에 부적합합니다.

---

## Q5. 클라이언트 IP 는 어떻게 알아내나요? (레이트 리밋의 키)

> **면접 문서** [네트워크](https://claude.ai/artifact/Nc2GTwxU62pYCamCWsiGBx#930b8fd7-f014) NET-092, NET-093<br>
> **CS 문서** [트래픽 관리](https://claude.ai/artifact/7Gic8qgkaEvi83YzbPGz99#f8b90795-5c64)

**답변.** 서버가 로드밸런서나 리버스 프록시 뒤에 있으면 TCP 연결의 상대 주소(`remoteAddr`)는 프록시의 IP 입니다. 프록시는 원래 클라이언트 IP 를 `X-Forwarded-For` 헤더에 덧붙여 전달하므로 그 첫 값을 씁니다. 단, 이 헤더는 클라이언트가 처음부터 위조해서 보낼 수 있습니다. 그래서 운영에서는 "신뢰하는 프록시가 덧붙인 값만" 믿도록 설정하고(스프링의 `server.forward-headers-strategy=native` + 프록시에서 헤더 덮어쓰기), 이 프로젝트 코드에도 그 주의점을 주석으로 남겼습니다(`global/ratelimit/RateLimitFilter.java`).
