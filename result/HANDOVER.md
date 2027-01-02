# 📒 Handover — OrderHubSystemDemo 전체 진행 현황 정리

> 새 세션(또는 다른 사람)이 이 프로젝트를 이어받을 때 **이 문서 하나만 읽고 바로 작업을 시작**할 수 있도록,
> 지금까지의 기능 구현 · 학습 문서(`study/`) · 작업 기록(`process/`) · 남은 과제를 한 곳에 요약한 문서입니다.
> 자세한 내용은 각 섹션에 적힌 원본 문서를 참고하세요.
>
> 작성일: 2026-09-27 (최종 갱신: 2027-01-02)

---

## 📑 목차

1. [프로젝트 한 줄 요약 & 기술 스택](#1-프로젝트-한-줄-요약--기술-스택)
2. [실행 방법](#2-실행-방법)
3. [구현된 기능 타임라인](#3-구현된-기능-타임라인)
4. [코드 구조](#4-코드-구조)
5. [학습 문서 요약 (study/)](#5-학습-문서-요약-study)
6. [작업 기록 요약 (process/, result.md)](#6-작업-기록-요약-process-resultmd)
7. [테스트 현황](#7-테스트-현황)
8. [최근 세션 작업 내역](#8-최근-세션-작업-내역)
9. [남은 과제 / 알려진 이슈](#9-남은-과제--알려진-이슈)
10. [작업 규칙 (CLAUDE.md 요약)](#10-작업-규칙-claudemd-요약)

---

## 1. 프로젝트 한 줄 요약 & 기술 스택

**Spring Boot 기반 주문 관리 시스템** — 회원가입/로그인, 상품(재고) 관리, 주문 등록/상태 변경/취소,
상태 변경 이력(감사 로그)을 제공하는 학습용 웹 애플리케이션.
기능 구현 자체보다 **"왜 이렇게 설계하는가"를 TDD와 문서로 남기는 것**이 목적.

- **언어/프레임워크**: Java 17, Spring Boot 4.1.0 (Spring MVC, Spring Data JPA, Spring Security 6.x)
- **화면**: Thymeleaf + `thymeleaf-extras-springsecurity6` (블랙 테마 UI)
- **DB**: MySQL 8 (로컬/도커), **테스트는 H2 인메모리** (`src/test/resources/application.yaml`)
- **빌드**: Gradle (`./gradlew`)
- **배포**: Docker 멀티스테이지 빌드 + `docker-compose` (app + mysql)
- **부하 테스트**: k6 (`loadtest/register_load_test.js`), Python 대체 스크립트
- **포트**: 앱 `8082`, 도커 MySQL 호스트 포트 `3307`

---

## 2. 실행 방법

```bash
# 로컬 실행 (MySQL이 localhost:3306에 떠 있어야 함)
./gradlew bootRun

# 도커 실행 (app + mysql 함께)
docker compose up --build        # 종료: docker compose down (-v 붙이면 DB 볼륨까지 삭제)

# 테스트 (H2 사용, MySQL 불필요)
./gradlew test
```

- 초기 계정 (`DataInitializer`): `admin / admin123` (ADMIN), `user1 / user123` (USER)
- `ddl-auto: validate` + Flyway(`db/migration/V*.sql`) — 스키마는 마이그레이션이 만들고 Hibernate는 검사만 한다. 재기동해도 데이터 유지 (22단계). `application.yaml`과 `docker-compose.yml` 두 곳 모두 같은 값으로 맞출 것. 스키마를 바꾸려면 엔티티 수정 + **새 `V{n}__*.sql` 추가** (적용된 파일은 수정 금지)

---

## 3. 구현된 기능 타임라인

git 커밋 순서 기준 (오래된 것 → 최신).

- **1. 회원가입/로그인 (Spring Security, BCrypt, CSRF 기본 활성화)**
  - 관련 문서: study_1 §9
- **2. 주문 CRUD + 초기 데이터, 전체 소스 학습용 주석**
  - 관련 문서: study_1 §1~12, `OrderHubSystem.md`
- **3. 주문 상태 변경 이력(감사 로그) — `OrderStatusHistory`**
  - 관련 문서: study_1 §13
- **4. 재고 관리 — `Product` 도메인 추가, 주문 시 재고 차감 / 취소 시 복구**
  - 관련 문서: study_1 §14, study_2 §1~7
- **5. 낙관적 락 `@Version` + TDD (`@DataJpaTest` 불가 → `@SpringBootTest`+`EntityManager`로 재작성)**
  - 관련 문서: study_1 §15, study_2 §8~10
- **6. 회원가입 20,000건 부하 테스트 (k6)**
  - 관련 문서: process_1, `result.md`
- **7. 상태 이력 조회 N+1 해결 (`@EntityGraph`, `JOIN FETCH`) + Hibernate Statistics로 쿼리 수 검증**
  - 관련 문서: study_1 §16, study_2 §11
- **8. 비관적 락 `findByIdForUpdate` + 진짜 스레드 2개로 대기 시간 검증**
  - 관련 문서: study_1 §17, study_2 §12
- **9. Docker 로컬 배포 구성 (+ MySQL 8 Public Key Retrieval 에러 수정)**
  - 관련 문서: study_3
- **10. **가격 조작(Price Tampering) 취약점 수정** — DTO에서 `price` 제거, 서버가 `product.getPrice()` 사용**
  - 관련 문서: study_4
- **11. OrderService 리팩터링 + 중복 취소 버그 수정 (PR #21)**
  - 관련 문서: study_20260927 §2~3
- **12. 낙관적 락 충돌 시 500 대신 안내 메시지 (생성/상태 변경/취소, PR #27) — 자동 재시도는 의도적으로 미적용**
  - 관련 문서: study_20260927 §4
- **13. 프론트/백엔드 분리 0~1단계: API 명세 확정, 공통 예외 처리(`@RestControllerAdvice`), `/api/**` Security 체인(401/403 JSON), CSRF 쿠키, `GET /api/auth/me` (PR #31, #32)**
  - 관련 문서: study_20260927_2, study_20260927_2 §8
- **14. 프론트/백엔드 분리 2단계: 인증/상품/주문/대시보드 REST API 전체 구현, 세션 고정 방어, N+1 해결(변이 확인 포함) (PR #33~#36)**
  - 관련 문서: study_20260927_3~6
- **15. 결제 승인 시뮬레이션 + 멱등성(Idempotency-Key) — `payment` 도메인 추가, REQUIRES_NEW 트랜잭션 분리, DB unique 제약으로 동시 요청 방어**
  - 관련 문서: study_payment-approval-idempotency, process_payment-approval-idempotency
- **16. 주문 상태 머신 — 종료 상태(COMPLETED/CANCELLED) 전이 가드 (관리자용 `updateStatus()`, PR #55)**
  - 관련 문서: `study/study_order-status-transition-guard.md`, `process/process_order-status-transition-guard.md`
- **17. React 프론트(`front/`) 제거 + 코드 주석의 React/프론트 언급 정리 (REST API `/api/**`는 유지)**
  - 관련 문서: 이 문서 8장 14단계
- **18. 회원가입 비밀번호 정책 — 8자 이상 + 72바이트(BCrypt 한계) 이하, 화면·API 공통 적용**
  - 관련 문서: `study/study_password-policy-and-bcrypt-72-byte-limit.md`
- **19. 로그인 실패 횟수 제한 — 5회 연속 실패 시 15분 잠금(계정 기준, DB 저장), 화면 폼·JSON 로그인 공통 적용**
  - 관련 문서: `study/study_login-lockout-and-spring-security-provider.md`
- **20. 결제 저장 + 주문 완료 처리를 한 트랜잭션으로 묶음 — 완료 처리 실패 시 "결제만 남는" 불일치 제거**
  - 관련 문서: `study/study_payment-and-order-completion-atomicity.md`
- **21. 멱등성 키를 주문·접근 권한에 묶음 — 접근 검사를 키 조회보다 먼저, 키는 처음 쓴 주문에만 유효**
  - 관련 문서: `study/study_idempotency-key-binding-to-order-and-access-check.md`
- **22. 주문 상태 머신 — `OrderStatus` 허용 전이표 하나로 updateStatus/cancel/결제 완료 3경로 통일, 화면 500·select 개선**
  - 관련 문서: `study/study_order-status-transition-table-in-enum.md`, `process/process_order-status-transition-table.md`
- **23. 로그아웃 GET 앵커 버그 수정, 유실 문서 복구, 주문 상세 종료 상태 select 숨김**
  - 관련 문서: 이 문서 8장 24~26단계
- **24. Flyway MySQL 실검증 완료 — 빈 DB·기존 DB(baseline+validate) 두 경로 모두 확인**
  - 관련 문서: 이 문서 8장 27~28단계, `study/study_flyway-schema-migration.md` §6-1·§6-2
- **25. 결제 거절·PG 타임아웃 처리 — `PENDING`/`APPROVED`/`FAILED`, 결과 확인 작업, 확인 중인 주문 보호**
  - 관련 문서: `study/study_payment-gateway-unknown-result.md`, `process/process_payment-gateway-failure-setup.md`

---

## 4. 코드 구조

```
src/main/java/demo/order_hub_system/
├── common/     api/(ApiErrorCode, ApiErrorResponse, ApiExceptionHandler, ApiFrameworkExceptionResolver, ApiErrorWriter), exception/(ResourceNotFoundException, DuplicateResourceException)
├── config/     ApiSecurityConfig(/api/** 체인, @Order(1)), ApiSecurityHandlers, SpaCsrfTokenRequestHandler, CsrfCookieFilter (+ AuthenticationManager/세션 보호 전략/로그아웃 설정), SecurityConfig(화면용, @Order(2)), PasswordEncoderConfig(순환참조 회피용 분리), DataInitializer
├── user/       User(Role: USER/ADMIN), UserService(UserDetailsService 구현), AuthController, DashboardController, AuthApiController(/api/auth/** REST), DashboardApiController(/api/dashboard REST), dto/(RegisterRequest, LoginRequest, UserResponse, DashboardResponse)
├── product/    Product(@Version, decreaseStock/increaseStock 도메인 메서드), ProductService, ProductRepository(findByIdForUpdate), ProductApiController(/api/products REST), dto/(ProductCreateRequest, ProductResponse)
├── order/      Order, OrderStatus, OrderStatusHistory, OrderService(completeAfterPayment 포함), OrderController, OrderApiController(/api/orders REST), dto/(OrderCreateRequest, OrderDetail, OrderResponse, OrderDetailResponse, OrderStatusChangeRequest)
└── payment/    Payment(order_id/idempotencyKey에 DB unique 제약), PaymentRepository, PaymentWriter(INSERT 전용, @Transactional REQUIRES_NEW), PaymentService(승인 멱등성 처리) — Thymeleaf 화면 전용(OrderController가 호출), /api/** 없음
```

- **의존 방향**: `order → product`, `order → user`, `product → user`, `payment → order`, `payment → user` (각 화살표의 대상 쪽은 출발 쪽의 존재를 모름 — 단방향)
- **권한 검사**: 서비스 계층에서 수동 검사 (`isAdmin()`, `validateOrderAccess()`). 화면의 `sec:authorize`는 UX용일 뿐
- **예외 → 화면**: 서비스가 `IllegalArgumentException`/`IllegalStateException`/`AccessDeniedException`을 던지고,
  컨트롤러가 catch해서 Flash Attribute(`errorMsg`)로 보여주는 PRG 패턴

---

## 5. 학습 문서 요약 (study/)

- **`study/study_1.md`**
  - 주제: **소스코드 문법** (18장)
  - 핵심 내용: Java(enum, Optional, Stream, Builder), Lombok, DI, MVC, JPA 매핑, 쿼리 메서드, Bean Validation, 트랜잭션/Dirty Checking, Security, PRG, Thymeleaf, 예외 처리, 감사 로그, 재고 도메인, 낙관적/비관적 락, N+1 코드
- **`study/study_2.md`**
  - 주제: **설계 방법론** (13장)
  - 핵심 내용: Rich vs Anemic Domain Model, Race Condition, 스냅샷/비정규화, 트랜잭션 전파(REQUIRED), 도메인 의존 방향, 권한 검사 위치, 재고 전략(즉시차감/예약/후차감), 락 심화, 의존성 디버깅 방법론(Gradle 오프라인 모드 함정), 영속성 컨텍스트(detach/merge), N+1 전략 비교, 데드락
- **`study/study_3.md`**
  - 주제: **Docker/배포** (12장)
  - 핵심 내용: 컨테이너 vs VM, 이미지 vs 컨테이너, 멀티스테이지 빌드, 레이어 캐싱, compose 서비스명 통신, 12-Factor 환경변수 설정, healthcheck + `service_healthy`, volume, 포트 매핑
- **`study/study_20260927.md`**
  - 주제: **리팩터링 · 중복 취소 버그 · 낙관적 락 충돌 처리** (7장)
  - 핵심 내용: 조회 묶기(`getOrderDetail`), 멱등하지 않은 상태 전이 버그, 안내/자동 재시도/비관적 락 비교와 안내 선택 이유, 예외를 컨트롤러에서 잡는 이유, `@MockitoBean` 테스트
- **`study/study_20260927_7.md`**
  - 주제: **React 프론트 골격 · fetch 래퍼로 세션/CSRF 재구현 · 취약점 수용 기준** (10장)
  - 핵심 내용: 브라우저 쪽 CSRF 구현, 401을 정상 상태로 다루기, client.ts와 라우터 분리, jsdom 테스트+변이 확인, 프록시 실증, npm audit 판단 기준
- **`study/study_20260927_6.md`**
  - 주제: **대시보드 API · 권한 검사가 없는 API 판단 기준 · 2단계 마무리** (7장)
  - 핵심 내용: 접근 차단 vs 표시 범위만 다름, Map을 그대로 응답에 담아도 되는 경우, role을 세션에서 꺼내는 이유(검사 vs 표시), 2단계 전체에서 반복된 패턴
- **`study/study_20260927_5.md`**
  - 주제: **주문 API · N+1 발견/해결/변이 확인 · 상세 응답 설계** (10장)
  - 핵심 내용: 스냅샷 필드 재사용, FK id는 공짜라는 사실, N+1 발견→해결→변이 확인, record 상속 불가와 평평한 구조, enum 역직렬화 실패가 400이 되는 경로, 중복 테스트를 넣지 않는 기준
- **`study/study_20260927_4.md`**
  - 주제: **상품 API · 응답 DTO 매핑 · 권한 검사 위치 · 데이터가 섞인 테스트** (8장)
  - 핵심 내용: 노출/비노출 필드 기준, 서비스 vs URL 권한 검사, 201과 Location 생략 이유, id/version 끼워넣기 무시, 위치 기반 테스트 검증의 함정
- **`study/study_20260927_3.md`**
  - 주제: **인증 API · 세션 고정 공격 · JSON 로그인 직접 구현** (9장)
  - 핵심 내용: formLogin이 자동으로 해주던 일, 세션 ID/CSRF 재발급, 사용자 열거 방지, role 끼워넣기 방지, 로그아웃 CSRF, 변이(mutation) 확인
- **`study/study_20260927_2.md`**
  - 주제: **REST API 설계 · 세션+CSRF+CORS · DTO 분리 · Contract-First** (8장)
  - 핵심 내용: HTTP 메서드/상태 코드 선택(401 vs 403, 400 vs 409), 에러 응답 설계, Double Submit Cookie, 프록시로 같은 origin 만들기, 엔티티 직접 반환 문제
- **`study/study_4.md`**
  - 주제: **보안 — 가격 조작** (11장)
  - 핵심 내용: 신뢰 경계(Trust Boundary), OWASP A04 Insecure Design / Parameter Tampering, Mass Assignment와 차이, "검증 강화가 아니라 필드 제거", MockMvc로 HTTP 레벨 공격 재현 테스트
- **`study/study_register-screen-flash-and-field-errors.md`**
  - 주제: **회원가입 화면 — 필드별 오류 재사용 · 일회성 플래시 메시지**
  - 핵심 내용: 클라이언트 쪽 재검증을 하지 않는 이유, `getFieldError()`로 필드별 오류를 한곳에서 찾기, 회원가입 성공→로그인 화면 1회성 성공 메시지 전달 구조
- **`study/study_order-list-search-by-name-and-date-range.md`**
  - 주제: **주문 목록 검색 — 선택적 조건 쿼리 · 상태 필터**
  - 핵심 내용: 여러 선택적 조건을 하나의 `@Query`로 묶는 방법, 잘못된 기간(시작일>종료일) 검증 위치, `updatable=false`가 테스트에 끼친 영향, "전체" 옵션이 빈 문자열로 와서 enum 바인딩이 깨지는 문제와 해결
- **`study/study_optimistic-lock-db-mechanism.md`**
  - 주제: **낙관적 락이 DB 레벨에서 실제로 일어나는 일 · k6 smoke 모드**
  - 핵심 내용: `@Version`은 평범한 컬럼일 뿐이라는 것, 조회→메모리 수정→커밋이 실제 `WHERE version=?` UPDATE로 바뀌는 과정, 두 트랜잭션 동시 진입 타임라인, "진짜 동시 덮어쓰기"가 물리적으로 불가능한 이유, `--env SMOKE=1`이 검증하는 범위
- **`study/study_payment-approval-idempotency.md`**
  - 주제: **결제 승인 멱등성(Idempotency)**
  - 핵심 내용: "확인 후 생성"의 TOCTOU 레이스 컨디션, 요청 범위(idempotencyKey)/리소스 범위(주문당 결제 1건) DB unique 제약으로 최종 방어, INSERT 실패를 "같은 재시도" vs "진짜 충돌"로 구분해 응답, `REQUIRES_NEW`로 트랜잭션을 분리하는 이유와 self-invocation 함정, 변이 확인으로 `UnexpectedRollbackException` 재현

- **`study/study_payment-gateway-unknown-result.md`**
  - 주제: **외부 결제의 "모름" 상태**
  - 핵심 내용: 타임아웃은 실패가 아니다, 기록 먼저 → 트랜잭션 밖 호출 → 확정, 생성 컬럼으로 조건부 unique, REPEATABLE READ에서의 잠금 조회

### 문서 전반에서 반복되는 핵심 원칙

1. **서버가 유일한 진실** — 가격·권한·재고처럼 서버만 판단해야 하는 값은 클라이언트 입력을 믿지 않는다
2. **규칙은 데이터 가까이** — 엔티티 혼자 판단 가능한 규칙(재고 음수 불가)은 엔티티 메서드로
3. **문제는 테스트로 증명** — 락/N+1/보안 모두 RED(문제 재현) → GREEN(수정 후 통과)로 회귀 테스트화
4. **기본은 LAZY, 필요한 곳만 fetch join** / **충돌 드물면 낙관적 락, 잦으면 비관적 락**
5. **프레임워크 편의 기능보다 표준 스펙이 오래 산다** (`@DataJpaTest` 대신 JPA `EntityManager`)

---

## 6. 작업 기록 요약 (process/, result.md)

### `process/process_1.md` — 회원가입 20,000건 부하 테스트 설계

- "20,000건 동시" = **총 20,000회를 동시 300개(VU)로 나눠 실행** (k6 `shared-iterations`)
- CSRF가 켜져 있으므로 매 요청 **GET으로 `_csrf` 토큰+세션 획득 → POST** 2단계 (안 하면 전부 403 → 서버 문제로 오진 위험)
- 매 요청 고유 username/email 생성, 실패 사유별 분류, smoke 모드(20건) 선행
- 실행 전 가설: BCrypt 연산 + HikariCP 풀(기본 10) 대기가 1차 병목

### `process/process_20260927.md`, `process/process_20260927_2.md` — 2026-09-27 작업 기록

- `process_20260927.md` : 가격 조작 취약점 수정 과정 (PR #23)
- `process_20260927_2.md` : HANDOVER 남은 과제를 PR 4개로 나눠 처리한 과정, 낙관적 락 처리 TDD, 의사결정 기록
- `process_20260927_3.md` : 프론트/백엔드 분리 0단계(API 계약 설계) 진행 과정과 의사결정
- `process_20260927_9.md` : 프론트/백엔드 분리 3단계(React 프론트 골격) — fetch 래퍼 설계, npm audit 대응, 실제 백엔드 연동 검증
- `process_20260927_8.md` : 프론트/백엔드 분리 2-4단계(대시보드 API) — 2단계 전체 요약과 반복된 패턴
- `process_20260927_7.md` : 프론트/백엔드 분리 2-3단계(주문 API) — N+1 발견·해결·변이 확인, 테스트 스크립트가 조용히 실패했던 사례
- `process_20260927_6.md` : 프론트/백엔드 분리 2-2단계(상품 API) — 서비스 권한 검사 유지 증명, 테스트 정렬 가정 오류와 수정
- `process_20260927_5.md` : 프론트/백엔드 분리 2-1단계(인증 API) — 세션 고정 방어 구현, 변이 확인, 의사결정
- `process_20260927_4.md` : 프론트/백엔드 분리 1단계(API 기반 장치) — 임시 컨트롤러 테스트 설계, 겪은 문제 3건과 원인

### 날짜 없이 영어 슬러그로 지은 최근 문서 (PR #40 이후 네이밍 규칙)

- `process/process_front-register-screen.md` : 3단계 첫 화면(회원가입) 구현 과정 — 진행 내용, 검증, 결정 사항, 남은 것
- `process/process_order-list-search.md` : 주문 목록 상품명/주문일 기간/상태 검색 기능 구현 과정 (PR #46, #49) — 배경, 진행, 검증, 결정 사항
- `process/process_order-conflict-load-test.md` : 주문 동시 생성 낙관적 락 충돌률 측정 설계 — 회원가입 부하 테스트 스크립트를 그대로 재사용할 수 없는 이유, 설계 결정, 실행 방법, 결과로 판단할 것 (실행은 보류 중)
- `process/process_payment-approval-idempotency.md` : 결제 승인 시뮬레이션 + 멱등성 구현 과정 — 범위를 좁힌 결정(항상 승인 성공, API 대신 화면 hidden input), TDD 순서, 동시성 테스트 설계와 변이 확인 결과

### `result.md` — 실행 결과 (#1, 2026-08-30, MacBook Air)

- **총 건수: 20,000**
  - VU: 300
  - 소요: 252.86초
  - TPS: ≈ 79건/초
  - 성공/실패: 20,000 / 0
  - 병목: **CPU 포화 (BCrypt)** — java 835% CPU, mysqld 5.6% → p95<3s 임계치 위반

- 검산: 79 TPS ÷ 8코어 ≈ BCrypt 1건당 약 100ms → 가설과 일치. HikariCP는 주 원인 아님(직접 측정은 안 함)
- **미실행 후속 실험**: VU 50/100으로 재실행, BCrypt strength 8로 비교, `Threads_connected`로 풀 포화 측정
- ~~재고 동시 갱신 시나리오 부하 테스트~~ → 스크립트 작성 완료(`loadtest/order_concurrency_test.js`, 아래 7단계), 실행만 남음

---

## 7. 테스트 현황

- **`ProductTest`**
  - 검증 내용: 재고 차감 검증(0 이하 수량, 재고 부족)
  - 방식: 순수 단위 테스트
- **`ProductOptimisticLockTest`**
  - 검증 내용: 동시 수정 시 `ObjectOptimisticLockingFailureException`
  - 방식: `em.clear()`로 단일 스레드 재현
- **`ProductPessimisticLockTest`**
  - 검증 내용: 두 번째 트랜잭션이 잠금 해제까지 대기(≥900ms), 최종 재고 5
  - 방식: 실제 스레드 2개 + 테스트 전용 헬퍼 빈
- **`OrderStatusHistoryNPlusOneTest`**
  - 검증 내용: 이력 조회 쿼리 수 == 1
  - 방식: Hibernate Statistics
- **`OrderListNPlusOneTest`**
  - 검증 내용: 관리자 전체 주문 목록(여러 사용자) 조회 쿼리 수 == 1 (`@EntityGraph` 제거 시 4건으로 재현되는 변이 확인 완료)
  - 방식: Hibernate Statistics
- **`OrderApiControllerTest`**
  - 검증 내용: 목록(USER 본인/ADMIN 전체) / 생성(가격 조작 무시, 재고 부족 409) / 상세(403/404) / 상태변경(403/잘못된 값 400) / 취소(중복 409, 완료 409)
  - 방식: MockMvc + 실제 Security 체인 + H2
- **`OrderPriceTamperingTest`**
  - 검증 내용: `price=1`을 끼워 보내도 실제 단가(50,000원) 저장
  - 방식: MockMvc + Security
- **`OrderServiceTest`**
  - 검증 내용: 주문+이력 함께 조회, 이미 취소된 주문 재취소 거부(재고 이중 복구 방지)
  - 방식: Mockito 단위 테스트
- **`OrderOptimisticLockHandlingTest`**
  - 검증 내용: 낙관적 락 충돌 예외 시 3개 엔드포인트가 500 대신 안내 메시지 전달 (PR #27)
  - 방식: MockMvc + `@MockitoBean OrderService`
- **`ApiExceptionHandlerTest`**
  - 검증 내용: 예외별 상태 코드/`code`/`message`, 405 JSON, 500 내부 정보 비노출
  - 방식: 실제 `GET /api/auth/me` + 서비스 `@MockitoBean`이 예외를 던지게 함
- **`ApiSecurityTest`**
  - 검증 내용: `/api/**` 401 JSON, CSRF 쿠키 발급(401에도), `me` 응답(비밀번호 비노출), CSRF 누락/불일치 403·통과, 기존 화면 리다이렉트 회귀
  - 방식: MockMvc + Security (실제 `/api/auth/me`)
- **`ServiceExceptionTypeTest`**
  - 검증 내용: 서비스가 `ResourceNotFoundException`/`DuplicateResourceException`을 던짐, `IllegalArgumentException` 하위 호환
  - 방식: `@SpringBootTest`
- **`AuthApiControllerTest`**
  - 검증 내용: 회원가입(BCrypt, 중복 409, 검증 실패, role 끼워넣기 무시) / 로그인(세션 유지, 401, 사용자 열거 방지, **세션 ID·CSRF 재발급**) / 로그아웃(세션 무효화) / 각 CSRF 403
  - 방식: MockMvc + 실제 Security 체인 + H2
- **`ProductApiControllerTest`**
  - 검증 내용: 목록(401, 이름순, 내부 필드 비노출) / 등록(ADMIN 201·저장, USER 403·미저장, **authority≠DB role → 403**, 중복 409, 검증 400, 재고 0 허용, id/version 무시, CSRF 403)
  - 방식: MockMvc + 실제 Security 체인 + H2
- **`DashboardApiControllerTest`**
  - 검증 내용: USER 본인 통계 / ADMIN 전체 통계 / 비로그인 401 (403 케이스 없음 - 접근 차단 API가 아님)
  - 방식: MockMvc + 실제 Security 체인 + H2
- **`OrderHubSystemApplicationTests`**
  - 검증 내용: 컨텍스트 로딩
  - 방식: H2
- **`PaymentServiceTest`**
  - 검증 내용: 같은 idempotencyKey 재요청 시 기존 Payment 그대로 반환(멱등), 다른 키로 이미 결제된 주문 재시도 시 충돌 예외, 취소/완료 주문 결제 거부, 정상 승인 시 `PaymentWriter.insertAndCompleteOrder` 호출(서비스가 완료 처리를 따로 호출하지 않음)
  - 방식: Mockito 단위 테스트
- **`PaymentIdempotencyConcurrencyTest`**
  - 검증 내용: 같은 idempotencyKey로 동시 요청 2건 → Payment 1건만 생성, 주문 COMPLETED 전이 1건만 기록 (REQUIRES_NEW 제거 시 `UnexpectedRollbackException`으로 실패하는 변이 확인 완료)
  - 방식: 실제 스레드 2개 + `CountDownLatch`
- **`PaymentOrderConsistencyTest`**
  - 검증 내용: 주문 완료 처리가 실패하면 결제도 롤백(결제 없음·주문 PENDING), 같은 키 재시도 시 결제 1건 + 주문 COMPLETED + 완료 이력 1건으로 복구 (수정 전 코드에서 실패함을 확인)
  - 방식: `@SpringBootTest` + `@MockitoSpyBean OrderService`, 트랜잭션 없이 커밋 후 직접 정리
- **`PaymentIdempotencyKeyBindingTest`**
  - 검증 내용: 남의 키로 권한 없는 주문 요청 → 접근 거부 / 같은 키를 다른 주문에 사용 → 거부, 그 주문은 미결제 / 같은 사용자·주문·키 재시도 → 기존 결제 반환 (앞의 둘은 수정 전 코드에서 실패함을 확인)
  - 방식: `@SpringBootTest`, 사용자 2명·주문 2건, 트랜잭션 없이 커밋 후 직접 정리
- **`OrderControllerPaymentTest`**
  - 검증 내용: 결제 승인 성공/이미 결제됨(409성)/타인 주문(403성) 3분기에서 500/403 대신 리다이렉트+Flash 메시지
  - 방식: MockMvc + `@MockitoBean PaymentService`

- **`OrderStatusTransitionTest`**
  - 검증 내용: 4×4=16개 전이 조합이 허용 전이표와 정확히 일치, 종료 상태, 화면 select 목록
  - 방식: 순수 단위 테스트
- **`OrderStatusChangeErrorHandlingTest`**
  - 검증 내용: 화면 상태 변경에서 전이표 위반 시 500 대신 리다이렉트 + `errorMsg` Flash
  - 방식: MockMvc + `@MockitoBean OrderService`
- (`OrderServiceTest`에 되돌리기 거부 / 정상 전이+이력 / 취소 주문 결제 완료 거부 3건 추가)

- 참고: Spring Boot 4.1.0에서는 `@DataJpaTest`/`@AutoConfigureMockMvc`를 쓸 수 없어서,
  `@SpringBootTest` + `EntityManager` / `MockMvcBuilders.webAppContextSetup().apply(springSecurity())`로 대체함
- **`AuthControllerLogoutTest`**
  - 검증 내용: POST 로그아웃 시 세션 종료, `GET /auth/logout` 404(백엔드는 그대로, 화면만 POST form으로 수정), 대시보드가 POST form으로 렌더링되는지 확인
  - 방식: MockMvc + 실제 Security 체인 + H2
- **`OrderDetailStatusSelectTest`**
  - 검증 내용: PENDING 주문은 상태 변경 select가 렌더링되고, COMPLETED/CANCELLED 주문은 select 대신 안내 문구만 보임
  - 방식: MockMvc + `@MockitoBean OrderService`/`PaymentService`
- **`OrderExpiryTest` / `OrderExpiryHistoryViewTest` / `OrderExpirySchedulerTest` / `OrderExpiryConfigTest`**
  - 검증 내용: 만료 대상 조건, 결제·중복 실행 경합, 실패 격리, 시스템 이력 표시, 주기 실행, 기본 꺼짐
  - 방식: SpringBootTest + H2 (경합은 실제 스레드)
- **`CouponIssueCorrectnessTest` / `CouponLockContentionTest`**
  - 검증 내용: 쿠폰 3방식(legacy/scoped/atomic) 모두 초과 발급·중복 발급 없음, 락 안의 느린 쿼리가 요청을 직렬화함을 비교(legacy 대비 scoped·atomic이 절반 미만)
  - 방식: SpringBootTest + H2, 실제 스레드, 커밋 후 직접 정리
- **`ConnectionLeakReproductionTest` / `HikariMonitoringConfigTest`**
  - 검증 내용: 커넥션 누수 → 풀 고갈 → 무관한 기능 실패 재현, 수정판 유지, 누수 감지 WARN 로그, 감시자(`ConnectionLeakGuard`), 운영 임계값·알림 규칙 지표 이름·compose 연결
  - 방식: SpringBootTest(작은 풀 3개), 파일 직접 읽기
- 전체 테스트: 212건 (2027-01-02 기준, 모두 통과)

**프론트(`front/`) 테스트** — `front/`가 2026-11-08에 제거되어 더 이상 없다 (`client.test.ts`, `fieldErrors.test.ts` 등 Vitest 테스트 포함). 과거 기록은 8장·`process/process_20260927_9.md` 참고

---

## 8. 최근 세션 작업 내역

아래는 2026-09-27 이후 이어진 주요 세션과 작업을 시간순으로 정리한 내용이다.

**1단계 — 리팩터링/문서 이동/HANDOVER (모두 main 머지 완료)**

- **#21**: OrderService 리팩터링(`findOrder`/`validateOrderAccess`/`isAdmin` 추출, `getOrderDetail()`, 재취소 시 `IllegalStateException`, `OrderServiceTest`), `study_1~4.md` → `study/`, `process_1.md` → `process/` 이동
- **#22**: `CLAUDE.md` 추가 (작업 규칙)
- **#23**: `process/process_20260927.md` (가격 조작 취약점 수정 과정)
- **#24**: `result/HANDOVER.md` 추가/정정 (PR 머지 상태 반영)

- ⚠️ #21의 `6bfb82d`에는 파일 이동(rename)과 코드 수정이 섞여 있음 — 이미 머지되어 이력만 덜 깔끔할 뿐 결과물엔 문제 없음

**2단계 — HANDOVER 남은 과제 처리 (PR 4개, 모두 main 머지 완료 — 상세: `process/process_20260927_2.md`)**

- **#25**
  - 브랜치: `claude/repo-cleanup`
  - 내용: `MOBILE_TEST.md` 삭제, `.gitignore`에 `tmp/`·`output/`·`deps.txt` 추가
- **#26**
  - 브랜치: `claude/fix-price-tampering-test`
  - 내용: `OrderPriceTamperingTest`를 테스트 사용자 기준 조회로 변경
- **#27**
  - 브랜치: `claude/optimistic-lock-handling`
  - 내용: 낙관적 락 충돌 안내 메시지 + `OrderOptimisticLockHandlingTest` (Red→Green)
- **#28**
  - 브랜치: `claude/docs-sync`
  - 내용: study_1/2 정정, `study_20260927.md`, `process_20260927_2.md`, `CLAUDE.md` 공백 변경, HANDOVER 갱신

**3단계 — 프론트/백엔드 분리 0~2단계: API 명세 설계 ~ 도메인별 REST API 전환 (PR #29~#36, 모두 main 머지 완료)**

상세 계획·결정 사항은 `result/idea.md`, API 명세는 `result/api-spec.md` 참고.

- **#29**
  - 브랜치: `claude/handover-update`
  - 내용: HANDOVER: PR #25~#28 머지 완료 반영
- **#30**
  - 브랜치: `claude/idea-frontend-separation`
  - 내용: `result/idea.md` 추가 — 프론트/백엔드 분리 아이디어와 단계별 계획
- **#31**
  - 브랜치: `claude/api-contract`
  - 내용: **0단계** API 계약 설계 — `result/api-spec.md`(명세 v0.1), `study_20260927_2.md`, `process_20260927_3.md`
- **#32**
  - 브랜치: `claude/api-foundation`
  - 내용: **1단계** `/api/**` 기반 장치 — 세분화 예외(`ResourceNotFoundException`/`DuplicateResourceException`), `@RestControllerAdvice`+프레임워크 예외 리졸버, `/api/**` Security 체인(401/403 JSON), CSRF 쿠키, 실제 `GET /api/auth/me`. *리뷰 반영: 처음엔 테스트 전용 임시 컨트롤러였으나 "버려질 코드/실제 동작 미검증" 지적을 받아 실제 엔드포인트 기반으로 재구성*
- **#33**
  - 브랜치: `claude/api-auth`
  - 내용: **2-1단계** 인증 API — 회원가입/로그인/로그아웃, **세션 ID·CSRF 토큰 재발급**(세션 고정 방어, 변이 확인), 사용자 열거 방지
- **#34**
  - 브랜치: `claude/api-products`
  - 내용: **2-2단계** 상품 API — `GET/POST /api/products`, 관리자 검사는 서비스에만 유지(URL 이중 방어 없음, DB role 기준 증명)
- **#35**
  - 브랜치: `claude/api-orders`
  - 내용: **2-3단계** 주문 API — 목록/생성/상세/상태변경/취소, `@EntityGraph`로 관리자 목록 N+1 해결(변이 확인)
- **#36**
  - 브랜치: `claude/api-dashboard`
  - 내용: **2-4단계** 대시보드 API — `GET /api/dashboard`. **2단계(도메인별 API 전환) 전체 완료**

- ⚠️ **머지 정책 변경**: `CLAUDE.md` Git 규칙이 "PR로 머지한다" → "PR을 생성한다(직접 메인 브랜치 머지 금지)"로 바뀌었다. #29~#35는 세션이 `gh pr merge`로 직접 머지했고, #36 PR을 만든 직후 사용자가 이 규칙을 명시적으로 확인해 줬다(#36은 세션이 머지하지 않았고, 확인 시점엔 이미 머지되어 있었다). **#37부터는 PR 생성까지만 하고 머지는 하지 않는다.**

- **#37**
  - 브랜치: `claude/handover-update-2`
  - 내용: HANDOVER: 프론트 분리 0~2단계(PR #29~36) 반영, 머지 정책 변경 기록

**4단계 — 프론트/백엔드 분리 3단계: React 프론트 골격 (PR #39, #40 — 모두 main 머지 완료)**

- **#39**
  - 브랜치: `claude/front-scaffold`
  - 내용: `front/`에 Vite + React + TypeScript 프로젝트 생성. `/api` 프록시(→ `localhost:8082`), fetch 래퍼(`src/api/client.ts` — 쿠키 전송, CSRF 헤더 자동 첨부, 에러 변환, 401 공통 처리), `AuthContext`(TanStack Query로 `/api/auth/me` 조회), `RequireAuth` 가드, 실제 동작하는 로그인 화면 + 대시보드 데이터를 보여주는 홈 화면, 주문/상품은 4단계용 placeholder
- **#40**
  - 브랜치: `claude/front-scaffold` (같은 브랜치에 이어서)
  - 내용: `CLAUDE.md` 수정 — **문서 네이밍 규칙 변경** (아래 참고), Git 규칙 표현 정리

- 단위 테스트 6건(`client.test.ts`) + 변이 확인(CSRF 헤더 첨부 코드를 빼면 실패하는지 확인)
- `npm audit` 대응: `react-router-dom` v6→v7 업그레이드(CVE 해소), `vite`/`vitest`/`esbuild`의 개발 서버 전용 취약점은 근거를 남기고 수용
- Docker로 백엔드를 최신 코드로 재빌드해 Vite 프록시 경유 로그인→대시보드 조회→로그아웃 전체 흐름을 curl로 실제 검증
- ✅ **`CLAUDE.md` 문서 네이밍 규칙 변경 (PR #40) — 확인 완료**: `study/`, `process/` 새 파일명은 날짜(`yyyymmdd`) 없이 **영어 한줄 요약**으로 짓는다 (예: `study_react-frontend-scaffold.md`). 사용자 확인: "아래의 방식을 따라 yyyymmdd는 무시해도 좋아." 기존에 만든 날짜 방식 문서(`study_20260927_2~7.md`, `process_20260927_2~9.md` 등)는 서로 참조가 많이 얽혀 있어 **그대로 유지**하고, 이 규칙은 **앞으로 새로 만드는 문서부터** 적용한다.

**세션 확인/테스트 관련 (코드 변경 없음)**

- 3단계 화면을 사용자가 직접 확인: `docker compose up --build` + `front/`에서 `npm run dev`로 실행 방법을 안내함.
- 프록시 `ECONNREFUSED` 오류는 백엔드 미기동이 원인이었고, 사용자가 직접 백엔드를 켜서 해결.
- **작업 습관 정정**: 세션이 화면 확인을 위해 개발 서버/컨테이너를 먼저 실행해줬으나, 사용자가 "실행하지 말고 방법만 알려달라"고 정정함 → 메모리에 저장(`prefers-manual-run-instructions`). 이후 "어떻게 실행해?" 같은 질문에는 명령어만 안내하고, 명시적 요청이 있을 때만 실행한다.

상세: `process/process_20260927_9.md`, 개념: `study/study_20260927_7.md`

**5단계 — 로컬 MySQL 접속 오류 수정 (PR #43)**

- **#43**
  - 브랜치: `claude/fix-local-mysql-public-key-retrieval`
  - 내용: `./gradlew bootRun`으로 로컬 실행 시 `Public Key Retrieval is not allowed`로 DB 커넥션이 실패하던 문제 수정 — `application.yaml`에 `allowPublicKeyRetrieval=true` 추가(도커 설정엔 이미 있었으나 로컬 설정에만 누락). `study/study_3.md`에 원인/해결 섹션(12장) 추가 + 11장 예시 코드를 실제 `docker-compose.yml`과 동기화

**⛔ 2026-10-04 결정: 프론트/백엔드 분리(React) 작업 중단, 화면 작업은 Thymeleaf로 복귀 (PR #45, main 반영 완료)**

- 상세 내용·이유·영향받는 로드맵은 9장 "⛔ 2026-10-03 결정" 참고
- ⚠️ **PR 운영 메모**: 이 결정은 원래 PR #44로 반영하려 했으나, 커밋을 추가로 푸시하기 전에 #44가 먼저 머지되어 내용이 누락됐다 — 같은 브랜치로 PR #45를 새로 열어 2026-10-04에 반영. (교훈: 같은 브랜치에 커밋을 이어서 쌓을 계획이면, 전부 푸시한 뒤에 머지를 요청해야 한다)

**6단계 — 주문 목록 상품명/주문일 기간 검색 (PR #46, main 반영 완료)**

- 위 결정에 따라 Thymeleaf `/orders` 화면에 추가한 첫 기능. `OrderRepository.search/searchByUser`(선택적 조건 `@Query`), `OrderService.searchOrdersForUser`, `OrderController.list` 쿼리 파라미터, 검색 폼(`templates/order/list.html`) 추가
- 상세: `process/process_order-list-search.md`, 개념: `study/study_order-list-search-by-name-and-date-range.md`
- **중요한 발견**: Thymeleaf 화면(주문 목록/생성/상세·취소, 상품 목록/등록, 대시보드)은 React 분리 작업 이전부터 이미 전부 구현되어 있었다. "4단계: 화면 구현" 로드맵은 React 기준이었고, Thymeleaf로 돌아온 지금은 **새로 만들 화면이 없고 기존 화면에 기능을 개선하는 작업만 남아 있다** (9장 로드맵은 PR #45에서 이미 정리됨)

**7단계 — 낙관적 락 충돌률 측정 도구 준비 (PR #47, main 반영 완료)**

- `study/study_20260927.md` §4에서 "충돌 빈도를 측정하기 전엔 자동 재시도/비관적 락으로 넘어가지 않는다"고 결정해뒀던 것의 실행. k6 스크립트(`loadtest/order_concurrency_test.js`)로 같은 상품에 동시 주문을 몰아넣어 낙관적 락 충돌률(%)을 측정하도록 준비함
- 사용자가 스크립트 작동 원리(`SMOKE` 모드, 낙관적 락이 DB에서 실제로 충돌을 감지하는 방식)를 질문해 `study/study_optimistic-lock-db-mechanism.md`로 정리함 — `@Version` 컬럼/변경 감지/`WHERE version=?` UPDATE/타임라인/DB 엔진의 짧은 행 잠금까지
- **⏸ 2026-10-04: 사용자 요청으로 실행 보류** — "우선 테스트는 냅두고 다른거부터 진행하자". `prefers-manual-run-instructions`에 따라 실행 자체는 원래도 사용자 몫이었지만, 지금은 **언제 재개할지도 보류 상태**. 재개 시: `k6 run --env SMOKE=1 loadtest/order_concurrency_test.js` → 본 실행 → 결과를 `result/order-concurrency-load-test-result.md`에 기록 → 그 결과로 A(현행 유지)/B(자동 재시도)/C(비관적 락) 판단 (`process/process_order-conflict-load-test.md`)

**8단계 — 주문 목록 상태별 필터 (PR #49, main 반영 완료)**

- 7단계(부하 테스트)는 보류하고 먼저 진행. 6단계 검색 기능에 상태 필터를 이어서 추가 — `OrderRepository.search/searchByUser`에 `status` 조건 추가, `OrderController.list`에 `status` 쿼리 파라미터, `templates/order/list.html`에 상태 `<select>`("전체" 포함)
- **함정**: `<select>`의 "전체" 옵션이 `status=`(빈 문자열)로 제출되는데 `@RequestParam OrderStatus`로 바로 받으면 Spring이 `Enum.valueOf(OrderStatus.class, "")`를 시도하다 바인딩 예외가 남 — `String`으로 받아 직접 null 변환하는 방식으로 해결(상품명과 같은 패턴)
- 테스트 3건 추가(상태 검색/전체/상품명+상태 조합) — `OrderListSearchTest` 총 8건, 전체 101건 통과
- 상세: `process/process_order-list-search.md`(갱신), 개념: `study/study_order-list-search-by-name-and-date-range.md` §5(신규)

**9단계 — 2026-10-27 백엔드·인프라 중심 학습 방향 논의 (구현 전)**

- 사용자 학습 방향을 프론트엔드가 아닌 **백엔드와 인프라 중심**으로 확정했다. 앞으로는 단순 CRUD 추가보다 운영 환경의 정합성·장애·확장 문제를 기능으로 재현하고, 테스트와 문서로 원인과 해결 과정을 학습한다.
- 가장 먼저 진행할 후보로 **결제 승인 시뮬레이션 + 멱등성(`Idempotency-Key`)**을 권장했다. 기존 주문·재고·트랜잭션·동시성 기능과 직접 연결되고, 이후 Outbox·메시지 큐·장애 복구·관측성으로 확장하기 좋기 때문이다.
- 아직 특정 기능의 구현 착수나 상세 설계는 확정하지 않았다. 다음 세션에서 첫 과제를 함께 선택한 뒤 기존 규칙대로 TDD(Red → Green), 한국어 상세 주석, `study/`·`process/` 문서화를 병행한다.
- 권장 학습 순서:
  1. Flyway 도입 및 `ddl-auto: create` 제거
  2. 주문 상태 머신과 허용 상태 전이 명시
  3. 결제 승인 시뮬레이션 및 멱등성 키
  4. 재고 예약·결제 만료·스케줄러와 다중 인스턴스 중복 실행 방지
  5. Transactional Outbox와 소비자 멱등성
  6. 외부 결제 장애 재현, Timeout·Retry·Circuit Breaker·보상 처리
  7. Actuator·Micrometer·Prometheus·Grafana 기반 관측성
  8. Redis 캐시·Rate Limit·분산 환경 실험
  9. GitHub Actions 기반 CI/CD, 이미지 빌드·배포·롤백
  10. 충분히 경계를 학습한 뒤 필요한 도메인만 서비스로 분리
- 추가 후보: Spring Batch 기반 대량 주문 CSV 처리, 실패 행 격리·재시작 가능한 Job, 로그인/주문 API Rate Limit, DLQ와 관리자 수동 재처리 기능.

**10단계 — 2026-10-27 백엔드·인프라 학습 방식 및 주제별 아이디어 정리 (코드 변경 없음, 문서만)**

- 세션 기능 범위 확인 후, 9단계 로드맵을 **어떤 방식으로 학습할지**를 구체화했다. 구현 착수는 아직 하지 않았다.
- **학습 방식**: 기능 구현보다 "운영에서 깨지는 상황을 일부러 재현하고 해결"하는 데 초점을 둔다.
  1. 문제 재현(실패하는 테스트/부하 스크립트, Red) → 2. 원인 관찰(로그·쿼리 수·메트릭) → 3. 최소 수정(Green) → 4. 변이 확인(수정을 되돌리면 다시 실패하는지) → 5. 대안 비교를 `study/`에 기록
  - 한 과제의 범위는 PR 1개(하루 이내)로 작게 잡는다.
- **주제별 아이디어**

  - **DB**
    - Flyway 도입(`ddl-auto: create` 제거) → 스키마 버전 관리
    - 주문 검색 인덱스 전후 `EXPLAIN` 비교 → 실행 계획, 인덱스 설계
  - **정합성**
    - 결제 승인 + `Idempotency-Key` → 멱등성
    - 주문 상태 머신 → 허용 상태 전이 명시
  - **동시성**
    - 재고 예약 + 만료 스케줄러 → 취소/만료 경쟁 조건, 다중 인스턴스 중복 실행(ShedLock 등)
  - **분산**
    - Transactional Outbox → 커밋/이벤트 발행 불일치, at-least-once, 소비자 멱등성
  - **장애 대응**
    - 느리거나 실패하는 가짜 결제 서버 → Timeout, Retry, Circuit Breaker, 보상 트랜잭션
  - **관측성**
    - Actuator + Prometheus + Grafana(docker-compose에 추가) → 지표 설계, HikariCP·JVM 지표
  - **성능**
    - Redis 캐시, Rate Limit → 캐시 무효화, 로그인 브루트포스 방어
  - **배포**
    - GitHub Actions CI, 이미지 빌드, 롤백 → CI/CD, 배포 전략
  - **대량 처리**
    - Spring Batch 주문 CSV 일괄 등록 → 실패 행 격리, 재시작 가능한 Job

- **추천 순서(수정본)**: Flyway → 상태 머신 → 결제+멱등성 → **관측성(이 시점에 도입해 이후 과제마다 측정·개선)** → 재고 예약+스케줄러 → Outbox → 장애 주입 → CI/CD·Redis → 서비스 분리(마지막). 9단계 순서와 달리 관측성을 앞당긴 이유: 보류 중인 낙관적 락 충돌률 측정을 지표와 함께 보기 위함.
- **학습 팁**: 측정 없이 최적화하지 않는다 / 가설을 먼저 적고 결과와 비교한다(부하 테스트 BCrypt 검산처럼) / 과제마다 실패 시나리오 체크리스트("서버가 중간에 죽으면? 요청이 두 번 오면? 외부가 응답하지 않으면?")를 둔다 / 인프라는 로컬 docker-compose에 MySQL→Redis→Prometheus→Grafana 순으로 하나씩 추가한다.

**11단계 — 결제 승인 시뮬레이션 + 멱등성(Idempotency-Key) 구현 (브랜치 `claude/payment-approval-idempotency`, PR 생성 예정)**

- 10단계 로드맵의 추천 시작점 중 사용자가 "결제 승인 시뮬레이션 + 멱등성"을 선택해 구현했다. 새 패키지 `payment`(`Payment` 엔티티, `PaymentRepository`, `PaymentWriter`, `PaymentService`) 추가, `OrderService.completeAfterPayment()`로 결제 승인 후 상태 전이를 위임, `OrderController`에 `POST /orders/{id}/payments` + `order/detail.html`에 결제 정보/액션 카드 추가
- **범위를 좁힌 결정**: 결제는 항상 승인 성공으로 시뮬레이션(실패/재시도/외부 PG 장애 재현은 로드맵 6번 항목으로 미룸, 그래서 `Payment`에 status enum 없음). `/api/**`는 건드리지 않고(React 트랙 중단 상태 유지), Idempotency-Key는 상세 페이지 렌더링 시 발급하는 hidden input으로 다룸(API 헤더 대신)
- **동시성 처리**: `Payment.idempotencyKey`/`Payment.order`에 DB unique 제약으로 최종 방어, INSERT를 `PaymentWriter.insert()`의 `@Transactional(REQUIRES_NEW)`로 분리해 제약 위반 시 바깥 트랜잭션이 오염되지 않게 함(self-invocation 함정 때문에 별도 빈으로 분리). 변이 확인으로 REQUIRES_NEW를 빼면 `UnexpectedRollbackException`으로 실제 실패하는 것을 확인
- 테스트 9건 추가(`PaymentServiceTest` 5, `PaymentIdempotencyConcurrencyTest` 1, `OrderControllerPaymentTest` 3) — 전체 110건 통과
- 상세: `process/process_payment-approval-idempotency.md`, 개념: `study/study_payment-approval-idempotency.md`

**12단계 — 2026-11-03 주문 상태 머신: 종료 상태 전이 가드 (코드+테스트+문서)**

- "간단한 개발 데모를 보여달라"는 요청에, 10단계 로드맵 2번("주문 상태 머신") 중 가장 작고 명확한 조각부터 구현했다.
- `cancel()`은 COMPLETED 주문의 취소를 막지만 관리자용 `updateStatus()`엔 같은 제약이 없어, 관리자가 COMPLETED/CANCELLED 주문을 다른 상태로 되돌릴 수 있던 버그를 발견 — `isTerminal()` 가드 추가로 차단, no-op(동일 상태 재설정)은 허용
- Red(실패 테스트 3건) → Green 순서로 진행, `./gradlew test` 전체 통과로 회귀 없음 확인
- **환경 이슈**: 이 컨테이너엔 JDK 21만 설치되어 있었고 프로젝트 toolchain은 17을 요구해 처음엔 빌드가 안 됐다 — `apt-get install openjdk-17-jdk-headless`로 해결(코드와 무관한 환경 문제). Gradle 의존성 다운로드 중 proxy `429` 일시 오류도 재시도로 해결
- 상세: `process/process_order-status-transition-guard.md`, 개념: `study/study_order-status-transition-guard.md`
- 전체 상태 전이표(예: PENDING→COMPLETED 직행 허용 여부)는 범위에 포함하지 않음 — 9장 참고
- (참고) 이 단계는 `main`의 11단계(결제 멱등성)보다 먼저 작업됐지만 머지 순서상 12단계로 번호를 매겼다. `main` 병합(충돌 해결) 시 11단계(결제) 뒤에 이어 붙였다

**13단계 — 2026-11-08 PR #55 ↔ `main` 병합 충돌 해결 (`result/HANDOVER.md`)**

- **상황**: PR #55(`claude/order-status-transition-guard`)가 `main`과 충돌(`CONFLICTING`). GitHub 충돌 편집기 화면 캡처로 요청받아, 로컬에서 `origin/main`을 PR 브랜치에 병합하는 방식으로 해결했다 (로컬엔 해당 브랜치가 없어 `origin/…`에서 새로 체크아웃)
- **원인**: PR #55와 PR #56(결제 멱등성, 먼저 머지됨)이 같은 시점(3장 14번 / 8장 10단계 로드맵 이후)에서 갈라져, 둘 다 HANDOVER.md의 **같은 위치**(3장 목록 끝 "15번", 8장 끝 "11단계")에 서로 다른 내용을 추가 → 충돌 마커 2곳. 코드(`OrderService.java`)는 서로 다른 메서드를 수정해 자동 병합됨
- **해결**: 두 내용을 모두 보존. 결제 멱등성 = 15번·11단계(main 우선), 상태 머신 가드 = **16번·12단계**로 재번호. 9장의 "11단계" 참조도 12단계로 정정. 병합 커밋 `902435b` push 후 PR #55 `MERGEABLE/CLEAN` 확인 → 사용자가 머지 완료(`main` `035a6b2`)
- **검증**: 전체 `./gradlew test` 113건 중 1건 실패 — `DashboardApiControllerTest."관리자는 전체 사용자의 주문 통계를 받는다"` (`$.stats.total` 기대 3, 실제 4). **`origin/main`(110건)에서도 동일하게 재현**되는 기존 문제이며 이번 병합과 무관. 단독 실행하면 통과하므로 테스트 간 데이터 오염으로 추정(원인 미확인)
- **참고 — 재발 방지**: "작업 끝 → HANDOVER.md 맨 끝에 추가" 규칙 때문에 브랜치를 동시에 여러 개 열면 이 파일에서 거의 매번 충돌한다. 브랜치를 오래 열어두지 않거나, 머지 직전에 `main`을 먼저 받아 HANDOVER.md만 마지막에 갱신하는 것이 좋다
- 학습 문서(`study/`·`process/`)는 이 단계에서 새로 만들지 않음 (개념적 신규 내용 없음, 단순 병합 충돌 해결)


**14단계 — 2026-11-08 React 프론트(`front/`) 제거 (브랜치 `claude/remove-react-front`)**

- **배경**: 2026-10-03 React 작업 중단 이후에도 `front/`가 남아 있어, 학습 대상이 아닌 코드가 섞여 프로젝트가 복잡해 보였다. 사용자 요청으로 정리
- **범위 결정 (사용자 선택)**: `front/`(추적 파일 23개) 삭제 + 남는 Java/테스트 코드 주석의 React·프론트 언급 정리. **REST API(`/api/**`), `ApiSecurityConfig`, API 테스트는 유지** — 이유: 낙관적 락 부하 테스트(`loadtest/order_concurrency_test.js`)가 `/api/orders`, `/api/auth/login` 등을 직접 호출하고, `RegisterRequest`·`CsrfCookieFilter` 등은 화면용 코드와 얽혀 있어 단순 삭제가 안 된다
- **주석 정리**: Java 19개 파일(컨트롤러 4, 보안 설정 4, DTO 3, 예외 처리 2, 테스트 6)에서 "React 프론트용" → "REST 클라이언트용", "프론트가" → "클라이언트가" 등으로 바꾸고, "프론트 분리가 끝날 때까지 그대로 두고" 같은 더 이상 맞지 않는 문장은 삭제. Spring Security 공식 "SPA 가이드"를 가리키는 기술 용어와 클래스명 `SpaCsrfTokenRequestHandler`는 그대로 둠
- **검증**: Gradle/Docker는 `front/`를 참조하지 않아 빌드 영향 없음. `./gradlew test` 전체 통과
- **의도적으로 남긴 것**: `study/`·`process/`·`result/api-spec.md`·`result/idea.md`의 React 관련 서술은 당시 작업 기록이라 수정하지 않음 (코드가 아닌 이력)
- **참고**: 이번 전체 실행에서는 지난번 실패하던 `DashboardApiControllerTest`가 통과했다 — 실행 순서에 따라 결과가 달라지는 테스트 격리 문제라는 추정과 일치(9장 항목은 유지)

**15단계 — 2026-11-08 회원가입 비밀번호 정책 (브랜치 `password-policy-20261108`)**

- **규칙 변경**: `CLAUDE.md`가 바뀌어 이 단계부터 브랜치 이름은 `작업-내용-날짜(YYYYMMDD)`, 코드 주석은 "브랜치 이름과 이유만 간단하게"로 작성한다 (커밋 `a035b07`). 세션 중에는 `main`을 pull한 뒤 `CLAUDE.md`를 다시 읽어 적용
- **정책 결정(사용자 선택)**: 최소 8자(기존 6자) / 문자 조합 검사 안 함 / 아이디 포함 검사 안 함. 최대 길이는 BCrypt 한계 때문에 **72바이트**(영문 72자, 한글 24자)로 추가
- **구현**: `RegisterRequest.password`에 `@Size(min = 8)` + 새 검증 애너테이션 `@MaxUtf8Bytes(72)`(`user/validation/`). 화면 회원가입과 API 회원가입이 같은 DTO를 쓰므로 양쪽에 적용. 회원가입 화면의 안내 문구도 실제 규칙과 일치시킴 (기존엔 "영문·숫자 조합 권장"이라 적었지만 미강제)
- **확인한 사실**: Spring Security 7.1.0 BCrypt는 `encode()`에 73바이트 이상을 주면 예외(`password cannot be more than 72 bytes`), `matches()`는 초과 입력을 잘라서 비교(true). 검증이 없으면 화면 폼에 영어 예외 메시지가 노출됨
- **TDD**: 테스트 8건 실패(Red) 확인 → 구현 → 통과. 변이 확인(바이트 계산을 글자 수로 바꾸면 한글 25자 테스트 실패) 후 원복
- **테스트 추가**: `RegisterRequestPasswordPolicyTest`(8), `AuthControllerPasswordPolicyTest`(2), `AuthApiControllerTest`(2 추가 + 기존 메시지 기대값 6자→8자)
- **적용하지 않은 곳**: 로그인 요청(기존 계정 보호), 시드 계정(`DataInitializer`가 인코더를 직접 호출해 검증을 거치지 않음 — `user123`은 7자)
- 개념: `study/study_password-policy-and-bcrypt-72-byte-limit.md`

**16단계 — 2026-11-08 로그인 실패 횟수 제한 (브랜치 `login-lockout-20261108`)**

- **정책 결정(사용자 선택)**: 5회 연속 실패 → 15분 잠금 / 계정 기준만 / DB 저장(`User.failedLoginAttempts`, `lockedUntil`) / 잠긴 계정에는 잠금 안내 표시
- **구현**: 화면 폼과 JSON 로그인이 같은 `DaoAuthenticationProvider` 빈을 쓰는 점을 이용해, 이를 상속한 `LoginAttemptAuthenticationProvider`(config/)에서 실패/성공을 한 번만 기록. 잠금은 `UserService`가 `.accountLocked(user.isLocked())`로 전달해 Spring Security가 **비밀번호 검사 전에** `LockedException`으로 차단. 기록은 `LoginAttemptService` + `UserRepository`의 원자적 UPDATE 4개
- **응답**: 화면은 `/auth/login?locked=true` + 잠금 안내 문구, API는 **423 `ACCOUNT_LOCKED`**(`ApiErrorCode`/`ApiExceptionHandler`에 추가). 없는 아이디에는 잠금 안내가 나가지 않음
- **겪은 문제 2건**: (1) 폼 경로에서 실패가 1회에 2번 기록됨 — 폼 체인의 부모 `AuthenticationManager`가 같은 Provider를 한 번 더 호출. `parentAuthenticationManager(null)`로 해결, `oneWrongLogin_countsExactlyOnce`로 고정. (2) 실패 횟수를 읽고 +1 저장하면 동시 요청에서 유실 → DB 원자적 UPDATE로 해결
- **TDD/검증**: Red 7건 → 구현 → 폼 경로 추가 실패 2건 발견·해결 → 전체 통과. 변이 확인 2종(동시성 테스트 3/3회 실패, `accountLocked` 제거 시 API·폼 테스트 실패) 후 원복
- **테스트 추가**: `LoginAttemptServiceTest`(5), `LoginAttemptConcurrencyTest`(1), `LoginLockoutApiTest`(4), `LoginLockoutFormTest`(5). 전체 140건 (기존 간헐 실패 1건 제외 통과)
- 개념: `study/study_login-lockout-and-spring-security-provider.md`

**17단계 — 2026-11-08 간헐 실패 테스트 수정 (브랜치 `fix-flaky-dashboard-test-20261108`)**

- **증상**: `DashboardApiControllerTest."관리자는 전체 사용자의 주문 통계를 받는다"`가 같은 코드로 통과·실패를 오감 (`$.stats.total` 기대 3, 실제 4). 단독 실행은 항상 통과
- **원인**: 관리자 통계는 `orderRepository.count()`(DB 전체 주문 수)를 세는데, `@Transactional`이 아닌 `PaymentIdempotencyConcurrencyTest`가 사용자·상품·주문·결제를 커밋한 채 정리하지 않아 같은 H2에 주문 1건이 남음. 이 테스트가 대시보드 테스트보다 먼저 실행될 때만 실패 (JUnit/Gradle은 클래스 순서를 보장하지 않음)
- **재현**: JUnit 클래스 순서를 이름순으로 고정(`JAVA_TOOL_OPTIONS='-Djunit.jupiter.testclass.order.default=org.junit.jupiter.api.ClassOrderer$ClassName'`)하면 결제 테스트(13번째)가 대시보드 테스트(22번째)보다 먼저 실행되어 **수정 전 3/3 실패**
- **수정**: 결제 동시성 테스트에 `@AfterEach` 정리(결제 → 이력 → 주문 → 상품/사용자 순)와 "종료 후 주문 수가 처음과 같은가" 검사 추가. 누수가 다시 생기면 피해자가 아니라 원인 테스트에서 바로 실패
- **검증**: 고정 순서 수정 후 통과(여러 번), 순서 고정 없이 5/5 통과. 변이 확인(주문 삭제 생략 시 결제 테스트 실패) 후 원복
- **하지 않은 것**: 대시보드 테스트를 "기준값 + 3"으로 바꾸는 방어 — 다른 테스트의 누수를 가려서 근본 원인 수정을 택함
- **겪은 환경 문제**: 검증 중 `build/classes`에 `…Test 2.class`, `order 3/` 같은 복사본이 수백 개 생겨 테스트가 실행되지 않음(iCloud 동기화 충돌로 추정). `/tmp` worktree에서 검증해 우회. 9장에 등록
- 개념: `study/study_flaky-test-shared-db-leak-and-class-order.md`

**18단계 — 2026-11-09 결제 저장 + 주문 완료 처리 원자화 (브랜치 `fix-payment-order-consistency-20261109`)**

- **계기**: 사용자가 "결제 멱등성이 대용량 서비스에서 쓰는 방식인지, 허점은 없는지" 질문 → 코드 점검에서 허점 5개 도출(코드 추론) → 가장 심각한 1번을 수정
- **문제**: 결제 INSERT(`REQUIRES_NEW`)가 먼저 커밋되고 주문 완료 처리는 바깥 트랜잭션에서 따로 실행 → 완료 처리 실패 시 "결제 있음 + 주문 PENDING"이 남고, 같은 키 재시도는 맨 앞 분기가 결제만 돌려줘 복구되지 않음
- **수정**: `PaymentWriter.insert()` → `insertAndCompleteOrder(orderId, key, user)`. 새 트랜잭션 안에서 주문을 id로 다시 조회하고(바깥 영속성 컨텍스트의 엔티티는 변경 감지가 안 됨) 결제 저장 + `orderService.completeAfterPayment`를 함께 실행. `PaymentService`는 이를 한 번 호출하고 unique 위반 catch는 유지
- **TDD**: `PaymentOrderConsistencyTest` 신규 — 수정 전 실패(Red) 확인 → 구현 → 통과. `PaymentServiceTest` 기대값 갱신. 전체 141건 통과, JUnit 클래스 순서 고정 실행도 통과
- **겪은 환경 문제**: 9장의 iCloud 복사본 문제가 이번에도 재발해 첫 실행이 실패 — `find build -depth -name '* [0-9]*' -exec rm -rf {} +` 후 재실행
- **고치지 않은 허점(9장 등록)**: 키가 사용자·주문에 안 묶임(권한 검사보다 앞선 early return), `REQUIRES_NEW` 커넥션 2개 점유, 넓은 `catch`, 안쪽 트랜잭션의 주문 상태 재검사 없음, 과거에 생긴 불일치 데이터 미복구
- 개념: `study/study_payment-and-order-completion-atomicity.md`

**19단계 — 2026-11-09 멱등성 키를 주문·접근 권한에 묶기 (브랜치 `bind-idempotency-key-to-order-20261109`)**

- **문제(코드로 확인, 테스트 2건이 수정 전 실패)**: `approve()` 맨 앞의 키 조회가 접근 권한 검사보다 먼저, 그리고 키가 어느 주문의 것인지 보지 않고 실행됨 → ① 남의 결제 키로 권한 없는 주문 요청해도 그 결제를 돌려받음 ② 같은 키를 다른 주문에 쓰면 예외 없이 성공처럼 보이는데 그 주문은 결제되지 않음
- **수정**: `orderService.getOrder`(접근 검사)를 키 조회 앞으로 이동. 기존 결제를 찾으면 `Payment.isForOrder(orderId)`로 같은 주문인지 확인하고 아니면 `IllegalStateException("다른 주문에 이미 사용된 멱등성 키입니다")`. 동시 요청 후 재조회 경로(`PaymentWriter.findByIdempotencyKey(key, orderId)`)도 같은 검사(REQUIRES_NEW 트랜잭션 안에서)
- **결정**: 사용자 바인딩은 접근 권한 검사로 얻고, `approvedBy`와의 정확한 일치까지는 요구하지 않음(관리자 승인 결제를 주문자가 재전송하는 정상 흐름을 막지 않기 위해). 비용: 재생 요청도 주문 조회 쿼리 1건 증가
- **TDD/검증**: `PaymentIdempotencyKeyBindingTest`(3) Red 2건 확인 → 구현 → 전체 144건 통과. 변이 확인(주문 불일치 검사 off → 해당 테스트 실패) 후 원복. `PaymentServiceTest` 재생 테스트는 "접근 검사 후 재생"으로 기대값 갱신
- **직접 테스트하지 못한 것**: 동시 요청 재조회 경로의 불일치 분기(결정적 재현 어려움)
- 개념: `study/study_idempotency-key-binding-to-order-and-access-check.md`

**20단계 — 2026-12-15 브랜치/문서 정리 (코드 변경 없음, 문서만)**

- 10장을 `AGENTS.md` 요약에서 현행 `CLAUDE.md` 요약으로 교체(브랜치 `작업-내용-날짜`, 주석은 브랜치명+이유만, 파일명은 영어 슬러그·날짜 없음). 목차 링크도 함께 수정
- 로컬 브랜치 정리 항목 확인: 클라우드 클론에는 대상 로컬 브랜치가 없어 삭제할 것이 없었음. `claude/fix-ddl-auto-create`(= 옛 `externalize-db-credentials` 작업)는 PR 없이 `main` 미반영임을 확인
- 원격 브랜치는 삭제하지 않음(사용자 판단)

**21단계 — 2026-12-15 `ddl-auto: create` → `update` 반영 (브랜치 `claude/admiring-maxwell-55xkre`) — 22단계에서 `validate`+Flyway로 대체됨**

- 2026-10-05에 `claude/fix-ddl-auto-create`에서 만들어 두고 PR 없이 방치됐던 수정을 `main` 기준으로 가져옴(`b5e32c4` cherry-pick + 학습/작업 문서 2건). `application.yaml`과 `docker-compose.yml` 모두 `update`
- 회귀 테스트 `DdlAutoConfigTest`(3건): 통과 확인 후, 값을 `create`로 되돌리면 2건 실패(변이 확인)함을 이 세션에서 재확인
- `update`는 컬럼 삭제/이름 변경을 반영하지 않는 임시방편 — 장기 과제는 `validate` + Flyway (9장)
- 로컬 MySQL 별도 스키마 실검증은 10월 작업에서 수행한 결과를 그대로 인용(이 세션에선 재실행 안 함). 문서: `study/study_ddl-auto-schema-management.md`, `process/process_ddl-auto-verify-with-separate-schema.md`

**22단계 — 2026-12-15 Flyway 도입 (브랜치 `claude/admiring-maxwell-55xkre`)**

- **왜**: `ddl-auto: update`는 컬럼 삭제/이름 변경을 반영하지 못하고 변경 이력이 없으며, 엔티티를 고치면 운영 DB가 기동 시 조용히 바뀐다. 스키마 변경도 코드처럼 리뷰·이력·재현이 가능해야 한다
- **구조**: `db/migration/V1__create_initial_schema.sql`(Hibernate가 생성한 DDL을 추출해 기준으로 삼음, enum은 네이티브 `ENUM`) + 운영 `ddl-auto: validate` + `baseline-on-migrate: true`/`baseline-version: 1`(기존 DB는 V1을 적용된 것으로 간주). 의존성은 `spring-boot-starter-flyway`, `flyway-mysql`
- **테스트 DB 전략 B안**: 테스트(H2, MySQL 모드)도 `create-drop` 대신 Flyway + `validate` → 매 테스트 실행이 V1과 엔티티 일치를 검증
- **TDD/검증**: Red(`missing table`) → V1 → 통과. 변이 확인(V1에서 `locked_until` 제거 → `missing column` 실패 후 원복). `FlywayConfigTest`(3), `FlywayMigrationTest`(2) 추가, 전체 152건 통과(클래스 순서 고정 실행도 통과)
- **⚠️ 미검증**: 실제 MySQL에서 V1 실행, 기존 `orderdb` baseline + `validate` 통과 여부(이 환경엔 MySQL/Docker 없음). 사용자 PC에서 확인 필요 — 9장 참고
- 개념: `study/study_flyway-schema-migration.md`, 과정: `process/process_flyway-baseline-setup.md`

**23단계 — 2026-12-19 주문 상태 머신: 허용 전이표 (브랜치 `order-status-state-machine-20261219`)**

- 12단계(종료 상태 가드)를 전체 전이표로 확장. `OrderStatus`에 표(`canTransitionTo`/`isTerminal`/`selectableStatuses`)를 두고 `OrderService.validateTransition`이 `updateStatus`·`cancel`·`completeAfterPayment` 3경로에서 같은 표를 본다
- 표: PENDING→PROCESSING/COMPLETED/CANCELLED, PROCESSING→COMPLETED/CANCELLED(PENDING 되돌리기 불가), 종료 상태는 이동 불가, 같은 상태는 no-op 허용. PENDING→COMPLETED 직행은 결제 승인 흐름 때문에 허용
- **함께 고친 것**: ① 취소된 주문이 `completeAfterPayment`로 COMPLETED가 되던 구멍(결제 후속 허점 ④의 상태 재검사 부분) ② 화면 상태 변경이 `IllegalStateException`에서 500이 나던 것 → Flash 메시지 ③ 상세 화면 select가 갈 수 없는 상태까지 보여주던 것
- TDD: Red(서비스 2·컨트롤러 1 실패, 전이표는 컴파일 실패) → Green, 변이 확인 2종(전이표에 되돌리기 추가 → 4건 실패 / 컨트롤러 catch 제거 → 1건 실패). 신규 8건, 전체 160건 통과
- **직접 확인 못 한 것**: 브라우저에서 select가 실제로 줄어드는지(템플릿 렌더링 미테스트), 결제와 취소의 동시 경합 재현
- ⚠️ PR #66(23단계 = Flyway MySQL 실검증)이 먼저 머지되면 이 파일의 같은 위치가 충돌한다 — 번호는 머지 순서에 맞춰 조정
- 개념: `study/study_order-status-transition-table-in-enum.md`, 과정: `process/process_order-status-transition-table.md`

**24단계 — 2026-12-19 로그아웃 GET 앵커 버그 수정 반영 + 브랜치 정리 (브랜치 `fix-logout-get-anchor-20261219`)**

- **발견 경위**: 사용하지 않는 로컬/원격 브랜치를 정리하던 중, `claude/payment-approval-idempotency` 브랜치(PR #56, 2026-11-07 merge)에 **PR 머지 이후 추가로 push된 커밋 3개**(`c3ede35`/`a8b371b`/`6208745`)가 main에 한 번도 반영되지 않은 채 origin에 남아 있는 것을 발견했다. 13단계에 기록된 "같은 브랜치에 커밋을 이어서 쌓으면, 먼저 머지되는 순간 이후 커밋이 누락된다"는 함정이 결제 멱등성 PR에서도 똑같이 발생한 사례
- **유실됐던 버그 수정**: 화면 6곳(`dashboard`, `order/list·create·detail`, `product/list·create`)의 로그아웃이 `<a th:href="@{/auth/logout}">`(GET 앵커)로 남아 있어 클릭 시 404였음 — `SecurityConfig`의 logout 필터는 POST만 매칭하는데 화면이 GET으로 요청해서 생긴 문제. 백엔드를 완화하지 않고 화면을 POST form으로 교체(기존 결제/취소 폼과 동일 패턴, CSRF는 `thymeleaf-extras-springsecurity6`가 자동 주입)
- **반영 방법**: 코드 수정 커밋(`c3ede35`)과 학습/문서 커밋(`a8b371b`)은 원래 커밋 그대로 새 브랜치에 cherry-pick. 다만 세 번째 커밋(`6208745`, 당시 HANDOVER "12단계" 갱신)은 그 사이 HANDOVER 구조가 완전히 바뀌어 그대로 적용할 수 없어, **이번 24단계 기록으로 새로 작성**함(원본 커밋은 cherry-pick하지 않음)
- **검증**: cherry-pick 두 건 모두 충돌 없이 적용됨. `AuthControllerLogoutTest`(3건) 단독 통과 확인 후 `./gradlew test` 전체 163건 통과(회귀 없음)
- **브랜치 정리**: main에 이미 merge된 로컬 브랜치 다수와, 이번에 origin에도 새 PR로 반영한 `claude/payment-approval-idempotency`를 포함해 사용 끝난 브랜치를 로컬/원격에서 정리함 (상세는 본 커밋 이후 작업 기록 참고)
- 개념 문서는 신규 작성하지 않음 (원본 문서 `study/study_logout-must-be-post-not-get.md`, `process/process_logout-post-form-fix.md`를 그대로 가져옴)

**25단계 — 2026-12-19 유실된 문서 2건 복구 (브랜치 `recover-lost-docs-20261219`, PR #69)**

- 24단계와 같은 브랜치 정리 중, **PR이 한 번도 만들어지지 않은 채 origin에만 남아 있던** 브랜치 2개에서 main에 없는 문서를 발견해 복구함 (이 항목은 PR #68·#69가 같은 자리에서 충돌해 병합 과정에서 한 번 누락됐다가 이번에 다시 기록함)
- `result/hook.md`(`claude/add-hook-doc` 브랜치) — "머지 전 질의 규칙": 머지는 되돌리기 어려운 작업이므로 항상 먼저 질의하고 명시적 승인 후에만 실행, 승인은 그 머지 1건에만 유효. `CLAUDE.md` 3장에 참조 연결(해당 브랜치의 다른 `CLAUDE.md` 변경분은 이후 세션에서 바뀐 현재 규칙과 충돌해 제외)
- `study/study_20261005.md`(`claude/study-tech-catalog` 브랜치) — 2026-10-05 시점 기술 역량 지도·문제 카탈로그 스냅샷 문서(과거 기록 그대로 보존)
- 코드 변경 없음(문서만)

**26단계 — 2026-12-19 주문 상세 화면: 종료 상태에서 의미 없는 상태 변경 select 숨김 (브랜치 `ui-order-status-select-20261219`)**

- **계기**: 23단계에서 "직접 확인 못 한 것"으로 남겨둔 "브라우저에서 select가 실제로 줄어드는지" 검증 요청에 대응. UI를 가볍게 손보고 싶다는 요청에 맞춰 선택
- **문제**: `order/detail.html`의 관리자용 "상태 변경" 폼은 주문 상태와 무관하게 항상 렌더링됐다. `OrderStatus.selectableStatuses()`는 종료 상태(COMPLETED/CANCELLED)에서 자기 자신 하나만 반환하므로, 완료·취소된 주문에서도 선택지 1개짜리 select + 버튼이 그대로 보여 관리자가 뭔가 바꿀 수 있는 것처럼 보였다(실제로는 같은 상태로의 no-op만 가능)
- **수정**: 결제 카드가 이미 쓰던 `order.status.isTerminal()` 분기와 같은 패턴으로, 종료 상태면 폼 대신 "종료된 주문(완료/취소)은 더 이상 상태를 변경할 수 없습니다." 안내 문구(`note-box`)만 보여주도록 변경
- **TDD**: `OrderDetailStatusSelectTest` 신규(PENDING/COMPLETED/CANCELLED 3건) — 수정 전 템플릿으로 COMPLETED/CANCELLED 2건 실패(Red) 확인 → 수정 후 3건 통과(Green) → `./gradlew test` 전체 166건 통과(회귀 없음)
- 개념 문서는 신규 작성하지 않음(기존 23단계 문서에 이미 전이표 배경이 설명되어 있고, 이번 변경은 그 UX 적용 범위를 넓힌 것)

**27단계 — 2026-12-15 Flyway MySQL Docker 실검증 1차 (PR #66, 기록 복원)**

- ⚠️ 이 항목은 실제로는 **2026-12-15**에 일어난 일이다. 23단계 각주에 적힌 대로, PR #66과 PR #67이 이 문서의 같은 위치를 두고 충돌했고 머지 과정에서 PR #66 쪽 기록이 빠졌다(25단계의 hook.md 복구와 같은 패턴). 오늘(2026-12-24) 작업을 정리하며 뒤늦게 복원함
- 21·22단계(H2 기준 Flyway 도입)에 이어, 사용자 PC Docker로 실제 MySQL 두 경로를 확인: ① 빈 DB(`docker compose down -v` → 재기동) → V1 정상 실행 ② 몇 달 전부터 남아 있던 기존 볼륨(`ddl-auto: update` 시절, 결제 기능 이전 스키마) → `baseline-on-migrate`는 성공 로그를 남겼지만 바로 뒤 Hibernate `validate`가 `missing table [payments]`로 기동을 막음
- **발견**: `baseline-on-migrate`는 "이 DB가 실제로 V1과 같은가"를 검사하지 않는다 — `flyway_schema_history`에 기록만 남길 뿐이고, 진짜 검증은 그 뒤에 오는 Hibernate `validate`가 최종 방어선이다
- 학습용 더미 볼륨이라 삭제 후 ①만 다시 성공 확인, 컨테이너 정리
- 개념: `study/study_flyway-schema-migration.md` §6-1, 과정: `process/process_flyway-baseline-setup.md` 5장

**28단계 — 2026-12-24 Flyway MySQL 실검증 마무리: 실제로 최신인 기존 DB에서 baseline+validate 통과 (코드 변경 없음, 검증+문서)**

- 27단계에서 못 다 한 것: "기존 DB가 뒤처지지 않고 실제로 V1과 일치할 때" baseline+validate가 **정상 통과**하는지는 그때 확인하지 못했다(쓴 볼륨이 이미 뒤처져 있었음)
- 이번엔 사용자의 실제 로컬 MySQL(포트 3306, `orderdb`, 사용자 2명 포함, `ddl-auto: update`로 오래 운영돼 Flyway 이력 테이블 없음)로 검증. 진행 전 `SHOW CREATE TABLE` 5개로 V1 SQL과 먼저 대조(컬럼 순서만 다름, 구조 동일)한 뒤 `./gradlew bootRun` → `Successfully baselined schema with version: 1` → `validate` 통과 → 정상 기동. 종료 후 `flyway_schema_history` 1행, `users`/`orders` 행 수 그대로임을 확인(데이터 손상 없음)
- 같은 세션에서 ① 빈 DB 경로(`docker compose down -v` → `up --build`)도 재확인 — `Successfully applied 1 migration` → 정상 기동
- 이로써 HANDOVER 9장의 "Flyway MySQL 실검증" 과제(① 빈 DB ② 기존 DB baseline+validate 통과) **양쪽 모두 완료**
- 코드 변경 없음(검증 + 문서만). 개념: `study/study_flyway-schema-migration.md` §6-2(신규)·§8, 과정: `process/process_flyway-baseline-setup.md` 6장(신규)

**29단계 — 2026-12-26 GitHub Actions CI (브랜치 `ci-github-actions-20261226`, PR #76)**

- PR·`main` push마다 JDK 17에서 `./gradlew test`, 실패 시 리포트 업로드. PR #76에서 통과 확인
- 테스트가 H2라 **MySQL 고유 동작은 CI가 검증하지 않는다**
- 개념: `study/study_github-actions-ci.md`, 과정: `process/process_github-actions-ci-setup.md`

**30단계 — 2026-12-26 결제 안정성 (브랜치 `payment-concurrency-hardening-20261226`, PR #77)**

- 결제 요청당 커넥션 2개 → 1개(`approve()`의 바깥 트랜잭션 제거), 결제·취소·관리자 상태 변경이 주문 행을 `FOR UPDATE`로 잠금, 멱등성 키 형식 검증, 원인 불명 제약 위반을 숨기지 않음
- H2 전체 테스트 + 실제 MySQL(확인용 스키마) 결제 테스트 통과. 부하 테스트는 미실행
- 개념: `study/study_payment-lock-and-connection-usage.md`, 과정: `process/process_payment-concurrency-hardening.md`

**31단계 — 2026-12-26 관측성 (브랜치 `observability-metrics-20261226`)**

- Actuator + Prometheus 지표를 관리 포트 9091(기본 127.0.0.1)로 분리, 업무 지표 4종, `docker compose --profile monitoring`에 Prometheus·Grafana(대시보드 8패널)
- **Prometheus·Grafana 컨테이너는 실행해 보지 않았다** (앱의 지표 출력과 compose 설정 문법만 확인)
- 개념: `study/study_observability-metrics.md`, 과정: `process/process_observability-metrics-setup.md`
- ⚠️ 29→30→31 순서로 쌓은 브랜치다. **#76 → #77 → 관측성 PR 순으로 머지**할 것

**32단계 — 2026-12-26 세션 인계 (코드 변경 없음)**

- **PR 상태**: #76(CI)·#77(결제 안정성)·#78(관측성) 모두 열림, CI 통과, 충돌 없음. **머지는 사용자가 직접** 한다(#76 → #77 → #78, merge commit — 쌓은 브랜치라 squash는 피할 것)
- #75(STATUS.md 정리)도 열려 있다. `result/STATUS.md`는 충돌을 피하려고 29~31단계를 반영하지 않았다
- **구성도**: `result/architecture.png`/`.svg`(시스템 구성 + 개발 흐름·주문 상태·결제 순서). 사용자 요청으로 **커밋하지 않고 로컬에만** 둔다
- 그 전 세션 정리: main 반영이 확인된 로컬 브랜치 14개 삭제(원격은 그대로)

**33단계 — 2026-12-26 미결제 주문 만료 (브랜치 `order-expiry-20261226`)**

- 기한(30분)이 지난 결제 없는 대기중 주문을 취소하고 재고를 반환. **기본 꺼짐**(`ORDER_EXPIRY_ENABLED=true`로 켬)
- 주문마다 별도 트랜잭션 + 행 잠금 + 상태 재확인 → 결제·중복 실행과 겹쳐도 한 번만 처리
- V2 마이그레이션: `order_status_history.changed_by` NULL 허용(시스템 처리), `orders(status, created_at)` 인덱스. **이 브랜치를 실행하면 로컬 `orderdb`에 적용된다**
- 전체 194건 통과, 실제 MySQL 확인용 스키마에서 관련 15건 통과. Docker 실행·부하 테스트는 안 함
- 개념: `study/study_unpaid-order-expiry.md`, 과정: `process/process_unpaid-order-expiry-setup.md`
- ⚠️ #78 브랜치 위에 쌓았다. **#76 → #77 → #78 → 이 PR 순서로 머지**

**34단계 — 2026-12-26 PR #75~#79 머지 완료 (문서만)**

- 사용자가 직접 머지. 합쳐진 `main`(`174897c`)에서 194건 통과, 브랜치에만 남은 커밋 없음. 로컬 작업 브랜치 4개 삭제(원격은 그대로)
- 29~33단계에 적힌 "머지 순서" 주의는 해소됨
- `result/STATUS.md`를 33단계까지 반영 (브랜치 `status-update-20261226`)
- 다음에 앱을 실행하면 로컬 `orderdb`에 V2 마이그레이션이 적용된다

**35단계 — 2026-12-27 결제 실패·PG 타임아웃 (브랜치 `payment-gateway-failure-20261227`)**

- 결제를 `PENDING` 저장 → PG 호출(트랜잭션 밖) → 확정으로 분리. 거절은 `FAILED`(새 키로 재결제), 타임아웃은 `PENDING`(취소·상태 변경·만료·추가 결제 차단), 30초마다 1분 넘은 `PENDING`을 PG에 조회해 확정
- 가짜 PG: `PAYMENT_GATEWAY_MODE=approve|decline|timeout-after-approval|timeout-before-request`
- V3 마이그레이션: `payments.status`, "실패가 아닌 결제 1건" unique, `approved_at` NULL 허용. **이 브랜치를 실행하면 로컬 `orderdb`에 적용된다**
- 바뀐 보장: 주문 완료 처리가 실패해도 결제 기록을 롤백하지 않고 `PENDING`으로 남긴다
- H2 전체 211건 통과, 실제 MySQL 확인용 스키마에서 결제·만료 테스트와 V3 적용 확인. 브라우저·Docker·부하 테스트는 안 함
- ⚠️ `status-update-20261226`(PR #80) 위에 쌓았다. **#80 → 이 PR 순서로 머지**

**36단계 — 2026-12-29 쿠폰 선착순 발급: 락 장기 점유 재현 → 개선 (브랜치 `claude/great-carson-4abiw9`)**

- **계기**: 사용자 실무 경험(쿠폰 발급 쿼리가 오래 걸려 `FOR UPDATE` 락이 길게 유지되어 후속 요청이 모두 대기)을 이 프로젝트에 **일반화해** 재현하고, "당시 수정 수준 → 한 단계 더"까지 숫자로 비교하는 과제. 포트폴리오 방향 논의 후 시작(재현만이 아니라 개선·비교까지 잇는 틀)
- **구현**: `V4__create_coupons.sql`(coupons, coupon_issues, `(coupon_id,user_id)` 유니크), `coupon` 패키지. `CouponService`에 `issueLegacy`(락+풀스캔, 장애 재현) / `issueScoped`(락+인덱스, 쿼리 수정) / `issue`(조건부 UPDATE+유니크 제약, 운영용). **UPDATE → INSERT 순서**(MySQL FK 공유 락 교착 회피 설계)
- **결과(H2, 동시 8개, 12만 행)**: legacy 213~243ms / scoped 30~43ms / atomic 15~19ms. legacy는 요청별 지연이 계단식으로 늘어 직렬화가 보임
- **TDD/검증**: 정합성 9건 + 경합 비교 1건, 변이 확인 2종(issue를 legacy로 바꿈 / 수량 조건 제거) 후 원복. 전체 204건 통과
- **직접 확인 못 한 것**: 실제 MySQL(InnoDB) 동작(FK 공유 락 교착, 락 대기 타임아웃, `EXPLAIN`), 지표 연동, API/화면 없음. **이 브랜치를 로컬 `orderdb`에 실행하면 V4가 적용된다**
- 환경: JDK 17 설치(`apt-get install openjdk-17-jdk-headless`), Gradle 429는 `--max-workers=1` 재시도로 해결
- 개념: `study/study_coupon-issue-lock-hold-time-and-atomic-update.md`, 과정: `process/process_coupon-lock-contention-improvement.md`

**37단계 — 2027-01-02 커넥션 미반환 → 풀 고갈 재현과 자동 알림 (브랜치 `claude/great-carson-4abiw9`, 36단계와 같은 브랜치·PR #82에 이어서)**

- **계기**: 포트폴리오 연결 과제 1순위. 실무 경험(DB 세션 초과로 서버 다운, 커넥션 미반환 코드가 원인)을 일반화해 재현하고, 코드 수정에서 멈추지 않고 "다음엔 시스템이 먼저 알리는" 장치까지 구축
- **재현**: 테스트 소스에만 둔 누수 DAO(닫지 않음/예외 경로에서만 닫지 않음)로 풀 3개 고갈 → 무관한 `userRepository.count()`도 `Connection is not available`. 수정판(try-with-resources)은 90회 호출해도 유지
- **재발 방지 3종**: ① 운영 `leak-detection-threshold: 20000`(누수 코드 위치 WARN 로그) ② `monitoring/alerts.yml` 알림 규칙 3종(사용률 90%·대기·타임아웃) + 지표 이름을 실제 지표와 대조하는 테스트 ③ 테스트 감시자 `NoConnectionLeakExtension`(쿠폰 테스트 2개에 적용)
- **겪은 함정**: 변이 확인이 처음에 "성공"으로 나옴 — 설정 파일이 test 태스크 입력으로 선언되지 않아 UP-TO-DATE로 건너뜀 → `build.gradle`에 `inputs.dir('monitoring')`, `inputs.file('docker-compose.yml')` 추가. Hikari는 누수 감지 임계값 2초 미만이면 기능을 끔
- **TDD/검증**: 운영 설정 테스트 3건 Red 확인 → Green, 변이 확인 3종 후 원복. 전체 212건 통과
- **직접 확인 못 한 것**: Prometheus 실제 알림 발화·PromQL 문법, MySQL 세션 한도 동작. **compose를 monitoring 프로필로 띄우면 alerts.yml이 마운트된다**
- 개념: `study/study_connection-leak-and-pool-exhaustion.md`, 과정: `process/process_connection-leak-pool-exhaustion.md`
- **main 병합(2027-01-02)**: main의 35단계(결제 PG 장애)가 `V3__add_payment_status.sql`을 먼저 썼으므로 쿠폰 마이그레이션을 `V4__create_coupons.sql`로 바꿨다(같은 버전이 둘이면 Flyway가 기동 시 실패). HANDOVER 단계 번호는 main 기준 34·35 뒤에 쿠폰 36, 커넥션 37로 정리. 병합 후 전체 229건 통과

---

## 9. 남은 과제 / 알려진 이슈

**작업 관련**
- [x] ~~PR #25~#28 머지~~ (모두 완료)
- [x] ~~PR #55 머지~~ (2026-11-08 완료, `main` 머지 커밋 `035a6b2`). 다만 같은 날 늦게 push한 핸드오버 커밋은 머지 시점에 PR에 들어가지 못해 이 PR(`claude/handover-update-5`)로 따로 반영했다 — **머지 전에 push 반영 여부를 확인할 것**
- [x] ~~머지 후 로컬 브랜치 정리: `claude/order-status-transition-guard`, `claude/handover-update-5`~~ — 2026-12-15 확인: 클라우드 세션 클론에는 해당 로컬 브랜치가 없음(로컬 PC에서만 `git branch -d` 필요). 원격 브랜치는 PR #55 머지 완료 상태이나 삭제는 사용자 판단으로 남김
- [x] ~~`ddl-auto: create`로 재기동 시 데이터 초기화~~ — 21단계에서 `main` 반영(PR 머지 후 완료). 단 `update`는 임시방편이라 장기 과제는 `validate` + Flyway (`study/study_ddl-auto-schema-management.md`)
- [x] ~~사용하지 않는 로컬/원격 브랜치 정리~~ — 2026-12-19, 24~26단계와 같은 세션에서 완료. merge된 브랜치 수십 개(로컬 24개 + 원격 46개)를 정리하는 과정에서 **PR 없이 origin에만 남아 있던 브랜치 3개**(`claude/payment-approval-idempotency`, `claude/add-hook-doc`, `claude/study-tech-catalog`)를 발견, 가치 있는 내용만 선별해 PR #68·#69로 복구한 뒤 모두 삭제. 지금은 로컬·원격 모두 `main`만 남은 상태 — 앞으로 작업이 끝난 브랜치는 merge 직후 정리하면 이런 유실을 막을 수 있다

**코드 관련**
- [ ] 로그인 잠금 후속: IP 기준 제한 없음(한 IP가 여러 아이디를 순회하는 공격은 못 막음), 한도·시간이 코드 상수(`LoginAttemptService`), **관리자 수동 잠금 해제 없음 — `admin` 계정도 15분 잠길 수 있음**, 잠금/해제 이력 미기록 (`study/study_login-lockout-and-spring-security-provider.md` 9장)
- [ ] 비밀번호: 기존 사용자의 약한 비밀번호(시드 `user123` 7자 등)는 그대로다 — 강제 변경/재설정 흐름 없음. 로그인 시 `matches()`가 72바이트 초과 입력을 잘라 비교하는 BCrypt 특성은 미조치. 비밀번호 변경 기능이 생기면 같은 규칙(`@MaxUtf8Bytes`, 최소 8자) 재사용 (`study/study_password-policy-and-bcrypt-72-byte-limit.md` 7장)
- [x] ~~기존 실패 테스트 `DashboardApiControllerTest`(관리자 통계 간헐 실패)~~ — 17단계에서 해결 (원인: `PaymentIdempotencyConcurrencyTest`가 커밋한 주문을 정리하지 않음. `study/study_flaky-test-shared-db-leak-and-class-order.md`)
- [ ] "DB 전체 개수"를 단언하는 다른 테스트가 있는지 점검 (현재는 대시보드 관리자 테스트만 확인). `@Transactional` 없이 커밋하는 새 테스트는 정리 + 개수 확인 패턴을 따를 것
- [ ] **프로젝트 폴더가 `~/Documents`(iCloud 동기화 대상)에 있어 `build/`에 `… 2.class` 같은 복사본이 생겨 테스트가 아예 실행되지 않을 수 있다** (추정 원인: 동기화 충돌 복사본, 주체는 미확인). 임시 대응: 복사본 삭제 또는 `/tmp` 등에서 검증. 근본 대응: 폴더를 동기화 밖으로 이동하거나 `build/` 제외
- [x] ~~주문 상태 머신 전체 전이표~~ — 23단계에서 `OrderStatus` 전이표로 완료. ~~브라우저에서 select가 실제로 줄어드는지~~ — 26단계에서 렌더링 테스트로 확인(종료 상태는 select 자체를 숨기도록 수정). 남은 것: 결제·취소 경합 테스트는 30단계에서 추가. 전이 규칙이 늘면 경로별 허용 표 검토 (`study/study_order-status-transition-table-in-enum.md` 6장)
- [ ] 낙관적 락 충돌 처리는 **안내 메시지만** 적용됨. 충돌 빈도 측정 도구(`loadtest/order_concurrency_test.js`)는 준비되었으나 **사용자 요청으로 실행 보류 중**(2026-10-04) — 재개 시 충돌률을 보고 자동 재시도(새 트랜잭션·멱등성 고려) 또는 비관적 락(`findByIdForUpdate`) 전환 여부를 판단 (`study/study_20260927.md` §4, `study/study_optimistic-lock-db-mechanism.md`, `process/process_order-conflict-load-test.md`)

**백엔드·인프라 학습 로드맵 (2026-10-27 논의, 11단계에서 결제+멱등성 구현 완료)**
- [x] ~~결제 승인 시뮬레이션 + 멱등성~~ — 11단계에서 구현 완료 (`payment` 도메인, DB unique 제약 + REQUIRES_NEW, 테스트 9건)
- [ ] 결제 후속: ①②③④ 해결(19·23·30단계). 남은 것: ⑤ 이미 생긴 "결제 있음 + 주문 PENDING" 데이터 복구, 주문 잠금 대기 초과 시 안내, 동시 결제 부하 테스트
- [x] ~~결제 승인 실패·외부 PG 장애 재현(로드맵 6번)~~ — 35단계
- [ ] PG 후속: 실패 확정 뒤 승인이 온 경우의 환불 절차, 오래 남은 `PENDING`의 관리자 수동 확정·경보, 실제 PG 연동 시 호출 타임아웃 설정과 웹훅
- [x] ~~Flyway 기반 스키마 관리~~ — 22단계에서 도입(H2 검증), 27·28단계에서 MySQL 실검증까지 완료
- [x] ~~Flyway MySQL 실검증(사용자 PC)~~ — ① 빈 DB V1 실행(27·28단계) ② 기존 `orderdb` baseline+validate 통과(28단계, 2026-12-24) 둘 다 확인. 27단계에서는 뒤처진 볼륨이라 validate가 불일치를 잡아내는 경로만 확인했었음
- [ ] Flyway 후속: 연습용 V2 마이그레이션, 이미 적용된 V1 수정 시 체크섬 오류 관찰, Testcontainers MySQL 테스트(C안), enum을 `ENUM` 대신 VARCHAR로 바꿀지 판단
- [x] ~~관측성(Actuator·Prometheus·Grafana)~~ — 31단계
- [ ] **사용자 PC에서 확인**: `docker compose --profile monitoring up --build` → Grafana(localhost:3000) 대시보드
- [ ] CI 후속: 브랜치 보호 규칙(저장소 설정, 사용자 몫), Testcontainers MySQL
- [x] ~~재고 예약+만료 스케줄러~~ — 33단계
- [ ] 만료 후속: 화면에 결제 기한 표시, 기능을 켜기 전에 기존 대기중 주문 확인, 서버가 많아지면 `SKIP LOCKED`/분산 락 검토
- [ ] **커넥션 후속(37단계)**: Prometheus 실발화 확인(사용자 PC: `docker compose --profile monitoring up`), 감시자를 다른 커밋형 테스트에 확대, Grafana에 풀 패널 추가, open-in-view와 커넥션 점유 관계 검토
- [ ] **쿠폰 후속(36단계)**: MySQL 실측(`EXPLAIN`, FK 공유 락 교착 재현 시도, 락 대기 타임아웃), 발급 성공/소진/중복 지표, 발급 API/화면, Redis 선차감 등 대규모 대안 비교
- [ ] **포트폴리오 연결 과제(우선순위순)**: ① ~~커넥션 미반환 → 풀 고갈 재현 + `leakDetectionThreshold`·풀 대기 알림~~ (37단계 완료) ② 정산 청구 파일 배치(청크·실패 행 격리·재시작·건수/금액 대사) ③ 분개 공통 모듈 + Outbox ④ 관리자 수동 잠금 해제·감사 로그. 모두 "재현 → 실무식 수정 → 한 단계 더 → 비교표" 틀로 진행. 회사 코드·내부 정보는 쓰지 않고 일반화한 시나리오로만
- [ ] 다음 학습 과제 후보: 낙관적 락 부하 테스트를 지표와 함께 실행(2026-10-04 사용자 요청으로 보류 중), Outbox
- [ ] 학습 방식(10단계)에 따라 과제마다 **실패 시나리오 체크리스트와 가설**을 먼저 작성하고, 관측성은 다음 과제 이후 도입해 낙관적 락 충돌률 측정과 연결한다.
- [ ] 재고 예약 과제를 선택하면 예약 만료와 주문 취소가 동시에 실행되는 경쟁 조건, 여러 서버에서 스케줄러가 중복 실행되는 문제까지 단계적으로 검증한다.
- [ ] Outbox 과제를 선택하면 DB 커밋과 이벤트 발행의 불일치, At-least-once 전달, 소비자 중복 처리와 재시도/DLQ를 학습 대상으로 삼는다.
- [ ] 관측성 과제에서는 주문 성공·실패, 낙관적 락 충돌, 결제 재시도, Outbox 적체, HikariCP/JVM 지표를 수집하고 부하 테스트 결과와 연결한다.
- [ ] 서비스 분리는 마지막 단계로 미룬다. 먼저 모놀리식 내부의 주문·결제·재고 경계와 실패 처리 방식을 충분히 검증한 뒤 분리 전후 복잡성을 비교한다.

**⛔ 2026-10-03 결정: 프론트/백엔드 분리(React) 작업 중단, 화면 작업은 Thymeleaf로 복귀**

- 사용자 결정: "리액트로 실행 안 하고 앞으로 타임리프에 수정하는 걸로 하자 — 리액트는 테스트하기 힘드네"
- **이유**: React 쪽 화면은 `npm run dev` 서버를 띄워 브라우저로 직접 확인해야 검증이 되는데, 기존 Thymeleaf 화면(서버 재시작만으로 바로 확인 가능)에 비해 테스트/검증 사이클이 번거로움
- **범위**: 아래 0~3단계(PR #29~#42)는 이미 main에 머지되어 있으므로 **코드는 그대로 둔다** (롤백/삭제하지 않음 — ※ 이후 2026-11-08에 `front/`는 삭제됨, 13·14단계 참고). 다만 **앞으로 새 화면 기능은 `front/`(React)에 추가하지 않고, 기존 Thymeleaf 컨트롤러/템플릿(`src/main/resources/templates/`, 화면용 `*Controller`)에 직접 구현한다.**
- 아래 4~6단계(화면 구현/배포 통합/Thymeleaf 제거)는 **더 이상 진행하지 않음** — 취소선으로 표시

**프론트/백엔드 분리 작업 이력 (중단됨, 기록용)** — 결정 사항과 단계별 계획은 `result/idea.md` 참고
- [x] 0단계 API 계약 설계 (PR #31): `result/api-spec.md`(명세 v0.1), `study/study_20260927_2.md`, `process/process_20260927_3.md`
- [x] 1단계 백엔드 기반 (PR #32): 세분화 예외, `@RestControllerAdvice` + 프레임워크 예외 리졸버, `/api/**` Security 체인(401/403 JSON), CSRF 쿠키, 실제 `GET /api/auth/me` — `process/process_20260927_4.md`
- [x] 2-1단계 인증 API (PR #33): 로그인/로그아웃/회원가입, 세션 ID·CSRF 토큰 재발급(변이 확인), 검증 실패/깨진 JSON 핸들러, CSRF 검증을 실제 POST API로 이전 — `process/process_20260927_5.md`, `study/study_20260927_3.md`
- [x] 2-2단계 상품 API (PR #34): `GET/POST /api/products`, `ProductResponse`, ADMIN 전용 등록(서비스 권한 검사 유지, 변이 확인) — `process/process_20260927_6.md`, `study/study_20260927_4.md`
- [x] 2-3단계 주문 API (PR #35): 응답 DTO 2종, `@EntityGraph`로 N+1 해결(변이 확인), 상태 변경 `PATCH`/취소 `POST` — `process/process_20260927_7.md`, `study/study_20260927_5.md`
- [x] 2-4단계 대시보드 API (PR #36): `GET /api/dashboard`, 403 없는 설계, role은 세션에서 추출 — `process/process_20260927_8.md`, `study/study_20260927_6.md`
- [x] 3단계 React 프론트 골격 + 로그인/회원가입 화면 (PR #39, #40, #41, #42): Vite+TS, `/api` 프록시, fetch 래퍼(CSRF 헤더 자동 첨부, 401 처리), `AuthContext`/`RequireAuth`, 실동작 로그인+회원가입+홈 화면 — `process/process_20260927_9.md`, `study/study_20260927_7.md`, `study/study_register-screen-flash-and-field-errors.md`
- ~~4단계: 화면 구현 (주문 목록 → 생성 → 상세/취소 → 상품 → 대시보드)~~ — **중단, 대신 Thymeleaf로 구현**
- ~~5단계: 배포 통합 (`front/Dockerfile`, nginx 프록시)~~ — **중단**
- ~~6단계: 기존 Thymeleaf 컨트롤러/템플릿 제거~~ — **중단 (오히려 Thymeleaf를 계속 쓰기로 함)**

**다음 작업**: 간단한 UI 손보기(26단계, 종료 상태 select 숨김)는 완료했다. 이제 백엔드·인프라 학습 로드맵에서 첫 과제를 사용자와 함께 선택한다(권장 후보: 관측성). 화면 수정이 필요할 때만 **기존 Thymeleaf 템플릿(`OrderController`, `ProductController` 등 화면용 컨트롤러 + `templates/`)**을 사용하고 React 기능은 확장하지 않는다.

**부하 테스트 후속 실험** — 6장 "미실행 후속 실험" 참고

---

## 10. 작업 규칙 (CLAUDE.md 요약)

> 원본은 프로젝트 루트의 `CLAUDE.md`. 이 절은 요약일 뿐이므로 어긋나면 `CLAUDE.md`가 우선한다.

- 시작/종료: 새 세션은 이 문서(`result/HANDOVER.md`)를 먼저 읽고, 작업이 끝나면 8장 "최근 세션 작업 내역"과 9장 "남은 과제"를 갱신
- 코드: 새로 쓰거나 고친 코드에는 **수정한 브랜치 이름과 이유만 간단히** 주석으로 단다. 기능 변경/버그 수정에는 회귀 테스트를 함께 작성(Red → Green)하고, 테스트 클래스 상단에 "무엇을 검증하는지"를 한국어 주석으로 설명
- 문서: 개념 정리 → `study/study_*.md`, 작업 과정 → `process/process_*.md`. 새 파일명은 **내용을 한 줄로 요약한 영어 슬러그**(예: `study_login-lockout-and-spring-security-provider.md`). 날짜(`yyyymmdd`)는 파일명에 쓰지 않는다(기존 순번/날짜 방식 파일은 그대로 유지). `study`/`process` 외 산출물은 `result/` 하위에 저장
- Git: `main` 직접 커밋 금지, `작업-내용-날짜(YYYYMMDD)` 브랜치(예: `login-lockout-20261108`) + PR **생성까지만**(직접 main 머지 금지, 머지는 사용자가 수행). 한국어 커밋 메시지(첫 줄 요약 + 본문 bullet), 성격이 다른 변경은 커밋 분리, 커밋 전 관련 테스트(`./gradlew test --tests '<테스트명>'`) 실행, `tmp/`·`output/`·`deps.txt` 같은 산출물은 커밋하지 않음
