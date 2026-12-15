# 📕 Study — ddl-auto와 스키마 관리: 재기동하면 데이터가 사라지는 이유

> `spring.jpa.hibernate.ddl-auto: create`는 **앱이 시작될 때마다 모든 테이블을 DROP하고 다시 만든다.**
> 이 문서는 그 옵션이 무엇이고 왜 위험하며, 어떻게 안전하게 고치고 증명했는지를 정리한 개념 노트다.
> 작업 과정(별도 스키마로 검증한 절차와 겪은 실수)은 `process/process_ddl-auto-verify-with-separate-schema.md`에 있다.

---

## 📑 목차

1. [배경 — 무슨 문제였나](#1-배경--무슨-문제였나)
2. [ddl-auto 값 5가지](#2-ddl-auto-값-5가지)
3. [원인 — 설정이 두 곳에 있었다](#3-원인--설정이-두-곳에-있었다)
4. [해결 — update로 바꾸되, 왜 임시방편인가](#4-해결--update로-바꾸되-왜-임시방편인가)
5. [장기 방향 — validate + 마이그레이션 도구](#5-장기-방향--validate--마이그레이션-도구)
6. [테스트로 검증하기](#6-테스트로-검증하기)
7. [수정 전/후 비교](#7-수정-전후-비교)
8. [✅ 이해도 점검 체크리스트](#8--이해도-점검-체크리스트)

---

## 1. 배경 — 무슨 문제였나

- `application.yaml`의 `ddl-auto`가 `create`였다. 주석에는 "create → update로 변경 (데이터 보존)"이라고 적혀 있었지만 **값은 `create` 그대로**였다.
- 앱을 재기동할 때마다 회원, 상품, 주문, 상태 이력이 전부 사라지고 `DataInitializer`가 `admin`, `user1`, 샘플 상품 4개만 다시 넣었다.
- 실제로 부하 테스트로 약 2만 건이 쌓여 있던 로컬 DB를 나중에 확인했더니 사용자 2건뿐이었다. 테이블 생성 시각은 그날 새벽으로 찍혀 있었다 (앱 재기동으로 재생성된 흔적).

> 💡 **주석과 값이 다르면 주석을 믿지 말고 값을 본다.** 이 문제는 "바꾸려다 반영이 안 된" 흔적 때문에 오래 방치됐다.

## 2. ddl-auto 값 5가지

`ddl-auto`는 앱이 시작될 때 Hibernate가 DB 스키마(테이블 구조)를 어떻게 다룰지 정한다.

| 값 | 시작할 때 동작 | 기존 데이터 | 어울리는 곳 |
|---|---|---|---|
| `create` | 기존 테이블을 **DROP**하고 새로 CREATE | **전부 삭제** | 학습, 초기 개발 |
| `create-drop` | `create`와 같고 종료할 때도 DROP | 전부 삭제 | 테스트(H2) |
| `update` | 엔티티와 다른 부분만 ALTER, 없는 테이블은 CREATE | 유지 | 임시방편 |
| `validate` | 엔티티와 스키마가 일치하는지 **검사만** 하고 다르면 기동 실패 | 유지 | 운영 |
| `none` | 아무것도 안 함 | 유지 | 마이그레이션 도구를 쓸 때 |

테스트 설정(`src/test/resources/application.yaml`)이 `create-drop`인 것은 **올바른 선택**이다. 테스트는 매번 깨끗한 H2 인메모리 DB에서 시작해야 하기 때문이다. 문제는 같은 값이 **운영 설정**에 있었다는 것이다.

## 3. 원인 — 설정이 두 곳에 있었다

| 위치 | 역할 |
|---|---|
| `application.yaml` `spring.jpa.hibernate.ddl-auto` | 로컬 실행의 기본값 |
| `docker-compose.yml` `SPRING_JPA_HIBERNATE_DDL_AUTO` | 도커 실행에서 위 값을 **환경변수로 덮어씀** (relaxed binding, `study/study_3.md` §8) |

두 곳 모두 `create`였다. 그래서 **한쪽만 고치면 다른 쪽에서 여전히 초기화된다.** 특히 도커는 `mysql_data` 볼륨에 데이터를 보존해 두어도, 앱 컨테이너가 (재)시작되는 순간 `create`가 테이블을 지워 버려서 볼륨의 의미가 사라진다.

## 4. 해결 — update로 바꾸되, 왜 임시방편인가

두 파일 모두 `create` → `update`로 바꿨다.

- `update`는 엔티티와 달라진 부분만 ALTER하고 데이터를 건드리지 않는다.
- `DataInitializer`는 `admin` 계정이 이미 있으면 건너뛰므로(`existsByUsername("admin")`) 재기동해도 초기 데이터가 **중복 생성되지 않는다.**

**그런데 `update`는 왜 임시방편인가**

| 한계 | 설명 |
|---|---|
| 삭제·이름 변경을 반영하지 않음 | 엔티티에서 컬럼을 지우거나 이름을 바꿔도 DB에는 옛 컬럼이 그대로 남는다 |
| 변경 이력이 남지 않음 | "언제, 어떤 DDL이 적용됐는지"를 알 수 없다. 환경마다 스키마가 조용히 달라질 수 있다 |
| 위험한 변경도 자동 적용 | 앱이 뜨면서 의도하지 않은 ALTER가 운영 DB에 실행될 수 있다 |

## 5. 장기 방향 — validate + 마이그레이션 도구

```
ddl-auto: validate           ← 앱은 스키마가 맞는지 "검사만" 한다 (다르면 기동 실패)
+ Flyway / Liquibase         ← 스키마 변경은 버전이 붙은 SQL 파일(V1__init.sql, V2__...)로 관리
```

- 스키마 변경이 **코드 리뷰 대상 파일**이 되고, 어떤 환경에 어디까지 적용됐는지 DB에 기록된다.
- 앱이 DB를 몰래 바꾸지 않으므로 운영에서 안전하다.
- 이 프로젝트는 아직 적용하지 않았다. 남은 과제로 `result/HANDOVER.md`에 적어 두었다.

## 6. 테스트로 검증하기

검증이 두 겹이다. 하나는 "설정 값"을 지키고, 다른 하나는 "실제로 데이터가 남는가"를 증명한다.

**① 설정 값 회귀 테스트 — `DdlAutoConfigTest`**

- `application.yaml`과 `docker-compose.yml`의 값이 `create`/`create-drop`이 아닌지, 서로 같은지 검사한다.
- 수정 전 설정으로 돌리면 값 검사 2건이 **실패(RED)**, 수정 후 3건 모두 통과(GREEN).
- 스프링 컨텍스트를 띄우지 않고 파일을 직접 읽는다. `src/test/resources/application.yaml`이 클래스패스에서 main 설정을 가려서, 컨텍스트로 읽으면 운영 설정이 아니라 테스트 설정(`create-drop`)이 읽히기 때문이다.

**② 실제 동작 검증 — 별도 스키마 + 표식 행**

| 단계 | `create` (수정 전) | `update` (수정 후) |
|---|---|---|
| 상품 5개(표식 1개 포함) | 5개 | 5개 |
| 재기동 후 | 표식 **0개**, 상품 4개 | 표식 **1개**, 상품 5개 |
| 로그의 `drop table` | **4회** | **0회** |

값 테스트만으로는 "설정이 update면 정말 데이터가 남는가"를 알 수 없다. 그래서 실제 MySQL에서 표식 행으로 재기동 전후를 비교했다. 왜 별도 스키마인지는 아래 7장과 process 문서를 본다.

## 7. 수정 전/후 비교

| 항목 | 수정 전 | 수정 후 |
|---|---|---|
| `application.yaml` | `create` (주석은 "update로 변경") | `update` + 이유·한계 주석 |
| `docker-compose.yml` | `create` | `update` |
| 재기동 시 데이터 | 전부 삭제 | 유지 |
| 설정 불일치 방지 | 없음 | `DdlAutoConfigTest`가 두 파일을 비교 |

**별도 스키마로 검증하는 원리**: MySQL에서 스키마와 데이터베이스는 같은 말이고, 앱은 JDBC URL의 DB 이름(`.../orderdb` vs `.../orderdb_verify`)이 가리키는 곳에만 접속한다. `ddl-auto`의 DROP/CREATE는 **접속한 DB 안에서만** 일어나므로, URL만 환경변수로 덮어쓰면 기존 DB는 건드리지 않고 같은 서버에서 검증할 수 있다. 단 접속 계정이 `root`라서 권한으로는 구분되지 않으므로, 실행 전후로 기존 DB의 상태(테이블 생성 시각, 행 수)를 비교해 건드리지 않았음을 증명해야 한다.

## 8. ✅ 이해도 점검 체크리스트

- [ ] `create`, `create-drop`, `update`, `validate`, `none`의 차이를 설명할 수 있는가?
- [ ] 테스트 설정의 `create-drop`은 괜찮은데 운영 설정의 `create`는 왜 문제인가?
- [ ] 도커에서 볼륨을 보존해도 `create`면 데이터가 사라지는 이유는?
- [ ] `application.yaml`과 `docker-compose.yml`을 **둘 다** 고쳐야 하는 이유는? (환경변수가 파일 값을 덮어쓴다)
- [ ] `update`가 임시방편인 이유 세 가지를 말할 수 있는가?
- [ ] `validate` + Flyway 조합이 운영에서 더 안전한 이유는?
- [ ] 같은 서버에서 URL만 바꿔 별도 스키마로 검증할 수 있는 원리를 설명할 수 있는가?
- [ ] 값 테스트(`DdlAutoConfigTest`)만으로 부족해서 표식 행 검증을 따로 한 이유는?

---

*(작업 과정과 겪은 실수는 `process/process_ddl-auto-verify-with-separate-schema.md`, 관련 코드는 `application.yaml`, `docker-compose.yml`, `DdlAutoConfigTest`.)*
