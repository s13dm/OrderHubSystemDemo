# 📕 Study — Flyway: DB 스키마를 코드처럼 버전 관리하기

> **Flyway는 DB 구조 변경을 번호 붙은 SQL 파일로 관리하고, 앱이 뜰 때 아직 실행하지 않은 파일만 순서대로 실행하는 도구다.**
> `ddl-auto`가 "엔티티를 보고 DB를 알아서 맞추는" 방식이라면, Flyway는 "사람이 쓴 변경 이력을 그대로 재생하는" 방식이다.

---

## 📑 목차

1. [배경 — 왜 도입했나](#1-배경--왜-도입했나)
2. [ddl-auto의 한계](#2-ddl-auto의-한계)
3. [Flyway가 일하는 방식](#3-flyway가-일하는-방식)
4. [이 프로젝트의 적용 구조](#4-이-프로젝트의-적용-구조)
5. [테스트 DB 전략 — 왜 B안인가](#5-테스트-db-전략--왜-b안인가)
6. [테스트로 검증하기](#6-테스트로-검증하기)
7. [수정 전/후 비교](#7-수정-전후-비교)
8. [아직 검증하지 못한 것](#8-아직-검증하지-못한-것)
9. [✅ 이해도 점검 체크리스트](#9--이해도-점검-체크리스트)

---

## 1. 배경 — 왜 도입했나

앞선 작업(`study/study_ddl-auto-schema-management.md`)에서 `create → update`로 "재기동하면 데이터가 사라지는" 문제를 막았지만, 그 문서에서도 `update`는 **임시방편**이라고 적었다. 이 문서는 그 장기 과제를 푼다.

## 2. ddl-auto의 한계

| 문제 | 설명 |
|---|---|
| 삭제/이름 변경 미반영 | `update`는 컬럼을 **추가**만 한다. 엔티티에서 필드를 지워도 DB 컬럼은 남는다. |
| 이력이 없다 | 언제, 누가, 왜 스키마를 바꿨는지 알 수 없다. |
| 환경마다 달라진다 | 개발 DB와 운영 DB가 서로 다른 구조가 되어도 눈치채기 어렵다. |
| 의도하지 않은 변경 | 엔티티를 고치면 운영 DB 구조가 앱 기동 시점에 자동으로 바뀐다. 리뷰할 대상이 없다. |
| 데이터 변환 불가 | "컬럼을 둘로 쪼개고 기존 값을 옮긴다" 같은 작업은 `ddl-auto`로는 불가능하다. |

핵심: **스키마 변경은 코드 변경처럼 리뷰·이력·재현이 가능해야 한다.**

## 3. Flyway가 일하는 방식

```
src/main/resources/db/migration/
└── V1__create_initial_schema.sql      V{버전}__{설명}.sql
```

1. 앱이 시작되면 DB의 `flyway_schema_history` 테이블을 읽어 "어디까지 적용했는지" 확인한다.
2. 적용 안 된 `V*.sql`을 버전 순서대로 실행하고 이력에 기록한다(파일의 **체크섬**도 함께).
3. 이미 적용한 파일의 내용이 바뀌어 있으면 체크섬이 달라 **시작을 거부**한다. → 과거 이력을 몰래 고칠 수 없다.
4. 스키마를 바꾸고 싶으면 `V2__...sql`을 **새로** 추가한다.

그 뒤 Hibernate는 `ddl-auto: validate`로 "엔티티와 DB가 일치하는지" 검사만 한다. 불일치면 앱이 뜨지 않는다.

> 역할 분담: **Flyway가 스키마를 만들고, Hibernate는 감시만 한다.**

## 4. 이 프로젝트의 적용 구조

- 의존성: `spring-boot-starter-flyway`, `flyway-mysql` (Spring Boot 4.x에서는 Flyway가 별도 starter로 분리됨. Flyway 12.4.0)
- `V1__create_initial_schema.sql`: Hibernate가 생성하던 5개 테이블을 SQL로 고정. **Hibernate가 실제로 생성한 DDL을 뽑아**(`jakarta.persistence.schema-generation.scripts.*`) 기준으로 삼았다. 손으로 추측해 쓰면 컬럼명·타입이 틀리기 쉽다.
- 운영 설정: `ddl-auto: validate`, `flyway.baseline-on-migrate: true`, `baseline-version: 1`
- **baseline**: 이미 Hibernate가 테이블을 만들어 둔 기존 DB는 `flyway_schema_history`가 없다. `baseline-on-migrate`가 "V1까지는 이미 적용된 것"으로 기록하고 V2부터 실행하게 한다. 빈 DB(도커 최초 실행)는 V1이 정상 실행된다.
- enum 컬럼은 Hibernate가 만드는 네이티브 `ENUM`에 맞췄다(기존 DB도 이미 ENUM이라 baseline 후 구조가 같다). 대가: 새 상태값을 추가하려면 `ALTER` 마이그레이션이 필요하다.

## 5. 테스트 DB 전략 — 왜 B안인가

| 안 | 방식 | 평가 |
|---|---|---|
| A | H2 + `create-drop`, 테스트에서 Flyway 끔 | 스크립트가 틀려도 테스트 통과 → **마이그레이션이 검증되지 않음** |
| **B (채택)** | H2(MySQL 모드) + Flyway + `validate` | 매 테스트 실행이 V1 실행 + 엔티티 대조. 빠르고 Docker 불필요 |
| C | Testcontainers MySQL | 가장 정확하지만 Docker 필요, 느림 |

B의 대가: SQL을 H2에서도 돌 문법으로 써야 한다(`ENGINE=`, `CHARSET` 등 MySQL 전용 구문 제외).

## 6. 테스트로 검증하기

- `FlywayMigrationTest`: `flyway_schema_history`에 V1이 success로 기록, 엔티티 테이블 5개 존재
- `FlywayConfigTest`: 운영 설정이 `validate` + baseline(on-migrate, version 1)이고 docker-compose도 `validate`
- **Red**: Flyway + `validate`로 바꾸고 V1이 없을 때 → `Schema validation: missing table [order_status_history]`
- **변이 확인**: V1에서 `locked_until` 컬럼을 지우면 → `Schema validation: missing column [locked_until]`로 컨텍스트 로딩 실패(전 테스트 실패) → 원복

### 6-1. 실제 MySQL(Docker)에서 검증 — baseline-on-migrate는 스키마를 검사하지 않는다

H2는 "V1 SQL이 문법적으로 돌고 엔티티와 맞는지"만 보여준다. 실제 `docker compose up`으로 MySQL에 두 가지 상황을 재현했다.

1. **빈 DB** (`docker compose down -v` 후 재기동): `Migrating schema 'orderdb' to version "1 - create initial schema"` → `Successfully applied 1 migration` → Hibernate `validate` 통과 → 정상 기동. 예상대로.
2. **오래된 기존 DB** (몇 달 전 `ddl-auto: update`로 운영되던, `payments` 테이블과 `users.locked_until` 등 이후에 추가된 컬럼이 없는 볼륨): `baseline-on-migrate`가 적용되자 로그는 `Current version of schema 'orderdb': 1` / `up to date. No migration necessary.`로 **성공**처럼 찍혔다. 그런데 바로 뒤 Hibernate `validate`가 `missing table [payments]`로 기동 자체를 막았다.

**핵심 깨달음**: `baseline-on-migrate`는 "이 DB는 실제로 V1과 일치하는가"를 검사하지 않는다. 그냥 `flyway_schema_history`에 `<< Flyway Baseline >>` 한 줄을 기록하고 "V1까지는 끝난 걸로 치자"고 선언할 뿐이다. 이 DB가 baseline 버전보다 **뒤처져 있어도** Flyway는 그 시점엔 알아채지 못하고, 그 뒤에 오는 Hibernate `validate`(또는 실제 쿼리 실패)가 최종 방어선이 된다. 즉 "Flyway가 baseline에 성공했다"는 "DB가 실제로 V1과 같다"의 증명이 아니다 — baseline을 걸기 전에 사람이 직접 스키마 차이를 확인해야 한다.

이 로컬 DB는 학습용 더미 데이터라 보존 가치가 없어 볼륨을 삭제하고 다시 1번(빈 DB) 경로로 검증했다.

### 6-2. 실제로 "최신 상태인" 기존 DB에서의 baseline + validate (2026-12-24)

6-1의 2번은 **스키마가 뒤처진** 기존 DB였고, 결과는 "validate가 불일치를 잡아낸다"는 것만 증명했다 — "baseline + validate가 정상 통과한다"는 아직 확인하지 못한 채였다. 이번엔 사용자의 실제 로컬 MySQL(포트 3306, `ddl-auto: update`로 오랫동안 운영돼 Flyway 이력 테이블이 없는 `orderdb`, 사용자 2명 포함)로 검증했다.

1. 먼저 `SHOW CREATE TABLE`로 5개 테이블을 V1 SQL과 직접 대조 — 컬럼 순서만 다르고 타입·제약·enum 값까지 동일함을 확인(이번엔 사람이 baseline 전에 스키마를 먼저 비교한 셈 — §8에서 "없다"고 적었던 그 절차를 처음 실제로 해 봄)
2. `./gradlew bootRun`으로 기동 → 로그에 `Creating Schema History table ... with baseline` → `Successfully baselined schema with version: 1` → 뒤이은 Hibernate `validate`도 통과 → `Started OrderHubSystemApplication`
3. 종료 후 `flyway_schema_history`에 `BASELINE`/`version 1`/`success=1` 1행만 생성됐고, `users`/`orders` 행 수는 그대로임을 확인(데이터 손상 없음)

**핵심**: baseline은 "믿고 거는" 것이고, 그 믿음이 맞는지는 ① 사람이 미리 스키마를 비교하거나 ② validate가 사후에 잡아내는 두 가지로만 확인된다. 이번엔 ①을 먼저 하고 ②로 재확인한 셈이라 가장 안전한 순서였다.

## 7. 수정 전/후 비교

| | 수정 전 | 수정 후 |
|---|---|---|
| 스키마 생성 주체 | Hibernate (`update`) | Flyway (`V*.sql`) |
| Hibernate 역할 | DB를 엔티티에 맞게 수정 | 엔티티와 DB 일치 검사만 |
| 스키마 변경 이력 | 없음 | `flyway_schema_history` + Git의 SQL 파일 |
| 테스트의 스키마 | Hibernate가 생성 (스크립트 무검증) | V1 실행 + validate (스크립트 검증) |
| 엔티티만 고치고 스크립트를 빼먹으면 | 운영에서 조용히 ALTER | 앱/테스트가 시작 단계에서 실패 |

## 8. 아직 검증하지 못한 것

- ~~실제 MySQL에서 V1이 실행되는지~~ / ~~기존 `orderdb`에 baseline이 정상 적용되고 `validate`를 통과하는지~~ → §6-1에서 Docker MySQL로 두 경로 모두 확인 완료(빈 DB 성공, 오래된 기존 DB는 `validate`가 불일치를 잡아냄)
- Hibernate의 `validate`는 컬럼 이름·타입은 보지만 **인덱스/제약 이름은 보지 않는다**.
- **H2의 `ENUM` 처리와 MySQL의 `ENUM` 검증이 같은지**는 §6-1에서 실제 MySQL로 확인했다(같은 V1 SQL이 양쪽에서 통과) — 다만 "다른 enum 값을 추가했을 때의 차이"까지는 아직 실험하지 않았다.
- ~~기존 DB가 baseline 버전과 실제로 일치하는지 사람이 먼저 확인하는 절차~~ → §6-2에서 `SHOW CREATE TABLE` 대조로 실제 수행, baseline+validate 정상 통과까지 확인 완료. 다음 마이그레이션 과제 때는 이 비교를 스크립트/체크리스트로 만들지 검토(아직 수작업)

## 9. ✅ 이해도 점검 체크리스트

- [ ] `update`가 컬럼 삭제를 반영하지 못하는 이유를 설명할 수 있다
- [ ] Flyway가 이미 적용한 파일의 수정을 막는 방법(체크섬)을 설명할 수 있다
- [ ] `validate`와 Flyway의 역할 분담을 설명할 수 있다
- [ ] 기존 DB에 `baseline-on-migrate`가 필요한 이유를 설명할 수 있다
- [ ] 테스트 DB를 A안이 아닌 B안으로 한 이유를 설명할 수 있다
- [ ] `baseline-on-migrate`가 "성공"해도 실제 스키마 일치를 보장하지 않는 이유, 그리고 최종 방어선이 무엇인지 설명할 수 있다
