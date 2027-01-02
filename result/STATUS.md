# 📊 OrderHubSystem 프로젝트 현황판

> **2026-12-26 기준** — 완료 33단계 · 테스트 194건 전부 통과 · PR 11건 모두 머지 완료
>
> 수동으로 정리한 스냅샷입니다. 가장 정확한 최신 상태는 항상 [`result/HANDOVER.md`](HANDOVER.md)를 참고하세요.

---

## 한눈에 보기

| | |
|---|---|
| ✅ **완료 단계** | 33단계 |
| 🧪 **테스트** | 194건 통과 (PR마다 GitHub Actions가 자동 실행) |
| 🔀 **머지된 PR** | 11건 (#68 ~ #79, 되돌린 #74 제외) |
| 🌿 **정리한 브랜치** | 로컬 28개 · 원격 50개, 이후 로컬 18개 추가 |

**카테고리 범례**: 🟢 기능 · 🟠 수정 · 🔵 인프라 · ⚪ 문서

---

## 작업 타임라인 (최신순, 33 → 11단계)

> 32단계는 코드 변경 없는 인계 기록이라 생략.

### 33단계 · 미결제 주문 만료 — 🟢 기능
**2026-12-26** · 브랜치 `order-expiry-20261226` (PR #79)

결제 없이 30분이 지난 대기중 주문을 취소하고 재고를 돌려놓는다. 주문마다 행을 잠그고 상태를 다시 확인해 결제·중복 실행과 겹쳐도 한 번만 처리한다. V2 마이그레이션으로 시스템 처리 이력을 허용. **기본은 꺼짐** (`ORDER_EXPIRY_ENABLED=true`).

- 테스트: 신규 10건, 전체 194건 통과 · 실제 MySQL 확인용 스키마에서 관련 15건 통과
- 문서: `study/study_unpaid-order-expiry.md` · `process/process_unpaid-order-expiry-setup.md`

### 31단계 · 관측성 — 🔵 인프라
**2026-12-26** · 브랜치 `observability-metrics-20261226` (PR #78)

Actuator·Prometheus 지표를 관리 포트 9091로 분리하고 업무 지표 4종과 Grafana 대시보드를 추가. `docker compose --profile monitoring`으로 실행한다(컨테이너 실행은 아직 확인 전).

- 문서: `study/study_observability-metrics.md` · `process/process_observability-metrics-setup.md`

### 30단계 · 결제 안정성 — 🟠 수정
**2026-12-26** · 브랜치 `payment-concurrency-hardening-20261226` (PR #77)

결제 1건의 DB 커넥션 점유를 2개에서 1개로 줄이고, 결제·취소·상태 변경이 주문 행을 잠그게 했다. 멱등성 키 형식을 검증한다.

- 문서: `study/study_payment-lock-and-connection-usage.md` · `process/process_payment-concurrency-hardening.md`

### 29단계 · GitHub Actions CI — 🔵 인프라
**2026-12-26** · 브랜치 `ci-github-actions-20261226` (PR #76)

PR과 `main` push마다 전체 테스트를 실행한다. 테스트가 H2라 MySQL 고유 동작은 검증하지 않는다.

- 문서: `study/study_github-actions-ci.md` · `process/process_github-actions-ci-setup.md`

### 28단계 · Flyway MySQL 실검증 완료 — 🔵 인프라
**2026-12-24** · 브랜치 `verify-flyway-mysql-real-db-20261224` (PR #72)

사용자의 실제 로컬 MySQL(`orderdb`, 사용자 2명 포함, `ddl-auto: update`로 오래 운영돼 Flyway 이력 테이블 없음)로 검증했다. `SHOW CREATE TABLE`로 V1과 먼저 대조한 뒤 `./gradlew bootRun` 실행 → baseline 성공 → validate 통과 → 정상 기동. `flyway_schema_history` 1행 생성, `users`/`orders` 행 수는 그대로임을 확인해 데이터 손상 없음을 검증했다. 같은 세션에서 빈 DB 경로도 재확인.

- 테스트: 코드 변경 없음, 전체 166건 재확인
- 문서: `study/study_flyway-schema-migration.md` §6-2 · `process/process_flyway-baseline-setup.md` 6장

### 27단계 · Flyway MySQL Docker 실검증 1차 (PR #66) — 🔵 인프라
**2026-12-15** (기록 복원: 2026-12-24) · 브랜치 `verify-flyway-mysql-20261215`

빈 DB(`docker compose down -v` → `up --build`)는 V1이 정상 실행됐다. 기존 DB(당시 볼륨)는 결제 기능 이전의 뒤처진 스키마였고, baseline은 성공 로그를 남겼지만 Hibernate validate가 `missing table [payments]`로 기동을 막았다. **baseline-on-migrate는 실제 일치 여부를 검사하지 않는다**는 한계를 여기서 발견. 이 기록 자체가 PR #67과의 병합 충돌로 누락됐다가 이번에 복원됨.

- 테스트: 코드 변경 없음 (검증 + 문서)
- 문서: `study/study_flyway-schema-migration.md` §6-1 · `process/process_flyway-baseline-setup.md` §5

### 26단계 · 주문 상세: 종료 상태 select 숨김 — 🟠 수정
**2026-12-19** · 브랜치 `ui-order-status-select-20261219`

COMPLETED/CANCELLED 주문은 `selectableStatuses()`가 자기 자신뿐이라 눌러도 no-op인 select+버튼만 남아 혼란을 줬다. 결제 카드와 같은 패턴(`th:if`)으로 폼을 숨기고 안내 문구로 대체.

- 테스트: `OrderDetailStatusSelectTest` 3건 추가, 전체 166건 통과 (TDD Red→Green)

### 25단계 · 유실 문서 2건 복구 — ⚪ 문서
**2026-12-19** · 브랜치 `recover-lost-docs-20261219`

`hook.md`(머지 전 질의 규칙), `study_20261005.md`(기술 역량 지도) — 이전 PR 병합 충돌로 누락됐던 것을 orphan 브랜치에서 발견해 복원.

- 테스트: 코드 변경 없음
- 문서: `result/hook.md` · `study/study_20261005.md`

### 24단계 · 로그아웃 GET 앵커 버그 수정 + 브랜치 정리 — 🟠 수정
**2026-12-19** · 브랜치 `fix-logout-get-anchor-20261219`

로그아웃 링크가 `<a>` 앵커(GET)로 호출되어 CSRF 보호 없이 로그아웃되던 문제를 수정. 동시에 orphan 커밋 3개(`claude/payment-approval-idempotency`)를 발견해 PR #68로 복구.

- 테스트: `AuthControllerLogoutTest` 추가, 전체 163건 통과

### 23단계 · 주문 상태 머신 전체 전이표 — 🟢 기능
**2026-12-19** · 브랜치 `order-status-state-machine-20261219`

12단계(종료 상태 가드)를 전체 전이표로 확장. `OrderStatus`에 `canTransitionTo`/`isTerminal`/`selectableStatuses`를 두고 `OrderService.validateTransition`이 `updateStatus`·`cancel`·`completeAfterPayment` 3경로에서 같은 표를 보게 통일. 함께 고침: ① 취소된 주문이 `completeAfterPayment`로 COMPLETED가 되던 구멍 ② 상태 변경 500 에러 → Flash 메시지 ③ 상세 화면 select가 갈 수 없는 상태까지 보여주던 것.

- 테스트: 신규 8건, 전체 160건 통과 (TDD Red→Green, 변이 확인 2종)
- 문서: `study/study_order-status-transition-table-in-enum.md` · `process/process_order-status-transition-table.md`

### 22단계 · Flyway 스키마 분리 완료 — 🔵 인프라
**2026-12-15** · 브랜치 `claude/admiring-maxwell-55xkre`

`V1__create_initial_schema.sql` 작성, 테스트 DB도 동일 마이그레이션으로 검증.

- 테스트: H2 기준 통과
- 문서: `study/study_flyway-schema-migration.md` · `process/process_flyway-baseline-setup.md`

### 21단계 · Flyway 도입 (H2 검증) — 🔵 인프라
**2026-12-15** · 브랜치 `claude/admiring-maxwell-55xkre`

`ddl-auto: update` → Flyway V1 마이그레이션 + validate로 전환.

- 테스트: H2 기준 통과
- 문서: `study/study_flyway-schema-migration.md` · `process/process_flyway-baseline-setup.md`

### 19단계 · 결제 멱등성 키 권한 검사 이동 — 🟠 수정
**이전 세션**

키를 사용자·주문에 묶고 권한 검사를 early return 앞으로 이동. 동시 재조회 경로의 불일치 분기는 아직 미테스트 (남은 과제).

- 브랜치 / 테스트: 기록 없음(이전 세션)
- 문서: `study/study_payment-and-order-completion-atomicity.md` §6

### 12단계 · 주문 종료 상태 가드 도입 — 🟠 수정
**이전 세션**

종료된 주문의 상태 변경을 막는 첫 가드 — 23단계에서 전체 전이표로 확장됨.

- 브랜치 / 테스트: 기록 없음(이전 세션)

### 11단계 · 결제 승인 시뮬레이션 + 멱등성 — 🟢 기능
**이전 세션**

payment 도메인 추가, DB unique 제약 + `REQUIRES_NEW`, 테스트 9건.

- 브랜치: 기록 없음(이전 세션)
- 테스트: 신규 9건

---

## Pull Request

| # | 제목 | 상태 |
|---|---|---|
| #68 | 로그아웃 GET 앵커 버그 수정 | ✅ 머지됨 |
| #69 | 유실 문서 2건 복구 (hook.md, study_20261005.md) | ✅ 머지됨 |
| #70 | 주문 상세: 종료 상태 select 숨김 (UI) | ✅ 머지됨 |
| #71 | HANDOVER 남은 과제 갱신 | ✅ 머지됨 |
| #72 | Flyway MySQL 실검증 완료 문서화 | ✅ 머지됨 |
| #73 | 프로젝트 현황판(STATUS.md) 추가 | ✅ 머지됨 |
| #75 | 현황판 정리: HTML 제거, STATUS.md 가독성 개선 | ✅ 머지됨 |
| #76 | CI: PR마다 전체 테스트 실행 | ✅ 머지됨 |
| #77 | 결제 커넥션 점유·결제/취소 경합 제거 | ✅ 머지됨 |
| #78 | 관측성: 지표와 Grafana 대시보드 | ✅ 머지됨 |
| #79 | 미결제 주문 만료와 재고 반환 | ✅ 머지됨 |

> PR #74(HTML 현황판 추가)는 한 차례 머지됐다가, 이 문서(마크다운)만 유지하기로 하면서 같은 날 되돌려졌습니다.

## 남은 과제

- [ ] **[확인]** `docker compose --profile monitoring up --build` 후 Grafana(localhost:3000) 대시보드 보기
- [ ] **[부하]** 결제·낙관적 락 부하 테스트 (낙관적 락 쪽은 2026-10-04부터 보류 중)
- [ ] **[결제]** 승인 실패·외부 PG 장애 재현 — Payment 상태 enum 재도입 필요
- [ ] **[결제]** "결제 있음 + 대기중"인 옛 데이터 복구, 주문 잠금 대기 초과 시 안내
- [ ] **[만료]** 화면에 결제 기한 표시, 서버가 많아지면 `SKIP LOCKED`/분산 락 검토
- [ ] **[CI]** 브랜치 보호 규칙(저장소 설정), Testcontainers MySQL
- [ ] **[Flyway]** 체크섬 오류 관찰, enum을 ENUM 대신 VARCHAR로 바꿀지 판단

---

> 출처: `result/HANDOVER.md` 8장/9장, git log, `gh pr list` (2026-12-26 수동 집계, 실시간 반영 아님)
