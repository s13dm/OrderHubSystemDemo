// 주문 생성(POST /api/orders) 동시 요청 — 낙관적 락(@Version) 충돌률 측정 k6 스크립트
//
// 목적: study/study_20260927.md §4에서 "충돌 빈도를 측정하기 전에는 자동 재시도/비관적 락으로
//   넘어가지 않는다"고 결정해뒀다. 이 스크립트는 그 측정을 실제로 수행한다 — 같은 상품(Product) 1개에
//   여러 요청이 동시에 재고를 차감하도록 몰아넣고, 몇 %가 ObjectOptimisticLockingFailureException
//   (409 CONCURRENT_MODIFICATION)으로 실패하는지 센다.
//
// register_load_test.js(회원가입 부하 테스트)와 다른 점:
//   - 회원가입은 "서로 다른 유저가 서로 다른 행(row)에 쓰는" 시나리오라 유니크한 데이터가 핵심이었다.
//   - 이번엔 정반대로 "여러 요청이 같은 행(같은 Product)에 동시에 쓰는" 상황을 일부러 만들어야 한다.
//     그래서 모든 가상 유저(VU)가 setup()에서 미리 만들어 둔 같은 세션(로그인 1번)과
//     같은 productId를 공유한다 — 유저가 여러 명일 필요가 없다(충돌은 DB 행 단위로 일어나지,
//     "누가 요청했는지"와는 무관하다).
//
// 실행 전 준비:
//   1. brew install k6 (이미 설치되어 있다면 생략)
//   2. 로컬에서 앱 기동 (MySQL 켜져 있어야 함): ./gradlew bootRun
//
// 실행:
//   k6 run --env SMOKE=1 loadtest/order_concurrency_test.js   (VU 5 / 10건만 - 스크립트 자체 검증용)
//   k6 run loadtest/order_concurrency_test.js                  (본 실행 - VU 100 / 500건)
//
// 결과 해석:
//   - "성공"과 "낙관적 락 충돌"의 합이 전체여야 정상 (재고는 충분히 크게 잡아뒀으므로 "재고 부족"은 0건이 기대값)
//   - 충돌률이 낮으면(예: 한 자릿수 %) 현재의 "안내 메시지" 방식으로 충분 — 자동 재시도/비관적 락은 과설계
//   - 충돌률이 높으면(예: 수십 % 이상) 사용자가 "다시 시도"를 반복해야 하는 빈도가 높다는 뜻이므로
//     자동 재시도 또는 비관적 락 전환을 검토할 근거가 된다
//   (참고: study/study_20260927.md §4, process/process_order-conflict-load-test.md)

import http from 'k6/http';
import { check } from 'k6';
import { Counter, Trend } from 'k6/metrics';

const BASE_URL = 'http://localhost:8082';
const IS_SMOKE = __ENV.SMOKE === '1';

// 결과를 원인별로 분리해서 센다 - "몇 건 실패"보다 "왜 실패"가 중요한 건 register_load_test.js와 같은 원칙
const succeeded = new Counter('order_succeeded');                // 201 - 정상 생성
const lockConflict = new Counter('order_optimistic_lock_conflict'); // 409 CONCURRENT_MODIFICATION - 이번 측정의 핵심 지표
const insufficientStock = new Counter('order_insufficient_stock');  // 409 INVALID_STATE - 재고를 충분히 크게 잡았다면 0건이어야 정상
const otherFailed = new Counter('order_other_failed');              // 그 외(예상 못 한 실패) - 0건이어야 정상
const orderDuration = new Trend('order_post_duration');

export const options = {
  scenarios: {
    order_burst: {
      executor: 'shared-iterations',
      // 회원가입 테스트(VU 300 / 20,000건)보다 훨씬 작게 잡은 이유:
      //   거긴 "처리량 한계"를 보려 했고, 여긴 "같은 행에 대한 쓰기 충돌 비율"만 보면 된다.
      //   VU/건수를 키워도 충돌률(%)이라는 지표 자체는 아주 크게 달라지지 않고,
      //   오히려 로그가 너무 많아져 결과를 읽기만 어려워진다.
      vus: IS_SMOKE ? 5 : 100,
      iterations: IS_SMOKE ? 10 : 500,
      maxDuration: '2m',
    },
  },
};

/**
 * setup(): k6가 본 실행(VU들의 반복) 전에 "딱 한 번만" 실행해 주는 특수 함수.
 *   여기서 만든 리턴값은 default function의 매개변수로 모든 VU에 공유된다 (읽기 전용으로 복사됨).
 *
 * 하는 일:
 *   1. 비로그인 GET으로 초기 CSRF 쿠키 확보 (회원가입 스크립트는 폼 HTML에서 정규식으로 꺼냈지만,
 *      API는 쿠키로 직접 내려주므로 res.cookies로 바로 읽으면 된다 - 더 간단함)
 *   2. ADMIN으로 로그인 (세션 고정 방어로 로그인 시 JSESSIONID/CSRF가 재발급되므로, 로그인 "이후" 쿠키를 써야 함)
 *   3. 이 테스트 전용 상품을 재고를 아주 크게(기본 100,000개) 잡아 새로 생성
 *      → 기존 시드 상품(재고 50~80개)을 쓰면 "재고 부족"과 "낙관적 락 충돌"이 섞여서
 *        순수한 충돌률을 보기 어려워진다. 전용 상품을 써서 두 원인을 분리한다.
 */
export function setup() {
  const pre = http.get(`${BASE_URL}/api/auth/me`);
  const preCsrf = pre.cookies['XSRF-TOKEN'][0].value;

  const loginRes = http.post(
    `${BASE_URL}/api/auth/login`,
    JSON.stringify({ username: 'admin', password: 'admin123' }),
    {
      headers: { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': preCsrf },
      cookies: { 'XSRF-TOKEN': preCsrf },
    }
  );
  check(loginRes, { '로그인 성공(200)': (r) => r.status === 200 });

  // 로그인 성공 시 세션 고정 방어로 JSESSIONID/XSRF-TOKEN이 "새 값"으로 재발급된다
  // (config/ApiSecurityConfig.apiSessionAuthenticationStrategy, study/study_20260927_3.md "세션 고정 공격")
  // → 로그인 전 쿠키가 아니라 반드시 이 응답에 실린 쿠키를 이후 요청에 써야 한다.
  const jsessionid = loginRes.cookies['JSESSIONID'][0].value;
  const csrfToken = loginRes.cookies['XSRF-TOKEN'][0].value;
  // k6의 자동 쿠키 저장소(cookie jar) 대신 Cookie 헤더를 직접 조립해 모든 VU가 "같은 로그인 세션"을
  // 공유하게 만든다 - 이 테스트에선 "누가 요청했는지"가 아니라 "같은 상품에 몇 명이 동시에 썼는지"만 중요하다.
  const cookieHeader = `JSESSIONID=${jsessionid}; XSRF-TOKEN=${csrfToken}`;

  const stock = IS_SMOKE ? 1000 : 100000;
  const productRes = http.post(
    `${BASE_URL}/api/products`,
    JSON.stringify({ name: `k6 동시성 테스트 상품 ${Date.now()}`, price: 1000, stockQuantity: stock }),
    { headers: { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': csrfToken, Cookie: cookieHeader } }
  );
  check(productRes, { '테스트 상품 생성 성공(201)': (r) => r.status === 201 });

  return { cookieHeader, csrfToken, productId: productRes.json('id') };
}

// default function: VU마다 반복 실행 - setup()의 리턴값을 매개변수(data)로 그대로 받는다
export default function (data) {
  const res = http.post(
    `${BASE_URL}/api/orders`,
    JSON.stringify({ productId: data.productId, quantity: 1 }),
    {
      headers: { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': data.csrfToken, Cookie: data.cookieHeader },
    }
  );
  orderDuration.add(res.timings.duration);

  if (res.status === 201) {
    succeeded.add(1);
  } else if (res.status === 409 && res.json('code') === 'CONCURRENT_MODIFICATION') {
    lockConflict.add(1);
  } else if (res.status === 409 && res.json('code') === 'INVALID_STATE') {
    insufficientStock.add(1);
  } else {
    otherFailed.add(1);
    console.error(`예상 못 한 응답: status=${res.status} body=${res.body}`);
  }

  // 이 테스트에서 "실패"로 간주하는 건 409(락 충돌/재고부족)가 아니라 그 외의 것뿐이다
  // - 낙관적 락 충돌은 "측정하려는 현상 그 자체"이지 스크립트의 실패가 아니다
  check(res, { '201(성공) 또는 409(락 충돌/재고부족 - 예상된 결과)': (r) => r.status === 201 || r.status === 409 });
}

/**
 * handleSummary(): 전체 종료 후 1회 호출 - 원인별 건수와 충돌률(%)을 콘솔에 요약 출력한다
 */
export function handleSummary(data) {
  const succ = data.metrics.order_succeeded ? data.metrics.order_succeeded.values.count : 0;
  const conflict = data.metrics.order_optimistic_lock_conflict
    ? data.metrics.order_optimistic_lock_conflict.values.count
    : 0;
  const stockFail = data.metrics.order_insufficient_stock ? data.metrics.order_insufficient_stock.values.count : 0;
  const other = data.metrics.order_other_failed ? data.metrics.order_other_failed.values.count : 0;
  const total = succ + conflict + stockFail + other;
  const conflictRate = total > 0 ? ((conflict / total) * 100).toFixed(2) : '0.00';

  console.log(`\n=== 주문 동시성(낙관적 락 충돌) 측정 요약 ===`);
  console.log(`총 시도: ${total}건`);
  console.log(`성공: ${succ}건`);
  console.log(`낙관적 락 충돌: ${conflict}건 (${conflictRate}%)  ← 핵심 지표`);
  console.log(`재고 부족(예상 밖이면 재고 설정값 확인): ${stockFail}건`);
  console.log(`기타 예상 못 한 실패: ${other}건`);

  return { stdout: '' };
}
