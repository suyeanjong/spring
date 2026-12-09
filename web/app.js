// 예매 데모 화면 — 모든 동작은 실제 API 호출이다. 호출마다 아래 "API 로그"에 한 줄씩 남는다.
const CONCERT_ID = 1;
const $ = (s) => document.querySelector(s);
const state = { token: null, email: null, queue: null, seats: [], reservation: null,
                couponIssued: false, payKey: null, notiIds: new Set() };

function won(n) { return n.toLocaleString('ko-KR') + '원'; }

function log(method, url, status, detail) {
  const li = document.createElement('li');
  const t = new Date().toLocaleTimeString('ko-KR', { hour12: false });
  li.innerHTML = `<span class="t">${t}</span><span class="m">${method}</span><span>${url}</span>
    <span class="${status < 400 ? 'ok' : 'ng'}">${status}</span><span class="d">${detail || ''}</span>`;
  $('#log').prepend(li);
}

function toast(msg, ok) {
  const el = $('#toast');
  el.textContent = msg; el.className = 'toast' + (ok ? ' ok' : ''); el.hidden = false;
  clearTimeout(toast.t); toast.t = setTimeout(() => (el.hidden = true), 2600);
}

async function api(method, url, body, extra = {}, quiet = false) {
  const headers = { ...extra };
  if (body) headers['Content-Type'] = 'application/json';
  if (state.token) headers['Authorization'] = 'Bearer ' + state.token;
  const res = await fetch(url, { method, headers, body: body ? JSON.stringify(body) : undefined });
  let data = null;
  try { data = await res.json(); } catch (_) { /* 본문 없음 */ }
  const detail = res.ok ? '' : (data && (data.code || data.title)) || '';
  if (!quiet || !res.ok) log(method, url, res.status, detail);
  return { status: res.status, ok: res.ok, data };
}

// ---- 공연 정보 -------------------------------------------------------------
async function loadConcert() {
  const r = await api('GET', `/api/concerts/${CONCERT_ID}`);
  if (!r.ok) return;
  const c = r.data, d = new Date(c.startsAt);
  $('#c-title').textContent = c.title;
  $('#c-meta').textContent = `${c.venue} · ${d.toLocaleDateString('ko-KR')} ${d.toLocaleTimeString('ko-KR', { hour: '2-digit', minute: '2-digit' })}`;
}

// ---- 로그인 ---------------------------------------------------------------
$('#signup').onclick = async () => {
  const email = $('#email').value, password = $('#password').value;
  const r = await api('POST', '/api/auth/signup', { email, password, name: email.split('@')[0] });
  toast(r.ok ? '가입했습니다. 로그인하세요.' : (r.data && r.data.detail) || '가입 실패', r.ok);
};
$('#login').onclick = async () => {
  const email = $('#email').value, password = $('#password').value;
  const r = await api('POST', '/api/auth/login', { email, password });
  if (!r.ok) return toast((r.data && r.data.detail) || '로그인 실패');
  state.token = r.data.accessToken; state.email = email;
  $('#who').textContent = email + ' 님';
  $('#login-done').textContent = email + ' 로 로그인됨';
  $('#card-login').classList.add('done');
  $('#enter-queue').disabled = false;
  toast('로그인했습니다', true);
  pollNotifications();
};

// ---- 대기열 ---------------------------------------------------------------
function renderQueue(q) {
  state.queue = q;
  $('#q-pos').textContent = q.state === 'ACTIVE' ? '입장' : q.position;
  $('#q-state').textContent = q.state;
  $('#q-state').className = 'state ' + q.state;
  $('#q-eta').textContent = q.state === 'WAITING' ? `예상 ${q.etaSeconds}초` : (q.state === 'ACTIVE' ? '좌석을 고를 수 있어요' : '');
}
$('#enter-queue').onclick = async () => {
  const r = await api('POST', `/api/concerts/${CONCERT_ID}/queue`);
  if (!r.ok) return toast((r.data && r.data.detail) || '대기열 진입 실패');
  renderQueue(r.data);
  $('#enter-queue').disabled = true;
  pollQueue();
};
async function pollQueue() {
  if (!state.queue || state.queue.state === 'ACTIVE') return;
  await new Promise((ok) => setTimeout(ok, 1000));
  const r = await api('GET', `/api/concerts/${CONCERT_ID}/queue/me`);
  if (r.ok) renderQueue(r.data);
  pollQueue();
}

// ---- 좌석표 ---------------------------------------------------------------
async function loadSeats() {
  const r = await api('GET', `/api/concerts/${CONCERT_ID}/seats`);
  if (!r.ok) return;
  state.seats = r.data.sort((a, b) => a.id - b.id);
  renderSeats();
}
function renderSeats() {
  const box = $('#seats'); box.innerHTML = '';
  for (const s of state.seats) {
    const b = document.createElement('button');
    const mine = state.reservation && state.reservation.seatId === s.id;
    b.className = 'seat ' + (mine ? 'mine' : s.status === 'AVAILABLE' ? s.grade : s.status);
    b.id = 'seat-' + s.id;
    b.title = `${s.seatNo} · ${s.grade} · ${won(s.price)}`;
    b.onclick = () => holdSeat(s);
    box.appendChild(b);
  }
}
async function holdSeat(seat) {
  if (!state.token) return toast('먼저 로그인하세요');
  if (state.reservation) return toast('이미 점유한 좌석이 있어요');
  const strategy = $('#strategy').value;
  const r = await api('POST', `/api/reservations?strategy=${strategy}`, { concertId: CONCERT_ID, seatId: seat.id });
  if (!r.ok) {
    toast((r.data && r.data.detail) || `실패 (${r.status})`);
    if (r.status === 409) { seat.status = 'HELD'; renderSeats(); }
    return;
  }
  state.reservation = { ...r.data, seat };
  state.payKey = null;
  seat.status = 'HELD';
  renderSeats(); renderReservation();
  toast(`${seat.seatNo} 좌석을 잡았습니다`, true);
}
$('#refresh-seats').onclick = loadSeats;

// ---- 예약 · 쿠폰 · 결제 -----------------------------------------------------
function renderReservation() {
  const r = state.reservation;
  $('#r-empty').hidden = !!r; $('#r-box').hidden = !r;
  if (!r) return;
  $('#r-seat').textContent = `${r.seat.seatNo} (${r.seat.grade})`;
  $('#r-amount').textContent = won(r.amount);
}
setInterval(() => {
  const r = state.reservation;
  if (!r || r.status !== 'PENDING') return;
  const left = Math.max(0, Math.round((new Date(r.expiresAt) - Date.now()) / 1000));
  $('#r-timer').textContent = `${Math.floor(left / 60)}:${String(left % 60).padStart(2, '0')}`;
}, 500);

$('#issue-coupon').onclick = async () => {
  const r = await api('POST', '/api/coupons/1/issue');
  if (!r.ok) return toast((r.data && r.data.detail) || '쿠폰 발급 실패');
  state.couponIssued = true;
  $('#r-coupon').textContent = '1만원 할인 쿠폰';
  toast('쿠폰을 받았습니다', true);
};

async function pay() {
  const r0 = state.reservation;
  // 같은 예약에는 같은 멱등 키 — 응답을 못 받아 다시 눌러도 결제는 한 번만 된다
  state.payKey = state.payKey || crypto.randomUUID();
  const body = { reservationId: r0.id, couponId: state.couponIssued ? 1 : null };
  const r = await api('POST', '/api/payments', body, { 'Idempotency-Key': state.payKey });
  if (!r.ok) return toast((r.data && r.data.detail) || `결제 실패 (${r.status})`);
  r0.status = 'CONFIRMED';
  $('#r-timer').textContent = '확정';
  $('#pay').disabled = true; $('#retry-pay').hidden = false;
  const p = r.data, el = $('#p-result');
  el.hidden = false;
  el.textContent = `결제 완료 · 결제번호 ${p.paymentId}\n주문번호 ${p.orderNo}\n${won(p.amount)} (할인 ${won(p.discount)})`;
  toast('결제가 완료됐습니다', true);
}
$('#pay').onclick = pay;
$('#retry-pay').onclick = pay;

// ---- 알림 (결제 확정 → outbox → Kafka → 알림) ----------------------------------
async function pollNotifications() {
  if (!state.token) return;
  const r = await api('GET', '/api/notifications/me', null, {}, true);
  if (r.ok) {
    const fresh = r.data.filter((n) => !state.notiIds.has(n.id));
    if (fresh.length) {
      fresh.forEach((n) => { state.notiIds.add(n.id); log('GET', '/api/notifications/me', 200, '새 알림 ' + n.id); });
      const ul = $('#n-list'); ul.innerHTML = '';
      r.data.forEach((n) => { const li = document.createElement('li'); li.textContent = n.message; ul.appendChild(li); });
      $('#n-count').textContent = r.data.length;
    }
  }
  setTimeout(pollNotifications, 2000);
}

loadConcert();
loadSeats();
