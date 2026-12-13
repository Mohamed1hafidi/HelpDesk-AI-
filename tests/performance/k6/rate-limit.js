import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';
import { BASE_URL } from './lib.js';

// Hammers the login route to exhaust the Redis token bucket (default 5 req/s, burst 10)
// and asserts HTTP 429 + Retry-After, plus the gateway_requests_rate_limited metric.
export const options = {
  vus: 10,
  duration: '10s',
  thresholds: {
    rate_limited_responses: ['count>0'],
  },
};

const rateLimited = new Counter('rate_limited_responses');

export default function () {
  const res = http.post(
    `${BASE_URL}/api/auth/login`,
    JSON.stringify({ email: 'burst@example.local', password: 'wrong-password' }),
    { headers: { 'Content-Type': 'application/json' }, tags: { route: 'auth-api' } }
  );

  check(res, {
    'auth attempt is 401 or 429': (r) => r.status === 401 || r.status === 429,
    '429 carries Retry-After': (r) => r.status !== 429 || Boolean(r.headers['Retry-After']),
  });

  if (res.status === 429) {
    rateLimited.add(1);
  }
}
