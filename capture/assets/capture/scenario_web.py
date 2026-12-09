"""예매 웹 화면(web/, nginx :5173) 캡처 — 화면의 어떤 동작이 어떤 API·코드를 부르는지 보이게 찍는다.
지금 누르는 곳은 demo-focus 테두리(주황)로 표시한다. 좌석 7~9 는 API 시나리오가 이미 쓴다."""
APP = {"ready": "http://localhost:5173/", "timeout": 300}
BASE = "http://localhost:5173"
VIEWPORT = (1440, 900)


def focus(sel):
    return ("eval", f"document.querySelectorAll('.demo-focus').forEach(e=>e.classList.remove('demo-focus'));"
                    f"document.querySelector('{sel}').classList.add('demo-focus')")


def login(email):
    return [("wait_for", "#seat-1"),
            ("fill", "#email", email), ("fill", "#password", "password123"),
            ("click", "#signup"), ("wait", 700), ("click", "#login"),
            ("wait_for", "#enter-queue:not([disabled])"), ("wait", 300)]


def enter_queue():
    return [("click", "#enter-queue"), ("wait_for", ".state.ACTIVE"), ("wait", 300)]


# 다른 사람(브라우저 밖)이 먼저 좌석을 잡는다 — 이 화면의 좌석표는 아직 그 사실을 모른다
OTHER_HOLDS = """async () => {
  const j = {'Content-Type': 'application/json'};
  const body = {email: 'other@test.com', password: 'password123', name: 'other'};
  await fetch('/api/auth/signup', {method: 'POST', headers: j, body: JSON.stringify(body)});
  const t = (await (await fetch('/api/auth/login', {method: 'POST', headers: j, body: JSON.stringify(body)})).json()).accessToken;
  const h = {...j, Authorization: 'Bearer ' + t};
  await fetch('/api/concerts/1/queue', {method: 'POST', headers: h});
  await new Promise(r => setTimeout(r, 2200));
  await fetch('/api/reservations?strategy=REDIS_LOCK', {method: 'POST', headers: h,
    body: JSON.stringify({concertId: 1, seatId: 21})});
}"""

def log_lines(n):
    """API 로그 최근 n줄 (맨 위가 최신)"""
    return ["#log li:nth-child(1)", f"#log li:nth-child({n})"] if n > 1 else "#log li:nth-child(1)"


SHOTS = {
    "web_home": {"url": "/", "steps": [("wait_for", "#seat-1"), ("wait", 800)]},
    "web_queue": {"url": "/", "parts": {"화면": "#card-queue", "API 로그": log_lines(1)}, "steps": login("web-q@test.com") + [
        focus("#enter-queue"), ("click", "#enter-queue"), ("wait", 150)]},
    "web_seat_conflict": {"url": "/", "parts": {"화면": ["#toast", "#seat-21", "#seat-1"], "API 로그": log_lines(1)}, "steps": login("web-s@test.com") + enter_queue() + [
        ("eval", OTHER_HOLDS), focus("#seat-21"), ("click", "#seat-21"), ("wait", 500),
        focus("#seat-21")]},   # 409 뒤 좌석표를 다시 그려 테두리가 사라지므로 한 번 더
    "web_seat_ok": {"url": "/", "parts": {"화면": ["#toast", "#seat-22", "#seat-1"], "API 로그": log_lines(1)}, "steps": login("web-s2@test.com") + enter_queue() + [
        focus("#seat-22"), ("click", "#seat-22"), ("wait", 600)]},
    "web_coupon": {"url": "/", "parts": {"화면": "#card-pay", "API 로그": log_lines(2)}, "steps": login("web-c@test.com") + enter_queue() + [
        ("click", "#seat-23"), ("wait", 600), ("click", "#issue-coupon"), ("wait", 600),
        focus("#issue-coupon"), ("click", "#issue-coupon"), ("wait", 500)]},
    "web_pay_retry": {"url": "/", "parts": {"화면": ["#pay", "#retry-pay", "#p-result"], "API 로그": log_lines(3)}, "steps": login("web-p@test.com") + enter_queue() + [
        ("click", "#seat-24"), ("wait", 600), ("click", "#pay"), ("wait_for", "#retry-pay:not([hidden])"),
        ("wait", 400), focus("#retry-pay"), ("click", "#retry-pay"), ("wait", 900)]},
    "web_notify": {"url": "/", "parts": {"화면": ["#p-result", "#card-noti"], "API 로그": log_lines(1)}, "steps": login("web-n@test.com") + enter_queue() + [
        ("click", "#seat-25"), ("wait", 600), ("click", "#pay"),
        ("wait_for", "#n-list li:not(.muted)"), focus("#card-noti"), ("wait", 500)]},
    "web_ratelimit": {"url": "/", "parts": {"화면": [".strategy", "#refresh-seats"], "API 로그": log_lines(6)}, "steps": [("wait_for", "#seat-1"), ("wait", 3000), focus("#refresh-seats"),
        ("eval", "() => { for (let i = 0; i < 30; i++) document.querySelector('#refresh-seats').click() }"),
        ("wait", 2500), ("eval", "document.querySelector('#card-log').classList.add('demo-focus')")]},
}

VIDEOS = {
    "web_flow": {"url": "/", "max_seconds": 45, "steps": [
        ("wait_for", "#seat-1"), ("wait", 900),
        ("type", "#email", "fan@test.com"), ("type", "#password", "password123"),
        ("click", "#signup"), ("wait", 900), ("click", "#login"), ("wait", 900),
        ("click", "#enter-queue"), ("wait_for", ".state.ACTIVE"), ("wait", 1200),
        ("hover", "#seat-45"), ("wait", 600), ("click", "#seat-45"), ("wait", 1500),
        ("click", "#issue-coupon"), ("wait", 1200),
        ("click", "#pay"), ("wait_for", "#p-result:not([hidden])"), ("wait", 1200),
        ("wait_for", "#n-list li:not(.muted)"), ("wait", 2500),
    ]},
}
API = {}
