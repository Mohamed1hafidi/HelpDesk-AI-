import http from 'k6/http';
import { check, sleep } from 'k6';
import { BASE_URL } from './lib.js';

export const options = {
  vus: 1,
  iterations: 1,
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<500'],
  },
};

export default function () {
  const health = http.get(`${BASE_URL}/nginx-health`);
  check(health, {
    'nginx health is 200': (r) => r.status === 200,
    'nginx health body is OK': (r) => (r.body || '').includes('OK'),
  });

  const home = http.get(`${BASE_URL}/`);
  check(home, { 'frontend home responds 200': (r) => r.status === 200 });

  sleep(1);
}
