// 회원가입(POST /auth/register) 20,000건 부하 테스트 - k6 스크립트
//
// 실행 전 준비:
//   1. brew install k6
//   2. 로컬에서 앱 기동 (MySQL 켜져 있어야 함): ./gradlew bootRun
//   3. (터미널 새 탭) ulimit -n 65536   ← 대량 동시 연결 시 파일디스크립터 부족 방지
//
// 실행:
//   k6 run loadtest/register_load_test.js
//
// 먼저 소규모로 검증 후 본 실행 권장:
//   k6 run --env SMOKE=1 loadtest/register_load_test.js   (VU 5 / 20건만)

import http from 'k6/http';
import { check } from 'k6';
import { Counter, Trend } from 'k6/metrics';

const BASE_URL = 'http://localhost:8082';
const IS_SMOKE = __ENV.SMOKE === '1';

// 커스텀 메트릭 - 실패 사유별로 집계해서 어디서 막히는지 구분
const csrfMissing = new Counter('register_csrf_missing');
const registerFailed = new Counter('register_failed');
const registerSucceeded = new Counter('register_succeeded');
const registerDuration = new Trend('register_post_duration');

export const options = {
  scenarios: {
    signup_burst: {
      executor: 'shared-iterations',
      vus: IS_SMOKE ? 5 : 300,          // 동시에 실행되는 가상 유저(=동시성 정도)
      iterations: IS_SMOKE ? 20 : 20000, // 총 시도 횟수
      maxDuration: '15m',
    },
  },
  // 임계치를 넘으면 k6가 실패로 표시 - 리포트에서 한눈에 병목 여부 확인 가능
  thresholds: {
    'register_post_duration': ['p(95)<3000'], // POST 95%가 3초 안에 끝나야 함(기준은 상황에 맞게 조정)
    'register_failed': ['count<1000'],        // 실패 1000건 넘으면 임계치 위반으로 표시
  },
};

export default function () {
  // 1) CSRF 토큰 + 세션 쿠키 획득 (같은 VU 안에서는 쿠키가 자동 유지됨)
  const getRes = http.get(`${BASE_URL}/auth/register`);
  const csrfMatch = getRes.body ? getRes.body.match(/name="_csrf"\s+value="([^"]+)"/) : null;

  if (!csrfMatch) {
    csrfMissing.add(1);
    return; // 토큰을 못 얻으면 이번 시도는 여기서 중단 (폼 페이지 응답 자체가 실패했다는 뜻)
  }
  const csrfToken = csrfMatch[1];

  // 2) 유니크한 가입 데이터 생성 (username/email에 unique 제약이 있어 반드시 겹치면 안 됨)
  const uid = `${__VU}_${__ITER}_${Date.now()}`;
  const payload = {
    username: `loadtest_${uid}`,
    password: 'test1234',
    confirmPassword: 'test1234',
    email: `loadtest_${uid}@example.com`,
    _csrf: csrfToken,
  };

  // 3) 실제 회원가입 POST
  const postRes = http.post(`${BASE_URL}/auth/register`, payload, {
    redirects: 0, // 성공 시 302 리다이렉트를 자동으로 따라가지 않고 상태코드 그대로 확인
  });
  registerDuration.add(postRes.timings.duration);

  // 성공 조건: PRG 패턴이라 성공 시 302(redirect:/auth/login)가 응답으로 옴
  const ok = check(postRes, {
    '가입 성공(302 리다이렉트)': (r) => r.status === 302,
  });

  if (ok) {
    registerSucceeded.add(1);
  } else {
    registerFailed.add(1);
  }
}

// 실행 종료 시 요약 출력 (기본 k6 요약 외에 우리 커스텀 메트릭 강조)
export function handleSummary(data) {
  const succ = data.metrics.register_succeeded ? data.metrics.register_succeeded.values.count : 0;
  const fail = data.metrics.register_failed ? data.metrics.register_failed.values.count : 0;
  const csrfMiss = data.metrics.register_csrf_missing ? data.metrics.register_csrf_missing.values.count : 0;
  const totalMs = data.state.testRunDurationMs;

  console.log(`\n=== 회원가입 부하 테스트 요약 ===`);
  console.log(`총 소요 시간: ${(totalMs / 1000).toFixed(2)}초`);
  console.log(`성공: ${succ}건 / 실패: ${fail}건 / CSRF 토큰 획득 실패: ${csrfMiss}건`);

  return {
    stdout: JSON.stringify(data, null, 2).slice(0, 0), // 기본 stdout 리포트는 k6가 알아서 출력하므로 여기선 생략
  };
}
