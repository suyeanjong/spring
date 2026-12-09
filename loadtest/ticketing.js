// k6 부하 테스트: 예매 오픈 순간을 흉내 낸다.
//   k6 run -e STRATEGY=PESSIMISTIC loadtest/ticketing.js
//   (앱을 ticketing.queue.enforce=false, ticketing.rate-limit.enabled=false 로 띄워야 순수 좌석 경쟁만 측정됨)
//
// 시나리오: 가상 사용자 200명이 가입·로그인 후, 500석 중 앞쪽 50석에 몰려서 무작위로 점유를 시도한다.
// 기대: 성공(201)은 최대 50건, 나머지는 409. 5xx 는 0건이어야 한다.
// STRATEGY 를 바꿔 가며 Grafana "좌석 점유 p99 (전략별)" 패널을 비교해 본다.
import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';

const BASE = __ENV.BASE_URL || 'http://localhost:8080';
const STRATEGY = __ENV.STRATEGY || 'PESSIMISTIC';
const HOT_SEATS = 50;

const held = new Counter('seat_held');
const conflict = new Counter('seat_conflict');
const serverError = new Counter('server_error');

export const options = {
  scenarios: {
    rush: { executor: 'per-vu-iterations', vus: 200, iterations: 5, maxDuration: '2m' },
  },
  thresholds: {
    server_error: ['count==0'],
    'http_req_duration{name:hold}': ['p(95)<1000'],
  },
};

const json = { headers: { 'Content-Type': 'application/json' } };

export function setup() {
  return { runId: Date.now() };
}

export default function (data) {
  if (!globalThis.token) {
    const email = `vu${__VU}-${data.runId}@load.test`;
    http.post(`${BASE}/api/auth/signup`, JSON.stringify({ email, password: 'password123', name: `vu${__VU}` }), json);
    const res = http.post(`${BASE}/api/auth/login`, JSON.stringify({ email, password: 'password123' }), json);
    globalThis.token = res.json('accessToken');
  }

  const seatId = Math.floor(Math.random() * HOT_SEATS) + 101; // R 등급 앞쪽 50석
  const res = http.post(
    `${BASE}/api/reservations?strategy=${STRATEGY}`,
    JSON.stringify({ concertId: 1, seatId }),
    { headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${globalThis.token}` }, tags: { name: 'hold' } },
  );

  if (res.status === 201) held.add(1);
  else if (res.status === 409) conflict.add(1);
  else if (res.status >= 500) serverError.add(1);

  check(res, { 'no 5xx': (r) => r.status < 500 });
}
