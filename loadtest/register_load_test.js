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
//
// ─────────────────────────────────────────────────────────────────────
// 📘 이 파일의 문법 포인트 (아래 코드에 번호로 표시된 부분과 대응)
//
// [1] ES 모듈 import   : k6는 Node.js가 아니라 자체 JS 런타임(goja 기반)이지만
//                        문법은 표준 ES 모듈(import/export)을 그대로 사용함
// [2] k6 전역 변수      : __ENV, __VU, __ITER 처럼 앞뒤에 밑줄(_)이 붙은 식별자는
//                        k6가 실행 시점에 자동으로 주입해주는 "런타임 전역값"
// [3] export const options : k6가 스크립트를 실행하기 전에 미리 읽어가는 설정 객체.
//                        일반 JS라면 그냥 값이지만, k6 런타임이 이 이름(options)을
//                        약속된 이름으로 찾아서 읽어감 (관례가 아니라 k6의 규약)
// [4] export default function : 이 함수 본문이 "가상 유저(VU) 한 명이 반복 실행하는 코드"가 됨.
//                        일반 함수 정의가 아니라, k6가 실행 루프마다 이 함수를 호출해줌
// [5] 템플릿 리터럴(`...`) : 문자열 안에 ${표현식}으로 변수를 끼워넣는 ES6 문법
// [6] 정규식 리터럴(/.../) : 슬래시로 감싸는 JS 정규식 문법, .match()로 텍스트에서 패턴 추출
// [7] 삼항 연산자(? :)   : if/else를 한 줄로 축약하는 문법
// [8] 화살표 함수((r)=>...) : function(r){ return ... } 를 축약한 ES6 문법
// [9] handleSummary     : k6가 테스트 "종료 시점"에 자동으로 호출해주는 특수 콜백 함수
//                        (역시 함수 이름을 k6가 규약으로 인식함 - 직접 호출하는 코드는 없음)
// ─────────────────────────────────────────────────────────────────────

// [1] import 모듈명 from '경로'
//   - k6가 내장 제공하는 모듈: 'k6/http'(HTTP 요청), 'k6'(check 등 핵심 함수), 'k6/metrics'(커스텀 지표)
//   - default import(http)와 named import({ check })의 차이:
//     http 모듈은 "기본으로 내보내는 것 하나"를 통째로 http라는 이름으로 받는 것(default export)
//     { check }, { Counter, Trend }는 모듈이 여러 개 내보낸 것 중 "이름이 정확히 일치하는 것만" 콕 집어 가져오는 것(named export)
import http from 'k6/http';
import { check } from 'k6';
import { Counter, Trend } from 'k6/metrics';

// 상수 선언 - const는 재할당 불가능한 변수 선언 (let은 재할당 가능, var는 레거시라 안 씀)
const BASE_URL = 'http://localhost:8082';

// [2] __ENV : k6가 실행 시점에 주입하는 전역 객체. `k6 run --env SMOKE=1 ...`처럼
//   커맨드라인에서 넘긴 --env KEY=VALUE 값이 __ENV.KEY로 여기 들어옴 (값은 항상 문자열)
// === (엄격한 동일 비교) : 타입까지 같아야 true. '1' === 1 은 false지만, 여기선 둘 다 문자열이라 안전
const IS_SMOKE = __ENV.SMOKE === '1';

// 커스텀 메트릭 - 실패 사유별로 집계해서 어디서 막히는지 구분
//   new Counter('이름') : k6가 기본 제공하는 지표 종류. 클래스 인스턴스를 만드는 자바스크립트 문법(new 키워드)
//   Counter  : 누적 합산만 하는 지표 (몇 건 발생했는지 세는 용도)
//   Trend    : 여러 값을 모아서 평균/중앙값/백분위수(p90, p95 등)까지 자동 계산해주는 지표
const csrfMissing = new Counter('register_csrf_missing');
const registerFailed = new Counter('register_failed');
const registerSucceeded = new Counter('register_succeeded');
const registerDuration = new Trend('register_post_duration');

// [3] export const options = {...}
//   일반적인 JS라면 그냥 로컬 상수지만, k6는 스크립트를 실행하기 전에
//   "options라는 이름으로 export된 값이 있는지" 미리 훑어서 실행 설정으로 그대로 사용함
//   (즉, 우리가 options를 어디서 호출하는 코드가 없어도 k6가 알아서 읽어감 - "관례에 의한 연결")
export const options = {
  // scenarios : "시나리오 이름 -> 실행 방식" 형태의 객체(맵). 여기선 signup_burst 시나리오 하나만 정의
  scenarios: {
    signup_burst: {
      // executor : k6가 제공하는 여러 실행 전략 중 하나를 선택하는 옵션(문자열)
      //   'shared-iterations' : 지정한 vus(동시 실행 수)가 전체 iterations(총 횟수)를 나눠서 소진할 때까지 반복
      //   (다른 옵션 예: 'constant-vus'는 정해진 시간 동안 고정 VU 수를 유지, 'ramping-vus'는 VU 수를 점진적으로 증감)
      executor: 'shared-iterations',

      // [7] 삼항 연산자: 조건 ? 참일때값 : 거짓일때값
      //   IS_SMOKE가 true면 5, false면 300 - if/else 없이 한 줄로 값을 결정
      vus: IS_SMOKE ? 5 : 300,          // 동시에 실행되는 가상 유저(=동시성 정도)
      iterations: IS_SMOKE ? 20 : 20000, // 총 시도 횟수

      maxDuration: '15m', // 문자열로 표현하는 시간 단위 (k6가 자체 파싱: '15m' = 15분). 이 시간 넘으면 강제 종료
    },
  },

  // thresholds : "이 지표는 이 조건을 반드시 만족해야 한다"는 합/불 판정 기준
  //   객체의 키는 지표 이름(문자열), 값은 조건식들의 배열(문자열)
  //   임계치를 넘으면 k6가 실패로 표시 - 리포트에서 한눈에 병목 여부 확인 가능
  thresholds: {
    'register_post_duration': ['p(95)<3000'], // POST 95%가 3초 안에 끝나야 함(기준은 상황에 맞게 조정)
    'register_failed': ['count<1000'],        // 실패 1000건 넘으면 임계치 위반으로 표시
  },
};

// [4] export default function () {...}
//   이름 없는 함수(익명 함수)를 default export로 내보냄.
//   k6는 이 함수를 "VU 한 명이 한 번 반복(iteration)할 때 실행할 코드"로 인식하고,
//   options에서 정한 vus/iterations 설정에 맞춰 이 함수를 병렬로 여러 번 반복 호출함
//   (우리가 직접 이 함수를 호출하는 코드는 어디에도 없음 - k6 런타임이 대신 호출해줌)
export default function () {
  // 1) CSRF 토큰 + 세션 쿠키 획득 (같은 VU 안에서는 쿠키가 자동 유지됨)

  // [5] 템플릿 리터럴: 백틱(`)으로 문자열을 감싸고, 그 안에 ${표현식}을 쓰면 값이 문자열로 치환됨
  //   'http://localhost:8082' + '/auth/register' 를 문자열 덧셈으로 쓰는 것보다 가독성이 좋음
  // http.get(url) : k6가 제공하는 함수 - 실제 HTTP GET 요청을 보내고 응답 객체를 반환 (동기처럼 보이지만 k6 내부적으로 처리)
  const getRes = http.get(`${BASE_URL}/auth/register`);

  // [6] 정규식으로 응답 HTML 안에서 _csrf 히든 인풋의 value 값만 뽑아냄
  //   /.../ 로 감싸는 게 정규식 리터럴 문법. 그룹 ( ) 안에 매치된 부분만 나중에 꺼낼 수 있음
  //   \s+ : 공백 문자(스페이스, 탭 등) 1개 이상
  //   [^"]+ : 큰따옴표(")가 아닌 문자가 1개 이상 (= 큰따옴표 직전까지의 값)
  //   .match(정규식) : 문자열에 그 정규식이 매치되면 매치 정보 배열을, 안 되면 null을 반환
  //   getRes.body ? A : null  → 삼항 연산자로 "body가 존재할 때만 match 시도"(body가 비어있으면 바로 null)
  const csrfMatch = getRes.body ? getRes.body.match(/name="_csrf"\s+value="([^"]+)"/) : null;

  // !csrfMatch : 논리 부정 연산자(!). csrfMatch가 null/undefined 등 falsy 값이면 true가 됨
  if (!csrfMatch) {
    csrfMissing.add(1); // Counter.add(숫자) : 지표에 값을 누적. 여기선 실패 1건을 카운트
    return; // 토큰을 못 얻으면 이번 시도는 여기서 중단 (폼 페이지 응답 자체가 실패했다는 뜻)
    // return만 쓰고 값이 없으면 "이 함수 실행을 여기서 끝낸다"는 뜻 (반환값 없음 = undefined)
  }
  // csrfMatch[1] : 정규식 매치 결과 배열에서 인덱스 1 = 첫 번째 그룹 ( ) 안에 매치된 값
  //   (인덱스 0은 항상 "정규식 전체와 매치된 문자열 전체")
  const csrfToken = csrfMatch[1];

  // 2) 유니크한 가입 데이터 생성 (username/email에 unique 제약이 있어 반드시 겹치면 안 됨)

  // [2] __VU, __ITER : k6가 실행마다 자동으로 주입하는 전역값
  //   __VU   : 현재 이 코드를 실행 중인 가상 유저의 번호 (1, 2, 3, ...)
  //   __ITER : 그 가상 유저 기준으로 몇 번째 반복(iteration)인지 (0부터 시작)
  //   Date.now() : 1970-01-01부터 지금까지의 밀리초(ms) - JS 표준 내장 함수
  //   이 셋을 조합하면 "같은 VU가 같은 반복 번호라도 시각이 다르면 절대 겹치지 않는" 값이 만들어짐
  const uid = `${__VU}_${__ITER}_${Date.now()}`;

  // 객체 리터럴 { key: value, ... } - HTTP 폼 데이터로 보낼 필드들을 하나의 객체로 구성
  //   k6의 http.post()는 payload가 일반 객체(Object)면 자동으로
  //   application/x-www-form-urlencoded 형식으로 인코딩해서 보내줌 (직접 인코딩할 필요 없음)
  const payload = {
    username: `loadtest_${uid}`,
    password: 'test1234',
    confirmPassword: 'test1234',
    email: `loadtest_${uid}@example.com`,
    _csrf: csrfToken, // Spring Security가 요구하는 CSRF 토큰도 폼 필드 중 하나로 그냥 같이 넣어서 전송
  };

  // 3) 실제 회원가입 POST
  //   http.post(url, body, params) : 세 번째 인자는 요청 옵션 객체
  //   redirects: 0 → k6가 302 응답을 받아도 자동으로 그 리다이렉트 URL을 따라가지 않고,
  //              302라는 상태코드 자체를 그대로 postRes에 담아줌 (성공 판정을 302 여부로 하기 위함)
  const postRes = http.post(`${BASE_URL}/auth/register`, payload, {
    redirects: 0,
  });

  // postRes.timings.duration : k6가 이 요청 하나에 걸린 시간(ms)을 자동으로 계산해서 넣어준 값
  //   Trend.add(숫자) : 이 값을 지표에 추가 - 나중에 p95 등 백분위수 계산에 쓰임
  registerDuration.add(postRes.timings.duration);

  // 성공 조건: PRG 패턴이라 성공 시 302(redirect:/auth/login)가 응답으로 옴
  //   check(대상, { '설명': 검증함수 }) : k6가 제공하는 검증 함수
  //     - 두 번째 인자는 객체이고, 키는 리포트에 표시될 "설명 문자열", 값은 [8]화살표 함수(검증 로직)
  //     - 여러 검증을 한 번에 넣을 수도 있음: { '설명1': fn1, '설명2': fn2 }
  //     - 반환값 ok는 boolean - 모든 검증이 통과하면 true
  // [8] 화살표 함수: (r) => r.status === 302
  //     function(r) { return r.status === 302; } 를 축약한 것. 인자 하나면 괄호도 생략 가능(r => ...)하지만
  //     여기선 명시적으로 괄호를 남겨서 가독성을 높임
  const ok = check(postRes, {
    '가입 성공(302 리다이렉트)': (r) => r.status === 302,
  });

  if (ok) {
    registerSucceeded.add(1);
  } else {
    registerFailed.add(1);
  }
}

// [9] handleSummary(data)
//   k6가 "테스트 전체가 끝난 시점"에 정확히 한 번, 자동으로 호출해주는 특수 함수(라이프사이클 훅).
//   export default function(위쪽)이 "매 반복마다" 불리는 것과 대조적으로,
//   이건 "모든 반복이 끝난 뒤 결과 집계 데이터(data)를 넘겨받아 최종 출력을 커스터마이징"할 때 씀
//   (역시 우리가 직접 호출하지 않고, k6가 이 이름을 보고 알아서 실행해줌)
export function handleSummary(data) {
  // data.metrics.지표이름 : k6가 테스트 종료 시점에 모든 지표를 이 객체 안에 모아서 넘겨줌
  //   삼항 연산자로 "그 지표가 한 번이라도 기록됐으면 값을, 아니면 0을" 안전하게 꺼냄
  //   (한 번도 실패가 없었다면 register_failed 자체가 존재하지 않을 수 있어서 방어적으로 체크)
  const succ = data.metrics.register_succeeded ? data.metrics.register_succeeded.values.count : 0;
  const fail = data.metrics.register_failed ? data.metrics.register_failed.values.count : 0;
  const csrfMiss = data.metrics.register_csrf_missing ? data.metrics.register_csrf_missing.values.count : 0;
  const totalMs = data.state.testRunDurationMs; // 테스트 전체에 걸린 시간(ms) - k6가 자동 계산해서 넣어줌

  // console.log : 브라우저/Node.js와 동일한 표준 콘솔 출력 함수. k6 실행 시 터미널에 그대로 찍힘
  console.log(`\n=== 회원가입 부하 테스트 요약 ===`);
  // toFixed(2) : 숫자를 소수점 2자리까지 반올림한 "문자열"로 변환하는 JS 내장 메서드
  console.log(`총 소요 시간: ${(totalMs / 1000).toFixed(2)}초`);
  console.log(`성공: ${succ}건 / 실패: ${fail}건 / CSRF 토큰 획득 실패: ${csrfMiss}건`);

  // handleSummary는 반환값으로 "어디에 무엇을 출력할지"를 지정하는 객체를 돌려줘야 함
  //   { stdout: 문자열 } 형태면 그 문자열을 표준 출력에 추가로 찍음
  //   JSON.stringify(data, null, 2) : data 객체를 들여쓰기 2칸짜리 보기 좋은 JSON 문자열로 변환
  //   .slice(0, 0) : 문자열의 0번째부터 0번째 "직전"까지 잘라내므로 결과는 항상 빈 문자열('')
  //     → 즉 "굳이 원본 JSON 요약을 다시 출력하지 않겠다"는 뜻 (k6 기본 콘솔 리포트로 충분하므로 생략)
  return {
    stdout: JSON.stringify(data, null, 2).slice(0, 0),
  };
}
