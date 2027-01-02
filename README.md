# OrderHubSystem

![CI](https://github.com/s13dm/OrderHubSystemDemo/actions/workflows/ci.yml/badge.svg)

Spring Boot 기반 주문 관리 시스템입니다. 기능을 만드는 것보다 **운영에서 깨지는 상황을 일부러 재현하고 고치는 과정**을 남기는 것이 목적입니다. 재고 동시성, 결제 멱등성, 로그인 잠금, 스키마 마이그레이션, 커넥션 풀 장애까지 단계별로 쌓았고, 모든 수정은 실패하는 테스트로 문제를 먼저 재현한 뒤 고쳤습니다.

![프로젝트 흐름도](result/project-flow.png)

## 화면

<p>
  <img src="result/screenshots/02-dashboard.png" alt="대시보드" width="49%">
  <img src="result/screenshots/03-order-list.png" alt="주문 목록" width="49%">
</p>

대시보드(주문 상태별 집계)와 주문 목록(상품명·기간·상태 검색). 학습용 더미 데이터로 캡처했습니다.

## 한눈에

| 항목 | 내용 |
|---|---|
| 기술 | Java 17, Spring Boot 4.1 (MVC, Data JPA, Security), Thymeleaf |
| DB | MySQL 8 (운영·도커), H2 (테스트), Flyway 마이그레이션 |
| 인프라 | Docker Compose, GitHub Actions CI, Actuator + Prometheus + Grafana |
| 테스트 | 229건 (JUnit, MockMvc, 실제 스레드 동시성 테스트) |
| 문서 | `study/` 개념 정리 31건, `process/` 작업 기록 24건 |

## 작업 방식

1. 가설과 실패 시나리오를 먼저 적는다
2. 문제를 재현하는 실패 테스트를 쓴다 (Red)
3. 수정한다 (Green)
4. 수정을 되돌리면 테스트가 다시 실패하는지 확인한다 (변이 확인)
5. 수정 전후를 비교하고, **직접 확인하지 못한 것**을 문서에 따로 적는다

## 주요 사례

| 사례 | 무엇이 문제였나 | 결과 | 문서 |
|---|---|---|---|
| 쿠폰 락 장기 점유 | `FOR UPDATE`를 쥔 채 느린 쿼리를 돌리면 요청이 한 줄로 섬 | 동시 8요청 230 → 36 → 16ms (3회 평균, H2) | [study](study/study_coupon-issue-lock-hold-time-and-atomic-update.md) |
| 커넥션 누수 → 풀 고갈 | 반환하지 않는 코드 하나가 무관한 기능까지 멈춤 | 재현 + 누수 위치 로그 + 알림 규칙 + 테스트 감시 | [study](study/study_connection-leak-and-pool-exhaustion.md) |
| 결제 저장과 주문 완료의 불일치 | 결제만 남고 주문은 대기중 | 한 트랜잭션으로 묶음, 동시 2요청에 결제 1건 | [study](study/study_payment-and-order-completion-atomicity.md) |
| 남의 멱등성 키 | 키 조회가 권한 검사보다 앞에 있었음 | 접근 검사를 앞으로, 키를 주문에 바인딩 | [study](study/study_idempotency-key-binding-to-order-and-access-check.md) |
| 로그인 잠금 | 폼 로그인에서 실패가 1회에 2번 기록됨 | 부모 AuthenticationManager의 중복 호출 원인 제거 | [study](study/study_login-lockout-and-spring-security-provider.md) |
| 간헐 실패 테스트 | 다른 테스트가 남긴 데이터 때문에 순서에 따라 실패 | 실행 순서 고정으로 3/3 재현 후 원인 수정 | [study](study/study_flaky-test-shared-db-leak-and-class-order.md) |
| Flyway baseline | baseline은 스키마가 같은지 검사하지 않음 | 실제 MySQL 두 경로로 확인, validate가 최종 방어선 | [study](study/study_flyway-schema-migration.md) |
| 가격 조작 | 클라이언트가 보낸 가격을 신뢰 | 검증 강화가 아니라 필드 제거 | [study](study/study_4.md) |
| N+1 | 주문 목록 조회 쿼리가 주문 수에 비례해 증가 | 4건 → 1건 (제거 시 재현) | [study](study/study_2.md) |

계층별로 사례를 눌러 보는 화면은 [`result/architecture-cases.html`](result/architecture-cases.html)입니다. GitHub에서는 소스로 보이므로 파일을 내려받아 브라우저로 열어 주세요(서버 없이 동작).

## 실행 방법

```bash
# 로컬 실행 (MySQL이 localhost:3306에 떠 있어야 함)
./gradlew bootRun

# 도커 (app + mysql)
docker compose up --build

# 관측 스택까지 (Prometheus 9090, Grafana 3000)
docker compose --profile monitoring up --build

# 테스트 (H2 사용, MySQL 불필요)
./gradlew test
```

- 앱 포트 `8082`, 초기 학습용 계정 `admin / admin123`, `user1 / user123`
- 스키마는 Flyway(`src/main/resources/db/migration`)가 만들고 Hibernate는 검사만 합니다

## 한계

- 쿠폰과 성능 수치는 **H2와 로컬 기준**이라 절대값이 아니라 방식 사이의 비율로 읽어야 합니다. 실제 MySQL(InnoDB)의 락 동작은 쿠폰 과제에서 확인하지 못했습니다.
- 결제는 가짜 PG(승인·거절·타임아웃 모드)이며 실제 PG 연동이 아닙니다.
- 낙관적 락 충돌률 부하 테스트는 스크립트만 있고 실행하지 않았습니다.
- Prometheus 알림이 실제로 발화하는지는 확인하지 못했습니다.

## 문서

- 처음 읽는다면 [`result/HANDOVER.md`](result/HANDOVER.md) (전체 진행 현황, 37단계)
- 개념 정리 [`study/`](study), 작업 기록 [`process/`](process), 포트폴리오 자료 [`result/portfolio-material.md`](result/portfolio-material.md)
