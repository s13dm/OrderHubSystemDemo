# 📗 Process — 주문 상태 머신: 종료 상태 전이 가드 추가

> `result/HANDOVER.md` 9장 로드맵 2번("주문 상태 머신과 허용 상태 전이 명시")의
> 첫 조각. 개념: `study/study_order-status-transition-guard.md`

---

## 배경

사용자가 "지금 바로 개발 가능한 것을 간단한 걸로 보여달라"고 요청했다. HANDOVER
로드맵의 다음 과제들(Flyway, 결제+멱등성 등)은 범위가 크므로, 먼저 코드를 훑어
이미 문서화되어 있던 "주문 상태 머신" 과제 중 가장 작고 명확한 조각(완료/취소된
주문은 되돌릴 수 없다)부터 구현했다.

## 진행한 것

| 파일 | 역할 |
|---|---|
| `OrderServiceTest.java` | 실패 테스트 3건 추가 (Red): COMPLETED→PROCESSING 거부, CANCELLED→COMPLETED 거부, COMPLETED→COMPLETED(no-op) 허용 |
| `OrderService.java` | `updateStatus()`에 종료 상태 가드 추가, `isTerminal()` private 헬퍼 추출 (Green) |

## 검증

- 컨테이너에 기본 JDK 21만 있었고 프로젝트 toolchain은 17을 요구해 `./gradlew test`가
  "Cannot find a Java installation... languageVersion=17"로 실패했다 →
  `apt-get install openjdk-17-jdk-headless`로 설치 후 정상 동작 (코드 문제 아님,
  환경 문제)
- 빌드 초반엔 Gradle이 플러그인/의존성을 받아오며 proxy로부터 `429 Too Many Requests`를
  반복적으로 받았다 — 일시적 과부하로 보고 재시도해서 해결했다
- `./gradlew test --tests "...OrderServiceTest"`로 Red 확인 → 수정 → 같은 명령으로
  Green 확인
- `./gradlew test` 전체 실행으로 다른 주문/상품/인증/대시보드 테스트에 회귀가 없음을
  확인 (전체 통과)

## 결정 사항

| 결정 | 이유 |
|---|---|
| no-op(동일 상태 재설정)은 허용 | 기존 "상태가 실제로 바뀔 때만 이력 기록"과 같은 기준을 그대로 따름 |
| 전체 상태 전이표(어떤 상태에서 어떤 상태로 건너뛸 수 있는지)는 만들지 않음 | 지금 필요한 규칙 하나만 추가. 나머지는 실제로 필요해지면(예: 혼란 사례가 보고되면) 추가 |
| `cancel()`의 기존 메시지/동작은 그대로 둠 | 기존 테스트가 정확한 예외 문구에 의존하고 있어, 범위를 넓히면 불필요한 위험이 생김 |

## 남은 것

- [ ] 로드맵 2번의 나머지(전체 전이표 명시, 예: PENDING→COMPLETED 직행 허용 여부)는
      필요해지면 별도로 진행
- [ ] 다음 과제는 `result/HANDOVER.md` 9장 로드맵에서 사용자와 함께 선택
      (추천: Flyway 기반 스키마 관리, 또는 결제 승인 시뮬레이션 + 멱등성)
