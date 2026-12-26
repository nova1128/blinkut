import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';

const BASE = __ENV.BASE_URL || 'http://localhost';
const STOCK = Number(__ENV.STOCK || 500);
const reserved = new Counter('reserved_units');
http.setResponseCallback(http.expectedStatuses(200, 409, 429));

export const options = {
  summaryTrendStats: ['avg', 'p(95)', 'max'],
  scenarios: {
    spike: {
      executor: 'constant-arrival-rate',
      rate: Number(__ENV.RATE || 500),
      timeUnit: '1s',
      duration: '60s', // shorter than the reservation TTL, so stock is never re-sold
      preAllocatedVUs: 200,
      maxVUs: 1000,
    },
  },
  thresholds: { reserved_units: [`count<=${STOCK}`], http_req_failed: ['rate<0.01'] },
};

export function setup() {
  const res = http.post(`${BASE}/api/eval/setup`,
    JSON.stringify({ store_id: 'load', product_id: 'hot', stock: STOCK, users: 2000 }),
    { headers: { 'Content-Type': 'application/json' } });
  return { tokens: res.json('users').map((u) => u.token) };
}

export default function (data) {
  const token = data.tokens[(__VU * 7919 + __ITER) % data.tokens.length];
  const res = http.post(`${BASE}/api/cart/reserve`,
    JSON.stringify({ store_id: 'load', product_id: 'hot', qty: 1 }),
    { headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` } });
  if (res.status === 200) reserved.add(1);
  check(res, { 'no server error': (r) => r.status < 500 });
}

export function handleSummary(data) {
  const m = data.metrics;
  const sold = m.reserved_units ? m.reserved_units.values.count : 0;
  return {
    stdout: [
      `requests/s:    ${m.http_reqs.values.rate.toFixed(1)}`,
      `p95 ms:        ${m.http_req_duration.values['p(95)'].toFixed(1)}`,
      `error rate:    ${(m.http_req_failed.values.rate * 100).toFixed(2)}%`,
      `dropped:       ${m.dropped_iterations ? m.dropped_iterations.values.count : 0}`,
      `reserved:      ${sold} of ${STOCK}`,
      `oversell:      ${Math.max(0, sold - STOCK)}`,
    ].join('\n') + '\n',
  };
}
