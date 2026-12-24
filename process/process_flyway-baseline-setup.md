# 📗 Process — Flyway 도입 작업 기록 (V1 + validate + H2 테스트)

> `ddl-auto: update`를 Flyway(V1) + `validate`로 바꾸고, 테스트 DB도 같은 마이그레이션으로 검증하도록 바꾼 과정.
> 개념은 `study/study_flyway-schema-migration.md` 참고.

## 1. 진행 순서

1. **의존성 확인**: Spring Boot 4.1에서 `spring-boot-starter-flyway` + `flyway-mysql`이 해석됨(Flyway 12.4.0).
2. **Hibernate DDL 추출**: 테스트 설정에 `jakarta.persistence.schema-generation.scripts.action=create`와 출력 경로를 임시로 넣고 실행해 실제 생성 DDL을 얻음(임시 설정은 원복). 이를 기준으로 V1 작성.
   - 발견: `products.version`은 `bigint not null`, enum은 네이티브 `enum(...)`, `users.failed_login_attempts`는 `default 0 not null`. 손으로 추측했던 초안(`version NULL`, `VARCHAR` enum)과 달랐다.
3. **Red**: 테스트 설정을 Flyway on + `ddl-auto: validate`로 바꾸고 V1 없이 실행 → `missing table [order_status_history]`.
4. **Green**: V1 작성 → 전체 147건 통과.
5. **변이 확인**: V1에서 `locked_until` 제거 → `missing column [locked_until]` 실패 → 원복.
6. **운영 설정**: `application.yaml`/`docker-compose.yml`을 `validate` + baseline으로 변경, `FlywayConfigTest`·`FlywayMigrationTest` 추가.
7. **전체 검증**: 152건 통과, JUnit 클래스 순서를 이름순으로 고정해서도 통과.

## 2. 겪은 문제

- **임시 설정이 먹지 않음**: `jakarta.persistence.schema-generation.*`를 `hibernate:` 하위에 넣었더니 파일이 안 생김 → `spring.jpa.properties` 바로 아래로 옮겨 해결.
- **테이블 개수 단언 실패(6 ≠ 5)**: H2의 `INFORMATION_SCHEMA`에도 `USERS` 이름이 있어 섞였음. 개수 단언 대신 `PUBLIC` 스키마의 BASE TABLE 이름 목록에 5개가 **포함**되는지로 변경.
- **JDK 17 없음**: 이 컨테이너에는 JDK 21만 있어 `apt-get update` 후 `openjdk-17-jdk-headless` 설치(환경 문제, 코드와 무관).

## 3. 결정 사항

- 테스트 DB는 **B안**(H2 MySQL 모드 + Flyway + validate). Testcontainers(C안)는 Docker가 있는 환경에서의 후속 과제.
- enum은 네이티브 `ENUM`으로 작성(기존 DB와 구조를 맞추기 위해). VARCHAR+CHECK로 바꾸는 것은 별도 마이그레이션 과제.
- `DdlAutoConfigTest`는 그대로 유지(`validate`도 "데이터를 지우는 값"이 아니므로 통과). 값 자체의 고정은 `FlywayConfigTest`가 담당.

## 4. 검증하지 못한 것 (남은 일)

- 실제 MySQL에서 V1 실행 여부 → 5장에서 확인(빈 DB 경로만 성공)
- 기존 `orderdb`에 baseline + `validate`가 **정상 통과**하는 경우 → 5장에서 쓴 볼륨은 스키마가 뒤처져 있어 이 경로는 아직 확인 못 함 → 6장에서 완료
- 연습용 `V2` 마이그레이션과 체크섬 불일치(이미 적용된 V1 수정) 관찰은 이번 범위에서 제외.

## 5. 실제 MySQL(Docker) 검증 (2026-12-15)

사용자 PC(Docker 설치됨)에서 `docker compose`로 두 경로를 직접 확인했다.

1. **환경 정리**: `docker ps -a`로 확인해보니 3개월 전에 만든 컨테이너/볼륨(`order_hub_system_mysql_data`)이 그대로 남아 있었음. 포트 8082를 IntelliJ로 띄워둔 로컬 `java` 프로세스(12일째 실행 중)가 선점하고 있어, 사용자 확인 후 종료.
2. **② 기존 DB에 baseline 적용** (먼저 시도 — 남아있던 볼륨 활용): `docker compose up -d`(볼륨 유지) → Flyway 로그는 `baseline` 성공 + `up to date`로 찍혔지만, 바로 뒤 Hibernate `validate`가 `missing table [payments]`로 기동 실패. `SHOW TABLES`/`DESCRIBE users`로 직접 확인하니 `payments` 테이블과 `users.failed_login_attempts`/`locked_until` 컬럼이 없는, 결제 기능(11단계) 이전의 오래된 스키마였음.
3. **사용자 결정**: 이 볼륨은 학습용 더미 데이터라 보존할 이유가 없어 **삭제 후 재시작**을 선택.
4. **① 빈 DB에서 V1 실행**: `docker compose down -v` → `docker compose up -d` → 로그에 `Migrating schema 'orderdb' to version "1 - create initial schema"` → `Successfully applied 1 migration` → 정상 기동. `SHOW TABLES`로 `payments` 포함 5개 테이블 확인, `SELECT username, role FROM users`로 시드 계정(admin/ADMIN, user1/USER) 확인, `GET /auth/login` 200 확인.
5. 검증 끝난 뒤 `docker compose down`(컨테이너만 정리, 새로 만든 빈 DB 볼륨은 유지 — 사용자 선택).

## 6. "정상적으로 최신인" 기존 DB에서 baseline + validate 통과 (2026-12-24)

5장에서 쓴 기존 DB는 사실 결제 기능(11단계) 이전의 **뒤처진** 스키마였다 — baseline은 로그상 성공했지만 바로 뒤 `validate`가 `missing table [payments]`로 기동을 막았다. 그래서 "baseline + validate가 실제로 통과하는 정상 케이스"는 그때 확인하지 못했다.

1. 이번 세션에서 사용자의 로컬 MySQL(포트 3306)에 `orderdb`가 이미 떠 있는 것을 발견 — `ddl-auto: update`로 오래 운영돼 Flyway 이력 테이블이 없고, 사용자 2명이 들어있는 **실제 데이터**였다.
2. 진행 전에 `SHOW CREATE TABLE users/products/orders/order_status_history/payments`로 5개 테이블을 전부 V1 SQL과 대조 — 컬럼 순서만 다르고 타입·제약·enum 값이 동일함을 먼저 확인했다(5장에서는 이 비교 없이 바로 시도했다가 실패했던 것과 대비).
3. `./gradlew bootRun` 실행 → `Successfully baselined schema with version: 1` → Hibernate `validate` 통과 → `Started OrderHubSystemApplication`.
4. 종료 후 `flyway_schema_history`(BASELINE 1행)·`users`(2행, 그대로)·`orders`(0행, 그대로)를 직접 조회해 데이터가 손상되지 않았음을 확인.
5. 같은 세션에서 ① 빈 DB 경로도 재확인(`docker compose down -v` → `up --build`) → `Successfully applied 1 migration` → 정상 기동. 검증 뒤 `docker compose down`으로 컨테이너 정리.

이로써 Flyway MySQL 실검증의 두 경로(① 빈 DB, ② 기존 DB)가 모두 "정상 케이스" 기준으로 확인됐다.

개념 정리: `study/study_flyway-schema-migration.md` §6-1, §6-2, §8.
