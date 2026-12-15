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

- 실제 MySQL에서 V1 실행, 기존 `orderdb` baseline + `validate` 통과 여부 → 사용자 PC에서 `docker compose up --build`(빈 DB) 또는 `./gradlew bootRun`(기존 DB)로 확인 필요. `Schema validation` 오류가 나면 V1과 기존 DB의 차이이므로 그 내용을 알려 주면 된다.
- 연습용 `V2` 마이그레이션과 체크섬 불일치(이미 적용된 V1 수정) 관찰은 이번 범위에서 제외.
