import http from 'k6/http';
import { check, sleep } from 'k6';
import { BASE_URL, bearer, obtainToken } from './lib.js';

// Raise RATE_LIMIT_API_REPLENISH / RATE_LIMIT_API_BURST when running this test so
// the shared per-IP token bucket does not mask throughput measurements.
export const options = {
  stages: [
    { duration: '20s', target: 10 },
    { duration: '40s', target: 20 },
    { duration: '20s', target: 0 },
  ],
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<400'],
  },
};

export function setup() {
  return { token: obtainToken() };
}

export default function (data) {
  const params = bearer(data.token);

  const categories = http.get(`${BASE_URL}/api/categories?activeOnly=true`, params);
  check(categories, { 'categories responded 200': (r) => r.status === 200 });

  const tickets = http.get(`${BASE_URL}/api/tickets`, params);
  check(tickets, { 'tickets responded 200': (r) => r.status === 200 });

  sleep(1);
}
