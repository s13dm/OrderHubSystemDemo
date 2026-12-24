# 📊 OrderHubSystem 프로젝트 현황판

> **2026-12-24 기준** — 완료 28단계 · 테스트 166건 전부 통과 · PR 6건 모두 머지 완료
>
> 수동으로 정리한 스냅샷입니다. 가장 정확한 최신 상태는 항상 [`result/HANDOVER.md`](HANDOVER.md)를 참고하세요.

---

## 한눈에 보기

| | |
|---|---|
| ✅ **완료 단계** | 28단계 |
| 🧪 **테스트** | 166건 통과 |
| 🔀 **머지된 PR** | 6건 (#68 ~ #73) |
| 🌿 **정리한 브랜치** | 로컬 28개 · 원격 50개 |

**카테고리 범례**: 🟢 기능 · 🟠 수정 · 🔵 인프라 · ⚪ 문서

---

## 작업 타임라인 (최신순, 28 → 11단계)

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

> PR #74(HTML 현황판 추가)는 한 차례 머지됐다가, 이 문서(마크다운)만 유지하기로 하면서 같은 날 되돌려졌습니다.

## 남은 과제

- [ ] **[결제]** 결제 멱등성 후속 허점: 동시 재조회 경로의 불일치 분기 미테스트
- [ ] **[결제]** 결제 승인 실패/재시도/외부 PG 장애 재현 — Payment 상태 enum 재도입 필요
- [ ] **[Flyway]** 연습용 V2 마이그레이션, 체크섬 오류 관찰
- [ ] **[Flyway]** Testcontainers MySQL 테스트 도입 여부
- [ ] **[Flyway]** enum을 ENUM 대신 VARCHAR로 바꿀지 판단
- [ ] **[로드맵]** 다음 학습 과제 선택 (권장 후보: 관측성 — Actuator·Prometheus·Grafana)

---

> 출처: `result/HANDOVER.md` 8장/9장, git log, `gh pr list` (2026-12-24 수동 집계, 실시간 반영 아님)
