import http from 'k6/http';
import { check } from 'k6';
import { BASE_URL, bearer, obtainToken } from './lib.js';

// Demonstrates Redis Cache-Aside: the first read is a MISS (DB), subsequent reads are
// HITs served by Redis. Verify keys with:
//   docker exec omorgl-redis-1 redis-cli -a $REDIS_PASSWORD --scan --pattern 'helpdesk:cache:*'
export const options = {
  vus: 5,
  duration: '15s',
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<250'],
  },
};

export function setup() {
  return { token: obtainToken() };
}

export default function (data) {
  const res = http.get(`${BASE_URL}/api/categories?activeOnly=true`, bearer(data.token));
  check(res, { 'cached categories read 200': (r) => r.status === 200 });
}
