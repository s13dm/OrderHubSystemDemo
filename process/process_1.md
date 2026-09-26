# 📙 Process 1 — 회원가입 20,000건 동시 요청 부하 테스트 설계

> 목표: `POST /auth/register`에 약 20,000건의 가입 요청을 동시성 있게 던져서
> ① 처리 시간(TPS/응답시간), ② 실패율과 실패 사유, ③ 병목 지점을 확인한다.
> 이 문서는 스크립트 자체(`loadtest/register_load_test.js`, `loadtest/register_load_test.py`)를
> **왜 이렇게 구성했는지**에 대한 기록이며, `study/study_2.md`의 방법론을 이번 케이스에 실전 적용한 사례이기도 하다.

---

## 1. "20,000건 동시"를 어떻게 해석했는가

문자 그대로 20,000개의 TCP 연결을 정확히 같은 순간에 여는 것은:
- 클라이언트 쪽에서도 OS 파일 디스크립터 한계(macOS 기본 `ulimit -n` 256~1024)에 바로 걸림
- 서버 쪽도 내장 톰캣 스레드풀·DB 커넥션풀이 그 정도 동시 처리를 감당 못 함 (아래 3장 참고)
- 애초에 실제 서비스에서 "정확히 동시"라는 상황은 거의 없고, 짧은 시간 동안 요청이 몰리는 것에 가까움

그래서 **"총 20,000번의 시도를, 최대 N개가 동시에 진행 중인 상태로 실행"**하는 방식(부하 테스트 도구들의 표준 모델)으로 설계했다.

- k6: `executor: 'shared-iterations'`, `vus: 300`, `iterations: 20000`
  → 가상 유저(VU) 300개가 동시에 돌면서, 전체 합쳐서 20,000번 실행될 때까지 반복
- Python: `ThreadPoolExecutor(max_workers=300)`으로 300개 스레드가 동시에 20,000개 작업을 나눠 처리

`VU=300`은 임의로 잡은 시작값이다. 실행해보고 서버가 여유 있으면 늘리고(예: 1000), 에러가 쏟아지면 줄이는 식으로 조정하는 게 정석 — 부하 테스트는 "한 번에 정답 숫자를 맞히는 것"이 아니라 **점진적으로 한계를 찾아가는 과정**이다.

---

## 2. 왜 단순 POST 반복이 아니라 "GET → POST" 2단계인가 — CSRF

`SecurityConfig`를 보면 `.csrf(...)`로 CSRF 보호를 끄는 코드가 없다. 즉 **Spring Security의 CSRF 보호가 기본값(활성화) 그대로** 적용되어 있다.

- 브라우저로 정상 접속하면: Thymeleaf + `thymeleaf-extras-springsecurity6`가 `<form th:action="...">`을 렌더링할 때 **자동으로 숨겨진 `_csrf` 인풋을 함께 그려줌** → 사용자는 신경 쓸 필요 없음
- 하지만 부하 테스트 스크립트는 브라우저가 아니라 **HTML을 직접 파싱하는 클라이언트**이므로, 이 자동 주입이 없음 → 직접 흉내내야 함

그래서 매 시도(iteration)마다:
1. `GET /auth/register` → 응답 HTML에서 정규식으로 `_csrf` 값 추출 + 세션 쿠키(`JSESSIONID`) 획득
2. 그 쿠키와 토큰을 그대로 들고 `POST /auth/register`

이 순서를 지키지 않으면 **전부 403 Forbidden**으로 실패하고, 이걸 "서버가 부하를 못 견딘다"고 잘못 해석하기 쉽다 — 실제로는 테스트 스크립트 설계 문제인데 서버 문제로 오진하는 흔한 실수라 별도로 기록해둔다.

> 참고: k6는 같은 VU 안에서 실행되는 `http.get`/`http.post`가 **쿠키 저장소(cookie jar)를 자동으로 공유**한다. Python 쪽은 `requests.Session()`을 쓰면 같은 효과를 얻는다. 둘 다 명시적으로 쿠키를 꺼내서 다시 넣어줄 필요가 없다.

---

## 3. 예상되는 병목 지점 (실행 전 가설)

실제로 돌려보기 전에, 코드/설정을 근거로 어디서 막힐지 미리 예상해둔다. 이렇게 해두면 결과가 나왔을 때 "어? 왜 이렇게 느리지?"가 아니라 "예상대로 여기가 병목이네"로 바로 해석할 수 있다.

| 병목 후보 | 근거 | 예상 영향 |
|---|---|---|
| **BCrypt 해시 비용** | `UserService.register()`에서 `passwordEncoder.encode()` 호출. BCrypt는 **의도적으로 느리게 설계된 알고리즘**(무차별 대입 공격 방어 목적) | 요청당 수십~100ms 이상 소요될 수 있음. CPU 코어 수에 비례해서만 병렬화되므로, 이게 전체 처리량의 **상한선**이 될 가능성이 큼 |
| **HikariCP 커넥션 풀** | `application.yaml`에 풀 크기를 명시하지 않아 **기본값(보통 10)** 사용 중 | 동시에 300개 요청이 몰려도 DB 커넥션은 10개뿐이라, 나머지는 큐에서 대기 → 응답시간 증가의 핵심 원인 후보 |
| **내장 톰캣 스레드풀** | 별도 설정 없음 → 기본값 사용 | 동시 처리 가능한 HTTP 요청 수 자체가 상한을 가짐 |
| **`ddl-auto: create`** | 매 앱 재기동 시 스키마가 통째로 재생성됨 | 부하 테스트 자체의 병목은 아니지만, **테스트 후 앱을 재기동하면 방금 넣은 20,000건이 전부 날아감** — 결과 확인/DB 조회는 재기동 전에 끝내야 함 |
| **`username`/`email` UNIQUE 제약** | `User` 엔티티에 `unique = true` | 스크립트가 매 요청마다 고유값을 생성하므로 정상 상황에선 문제 없음. 다만 스크립트 버그로 중복 값이 생기면 `DataIntegrityViolationException` → 500 에러로 나타날 것 |

**따라서 가장 유력한 1차 병목은 "HikariCP 커넥션 풀 대기 + BCrypt 연산 시간"의 조합**일 것으로 예상한다. 결과를 보고 이 가설이 맞았는지 `result.md`에 기록한다.

---

## 4. 왜 이 도구들을 선택했는가

| 도구 | 장점 | 단점 | 채택 여부 |
|---|---|---|---|
| **k6** | 스크립트가 짧고(JS), VU/iteration 모델이 명확, 내장 리포트(p95 등 백분위수)가 훌륭함, 단일 바이너리라 설치 쉬움 | JS 문법에 익숙해야 함 | ✅ **1순위 추천** |
| **Python + ThreadPoolExecutor** | 별도 설치 부담 적음(`pip install requests`), 코드가 직관적, 이미 익숙한 언어일 가능성 높음 | 리포트를 직접 집계해야 함(백분위수 등은 수동 구현 필요), 스레드 기반이라 아주 초고동시성에서는 k6보다 불리 | ✅ **k6 설치 부담스러울 때 대안** |
| Apache JMeter | GUI로 시나리오 구성 가능, 매우 성숙한 생태계 | 무겁고, XML 기반 설정이라 버전관리(git)에 안 어울림, CSRF 같은 동적 값 처리가 k6보다 번거로움 | ❌ (이번엔 과함) |
| Gatling | Scala 기반, HTML 리포트 품질 우수, JVM 생태계라 Spring 프로젝트와 궁합 좋음 | 학습 곡선이 있고, JVM을 새로 띄워야 해서 이미 Spring Boot 앱이 떠 있는 로컬 머신에 부담 | ❌ (다음에 더 정밀한 테스트가 필요하면 고려) |

---

## 5. 코드 구성 방식

- `loadtest/register_load_test.js` (k6): CSRF 토큰 획득 → 유니크 데이터 생성 → POST → 커스텀 메트릭(성공/실패/CSRF실패 카운터, 응답시간 Trend)으로 결과 분류
- `loadtest/register_load_test.py` (Python 대체): 동일한 로직을 `requests.Session()` + `ThreadPoolExecutor`로 구현, 결과를 `Counter`로 집계

두 스크립트 모두 공통 원칙:
1. **매 요청마다 유니크한 데이터 생성** (`username`/`email`에 VU번호+반복번호+타임스탬프+랜덤 문자열 조합) → UNIQUE 제약 위반으로 인한 "가짜 실패"를 배제하고, 순수하게 "동시 부하 자체"로 인한 실패만 관찰하기 위함
2. **실패를 뭉뚱그리지 않고 사유별로 분류** (CSRF 실패 / 타임아웃 / 커넥션 에러 / HTTP 상태코드별) → "몇 건 실패했다"보다 "왜 실패했다"가 훨씬 중요한 정보이기 때문
3. **본 실행 전 소규모(smoke) 실행 지원** (`--smoke` 옵션 / k6 `SMOKE=1` 환경변수) → 스크립트 자체의 버그(CSRF 파싱 실패 등)를 20,000건 다 태우기 전에 미리 걸러내기 위함

---

## 6. 실행 방법 요약

```bash
# 0) 사전 준비
cd order_hub_system
ulimit -n 65536                 # 대량 동시 연결 대비 (매 새 터미널 세션마다 필요)
./gradlew bootRun                # 별도 터미널에서 앱 기동 (MySQL 켜져 있어야 함)

# 1) k6 사용 시
brew install k6
k6 run --env SMOKE=1 loadtest/register_load_test.js   # 먼저 20건으로 검증
k6 run loadtest/register_load_test.js                  # 본 실행 (20,000건)

# 2) Python 사용 시 (k6 설치 없이)
pip install requests
python3 loadtest/register_load_test.py --smoke          # 먼저 20건으로 검증
python3 loadtest/register_load_test.py                  # 본 실행 (20,000건)
```

실행 후 나온 요약(총 소요시간, 성공/실패 건수, 실패 사유 분포)을 `result.md`에 한 줄로 정리한다.

---

## 7. 참고한 레퍼런스

- k6 공식 문서 (executors, thresholds, 메트릭): https://k6.io/docs/
- Spring Security CSRF 공식 가이드: https://docs.spring.io/spring-security/reference/features/exploits/csrf.html
- HikariCP 풀 사이징 가이드 (커넥션 풀을 몇 개로 잡아야 하는가): https://github.com/brettwooldridge/HikariCP/wiki/About-Pool-Sizing
- OWASP Password Storage Cheat Sheet (BCrypt 등 해시 알고리즘이 왜 느리게 설계되는지): https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html
- `study/study_2.md` 9장 "의존성 문제 디버깅 방법론" — "증상을 먼저 분류하고 좁은 확인부터" 접근법을 이번 부하 테스트의 "예상 병목 먼저 세우기"에도 동일하게 적용함

> ⚠️ 위 레퍼런스 링크들은 잘 알려진 안정적인 공식 문서 URL이지만, 이 환경은 외부 인터넷 접속이 막혀 있어 지금 이 시점에 실제로 열어서 재검증하지는 못했습니다. 링크가 바뀌었을 가능성은 낮지만 참고 바랍니다.

---

*(다음 문서: 실제 실행 결과는 `result.md`에 기록. 이 문서는 "설계 의도"에 집중하고, 실행 결과에 따라 3장의 병목 가설이 맞았는지는 `result.md`에서 검증합니다.)*
