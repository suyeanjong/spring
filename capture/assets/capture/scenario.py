"""앱(API·Swagger) 캡처 시나리오 — capture.yml 워크플로가 docker compose 로 앱을 띄운 뒤 실행한다."""
APP = {"ready": "http://localhost:8080/actuator/health", "timeout": 600}
BASE = "http://localhost:8080"
VIEWPORT = (1280, 800)
J = {"Content-Type": "application/json"}


def login(email, save="t"):
    return [
        {"title": f"가입 ({email})", "method": "POST", "url": "/api/auth/signup",
         "json": {"email": email, "password": "password123", "name": email.split("@")[0]}},
        {"title": "로그인 → 액세스 토큰", "method": "POST", "url": "/api/auth/login",
         "json": {"email": email, "password": "password123"}, "save": {save: "accessToken", "rt": "refreshToken"}},
    ]


def auth(k="t"):
    return {"Authorization": "Bearer {%s}" % k}


SHOTS = {
    "swagger": {"url": "/swagger-ui.html", "steps": [("wait_for", ".opblock"), ("wait", 800)]},
}

VIDEOS = {
    "swagger_seats": {"url": "/swagger-ui.html", "max_seconds": 30, "steps": [
        ("wait_for", ".opblock"), ("wait", 800),
        ("click", '[data-path="/api/concerts/{concertId}/seats"]'), ("wait", 700),
        ("click", "text=Try it out"), ("wait", 500),
        ("fill", 'input[placeholder="concertId"]', "1"), ("wait", 400),
        ("click", "text=Execute"), ("wait_for", ".live-responses-table"), ("wait", 800),
        ("scroll", 500), ("wait", 2000),
    ]},
}

API = {
    "booking": login("fan1@test.com") + [
        {"title": "대기열 진입", "method": "POST", "url": "/api/concerts/1/queue", "headers": auth()},
        {"sleep": 2, "title": "1초마다 50명씩 입장 — 잠시 대기"},
        {"title": "내 대기 상태", "method": "GET", "url": "/api/concerts/1/queue/me", "headers": auth()},
        {"title": "좌석 7번 임시 점유", "method": "POST", "url": "/api/reservations", "headers": auth(),
         "json": {"concertId": 1, "seatId": 7}, "save": {"rid": "id"}},
        {"title": "결제 (Idempotency-Key)", "method": "POST", "url": "/api/payments",
         "headers": dict(auth(), **{"Idempotency-Key": "order-fan1-1"}), "json": {"reservationId": "{rid}"}},
    ],
    "idempotency": login("fan2@test.com") + [
        {"title": "대기열 진입", "method": "POST", "url": "/api/concerts/1/queue", "headers": auth()},
        {"sleep": 2},
        {"title": "좌석 8번 점유", "method": "POST", "url": "/api/reservations", "headers": auth(),
         "json": {"concertId": 1, "seatId": 8}, "save": {"rid": "id"}},
        {"title": "결제 1회차", "method": "POST", "url": "/api/payments",
         "headers": dict(auth(), **{"Idempotency-Key": "pay-fan2-0001"}), "json": {"reservationId": "{rid}"}},
        {"title": "같은 키로 다시 (네트워크 재시도) → 같은 응답", "method": "POST", "url": "/api/payments",
         "headers": dict(auth(), **{"Idempotency-Key": "pay-fan2-0001"}), "json": {"reservationId": "{rid}"}},
    ],
    "seat_conflict": login("fan3@test.com", "a") + login("fan4@test.com", "b") + [
        {"title": "두 사람 대기열 진입", "method": "POST", "url": "/api/concerts/1/queue", "headers": auth("a")},
        {"method": "POST", "url": "/api/concerts/1/queue", "headers": auth("b")},
        {"sleep": 2},
        {"title": "fan3 이 좌석 9번 점유", "method": "POST", "url": "/api/reservations?strategy=REDIS_LOCK",
         "headers": auth("a"), "json": {"concertId": 1, "seatId": 9}},
        {"title": "fan4 가 같은 좌석 → 거절", "method": "POST", "url": "/api/reservations?strategy=REDIS_LOCK",
         "headers": auth("b"), "json": {"concertId": 1, "seatId": 9}},
    ],
    "coupon": login("fan5@test.com") + [
        {"title": "선착순 쿠폰 발급", "method": "POST", "url": "/api/coupons/1/issue", "headers": auth()},
        {"title": "같은 사람이 한 번 더 → 거절", "method": "POST", "url": "/api/coupons/1/issue", "headers": auth()},
    ],
    "refresh_reuse": login("fan6@test.com") + [
        {"title": "리프레시 → 새 토큰 쌍 (회전)", "method": "POST", "url": "/api/auth/refresh",
         "json": {"refreshToken": "{rt}"}},
        {"title": "이미 쓴 리프레시 토큰 재사용 → 탈취로 보고 거절", "method": "POST", "url": "/api/auth/refresh",
         "json": {"refreshToken": "{rt}"}},
    ],
    "notification": [
        {"title": "fan1 로그인", "method": "POST", "url": "/api/auth/login",
         "json": {"email": "fan1@test.com", "password": "password123"}, "save": {"t": "accessToken"}},
        {"title": "결제 완료 이벤트 → Outbox → Kafka → 알림 (비동기)", "method": "GET",
         "url": "/api/notifications/me", "headers": auth()},
    ],
    "ratelimit": [
        {"sleep": 3, "title": "토큰 버킷이 가득 찰 때까지 대기 (용량 20, 초당 10)"},
        {"title": "같은 IP 에서 순간 40번", "method": "GET", "url": "/api/concerts/1", "repeat": 40},
    ],
}
