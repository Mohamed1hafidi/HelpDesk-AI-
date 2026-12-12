import http from 'k6/http';
import { check } from 'k6';

export const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';

const EMAIL = __ENV.USER_EMAIL || 'k6.perf@helpdesk.local';
const PASSWORD = __ENV.USER_PASSWORD || 'K6-Performance-123!';
const FULL_NAME = __ENV.USER_FULL_NAME || 'k6 Performance User';

const JSON_HEADERS = { headers: { 'Content-Type': 'application/json' } };

export function obtainToken() {
  let login = http.post(
    `${BASE_URL}/api/auth/login`,
    JSON.stringify({ email: EMAIL, password: PASSWORD }),
    JSON_HEADERS
  );

  if (login.status === 401) {
    const register = http.post(
      `${BASE_URL}/api/auth/register`,
      JSON.stringify({ email: EMAIL, password: PASSWORD, fullName: FULL_NAME }),
      JSON_HEADERS
    );
    check(register, {
      'register succeeded or user already exists': (r) => [200, 201, 409].includes(r.status),
    });
    login = http.post(
      `${BASE_URL}/api/auth/login`,
      JSON.stringify({ email: EMAIL, password: PASSWORD }),
      JSON_HEADERS
    );
  }

  check(login, { 'login succeeded': (r) => r.status === 200 });
  const body = login.json() || {};
  return body.accessToken;
}

export function bearer(token) {
  return { headers: { Authorization: `Bearer ${token}` } };
}
