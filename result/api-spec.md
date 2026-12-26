# 📘 API 명세 (초안 v0.1) — OrderHubSystem `/api/**`

> 프론트/백엔드 분리(`result/idea.md`)의 **0단계 산출물**입니다. 백엔드(Spring)와 프론트(React)가 공유하는 **계약(Contract)** 이며,
> 구현 전에 이 문서를 먼저 합의하고, 구현하면서 달라지는 부분은 이 문서를 먼저 고칩니다.
> 개념 배경: `study/study_20260927_2.md`
>
> 작성일: 2026-09-27 · 상태: **초안 v0.1** — 1단계(공통 예외 처리 · Security JSON · CSRF 쿠키)는 구현 완료, **2단계(도메인별 API 전환) 전체 완료**: 인증(2-1)·상품(2-2)·주문(2-3)·대시보드(2-4). 남은 것은 3단계(React 프론트) 이후

---

## 📑 목차

1. [공통 규약](#1-공통-규약)
2. [인증 · CSRF 흐름](#2-인증--csrf-흐름)
3. [에러 응답 형식](#3-에러-응답-형식)
4. [권한 매트릭스](#4-권한-매트릭스)
5. [엔드포인트](#5-엔드포인트)
6. [공통 DTO](#6-공통-dto)
7. [백엔드 구현 메모](#7-백엔드-구현-메모)
8. [결정 사항 · 미결 사항](#8-결정-사항--미결-사항)

---

## 1. 공통 규약

| 항목 | 규약 |
|---|---|
| Base URL | `/api` (개발: Vite 프록시, 배포: nginx 프록시 → 같은 origin) |
| 형식 | 요청/응답 모두 `application/json; charset=UTF-8` |
| 필드명 | camelCase |
| 날짜/시간 | ISO-8601, 타임존 없는 로컬 시각 (`2026-09-27T12:24:41`) — 서버 기준 `Asia/Seoul` |
| 금액 | JSON **number** (원 단위, 소수점 2자리 저장이지만 현재 정수만 사용). 연산은 서버가 한다 — 프론트는 표시용으로만 씀 |
| enum | 이름 문자열 (`PENDING`, `PROCESSING`, `COMPLETED`, `CANCELLED` / `USER`, `ADMIN`) + 화면 표시용 `*Label` 필드 |
| 목록 | 현재는 페이지네이션 없는 **배열** 반환 (추후 필요 시 `?page=&size=` 추가) |
| 버전 | URL 버전(`/v1`) 없음 — 프론트와 같은 저장소에서 함께 배포되므로 불필요 |
| 응답 래퍼 | **없음** — 성공 시 데이터를 그대로 반환, 실패 시 3장의 에러 형식 (HTTP 상태 코드로 성공/실패 구분) |

---

## 2. 인증 · CSRF 흐름

세션 유지 방식입니다 (`JSESSIONID` 쿠키, HttpOnly).

### 쿠키 / 헤더

| 이름 | 종류 | 설명 |
|---|---|---|
| `JSESSIONID` | 쿠키 (HttpOnly) | 서버가 로그인 성공 시 발급. 프론트 JS에서는 읽을 수 없음 |
| `XSRF-TOKEN` | 쿠키 (**JS 읽기 가능**) | CSRF 토큰. 서버가 내려줌 |
| `X-XSRF-TOKEN` | 요청 헤더 | 상태를 바꾸는 요청(POST/PATCH/PUT/DELETE)에 `XSRF-TOKEN` 쿠키 값을 그대로 실어 보냄 |

### 시퀀스

```
1. 앱 시작           GET  /api/auth/me            → 401 (비로그인), 이때 XSRF-TOKEN 쿠키 발급
2. 로그인            POST /api/auth/login         (X-XSRF-TOKEN 헤더 필수) → 200 + JSESSIONID 발급
3. 이후 요청         GET  /api/...                (쿠키 자동 전송)
4. 상태 변경 요청     POST /api/orders ...         (X-XSRF-TOKEN 헤더 필수)
5. 세션 만료/미로그인  어떤 요청이든               → 401 → 프론트가 로그인 화면으로 이동
6. 로그아웃          POST /api/auth/logout        → 204, 세션 무효화
```

- `fetch`는 **`credentials: 'include'`**(같은 origin이면 `same-origin`) 로 쿠키를 보낸다.
- ✅ 로그인 성공 시 **세션 ID와 CSRF 토큰을 새로 발급**한다 (세션 고정 공격 방어) — 2-1단계에서 구현, 테스트로 확인 (`study/study_20260927_3.md`).
- 로그인/회원가입/로그아웃도 **CSRF 검사 대상**이다 (토큰 없으면 403 `CSRF_INVALID`). 프론트는 앱 시작 시 `GET /api/auth/me`로 쿠키를 먼저 확보한다.
- ✅ 1단계에서 확인됨: 비로그인 401 응답에도 `XSRF-TOKEN` 쿠키가 실려 내려간다 (`GET /api/auth/me`만으로 쿠키 확보 가능).
- CSRF 토큰이 없거나 틀리면 **403** (`code: CSRF_INVALID`).

---

## 3. 에러 응답 형식

모든 에러는 HTTP 상태 코드 + 아래 JSON 본문:

```json
{
  "code": "VALIDATION_FAILED",
  "message": "입력값이 올바르지 않습니다",
  "fieldErrors": [
    { "field": "quantity", "message": "수량은 1 이상이어야 합니다" }
  ]
}
```

- `code`: 프론트가 분기에 쓰는 안정적인 식별자 (대문자 스네이크)
- `message`: **사용자에게 그대로 보여줘도 되는 한국어 문구** (서버 예외 메시지를 그대로 사용)
- `fieldErrors`: `VALIDATION_FAILED`일 때만 포함. 폼 필드 옆에 메시지를 붙이는 용도

| HTTP | code | 발생 상황 | 서버 예외 (현재 코드) |
|---|---|---|---|
| 400 | `VALIDATION_FAILED` | Bean Validation 실패 (빈 값, 길이, 최솟값 등) | `MethodArgumentNotValidException` |
| 400 | `BAD_REQUEST` | 비밀번호 불일치, JSON 파싱 실패, 잘못된 enum 값 등 | `IllegalArgumentException`, `HttpMessageNotReadableException` |
| 401 | `UNAUTHENTICATED` | 로그인하지 않았거나 세션 만료 | Security `AuthenticationEntryPoint` |
| 401 | `INVALID_CREDENTIALS` | 로그인 시 아이디/비밀번호 불일치 (없는 아이디도 같은 응답) | `AuthenticationException` (`ApiExceptionHandler`) |
| 403 | `FORBIDDEN` | 권한 없음 (타인 주문 접근, 관리자 전용 기능) | `AccessDeniedException` |
| 403 | `CSRF_INVALID` | CSRF 토큰 누락/불일치 | Security `AccessDeniedHandler` (`CsrfException`) |
| 404 | `NOT_FOUND` | 주문/상품/사용자를 찾을 수 없음 | (신규) `ResourceNotFoundException` |
| 409 | `DUPLICATE` | 아이디/이메일/상품명 중복 | (신규) `DuplicateResourceException` |
| 409 | `INVALID_STATE` | 재고 부족, 이미 취소된 주문, 완료된 주문 취소 불가 | `IllegalStateException` |
| 409 | `CONCURRENT_MODIFICATION` | 낙관적 락 충돌 — "다른 사용자가 동시에 처리했습니다. 다시 시도해 주세요" | `ObjectOptimisticLockingFailureException` |
| 404/405/415 | `NOT_FOUND` / `METHOD_NOT_ALLOWED` / `UNSUPPORTED_MEDIA_TYPE` | 존재하지 않는 경로, 허용되지 않는 메서드, 지원하지 않는 Content-Type | Spring MVC `ErrorResponse` 예외 (`ApiFrameworkExceptionResolver`) |
| 500 | `INTERNAL_ERROR` | 그 외 예상치 못한 오류 (상세 내용은 서버 로그에만, 응답엔 일반 문구) | `Exception` |

> 💡 409는 "요청 자체는 올바르지만 **현재 리소스 상태와 충돌**"이라는 의미라 재고 부족/중복 취소/동시 수정에 잘 맞는다.
> 프론트는 `message`를 그대로 표시하고, `code`는 필요할 때만(예: `CONCURRENT_MODIFICATION`이면 목록 재조회) 분기에 쓴다.

---

## 4. 권한 매트릭스

| 엔드포인트 | 비로그인 | USER | ADMIN | 근거 (현재 코드) |
|---|---|---|---|---|
| `POST /api/auth/login`, `POST /api/auth/register` | ✅ | ✅ | ✅ | `SecurityConfig` `/auth/**` permitAll |
| `GET /api/auth/me` | 401 | ✅ | ✅ | 인증 필요 |
| `POST /api/auth/logout` | 204 (멱등) | ✅ | ✅ | `LogoutFilter`가 인가 검사보다 먼저 동작 — 이미 로그아웃된 상태여도 204 |
| `GET /api/products` | 401 | ✅ | ✅ | 로그인한 모든 사용자가 재고 열람 |
| `POST /api/products` | 401 | **403** | ✅ | `ProductService.create()` 관리자 검사 |
| `GET /api/orders` | 401 | 본인 주문만 | 전체 | `getOrdersForUser()` |
| `POST /api/orders` | 401 | ✅ | ✅ | 본인 명의로 생성 |
| `GET /api/orders/{id}` | 401 | 본인 것만 (타인 403) | 전체 | `validateOrderAccess()` |
| `PATCH /api/orders/{id}/status` | 401 | **403** | ✅ | `updateStatus()` 관리자 검사 |
| `POST /api/orders/{id}/cancel` | 401 | 본인 것만 (타인 403) | 전체 | `cancel()` |
| `GET /api/dashboard` | 401 | 본인 통계 | 전체 통계 | `getStats()` |

> ⚠️ 화면에서 버튼을 숨기는 것은 UX일 뿐이다. **권한 검사는 항상 서버(서비스 계층)** 가 한다 (`study/study_2.md` 권한 검사 위치).

---

## 5. 엔드포인트

### 5-1. 인증

#### `POST /api/auth/login` ✅ 구현됨 (2-1단계)
```json
// 요청
{ "username": "user1", "password": "user123" }
```
- 200 → `UserResponse` (세션 쿠키 발급, **세션 ID·CSRF 토큰 재발급**)
- 400 `VALIDATION_FAILED`: 빈 아이디/비밀번호 (비밀번호 **길이 규칙은 검사하지 않음** — 정보 노출 방지)
- 401 `INVALID_CREDENTIALS`: "아이디 또는 비밀번호가 올바르지 않습니다" — 없는 아이디와 틀린 비밀번호는 **똑같은 응답**(사용자 열거 방지)
- 403 `CSRF_INVALID`: CSRF 토큰 누락/불일치

#### `POST /api/auth/logout` ✅ 구현됨 (2-1단계)
- 204 (본문 없음, 세션 무효화). 이미 로그아웃된 상태에서 호출해도 204 (멱등)
- 403 `CSRF_INVALID`: CSRF 토큰 누락/불일치
- 컨트롤러 없이 Security의 `logout` 설정이 처리

#### `POST /api/auth/register` ✅ 구현됨 (2-1단계)
```json
// 요청 (RegisterRequest와 동일한 검증)
{ "username": "newuser", "password": "secret1", "confirmPassword": "secret1", "email": "new@test.com" }
```
- 201 → `UserResponse` (자동 로그인은 하지 않음 — 현재 동작과 동일). **요청의 `role`은 받지 않고 항상 `USER`** (`role`을 끼워 보내도 무시)
- 400 `VALIDATION_FAILED`: username 3~50자, password 6자 이상, email 형식, 빈 값 불가
- 400 `BAD_REQUEST`: "비밀번호가 일치하지 않습니다"
- 409 `DUPLICATE`: "이미 사용 중인 아이디입니다" / "이미 사용 중인 이메일입니다"

#### `GET /api/auth/me` ✅ 구현됨 (1단계)
- 200 → `UserResponse`
- 401 `UNAUTHENTICATED` (앱 시작 시 로그인 여부 확인 + CSRF 쿠키 확보용)

### 5-2. 상품

#### `GET /api/products` ✅ 구현됨 (2-2단계)
- 200 → `ProductResponse[]` (이름순)
- 401 `UNAUTHENTICATED`

#### `POST /api/products` (ADMIN) ✅ 구현됨 (2-2단계)
```json
// 요청
{ "name": "기계식 키보드", "price": 89000, "stockQuantity": 30 }
```
- 201 → `ProductResponse` (`Location` 헤더는 **생략** — 단건 조회 API가 없어 존재하지 않는 주소를 알려주게 되므로. 단건 조회가 생기면 추가)
- 요청에 `id`/`version` 등을 끼워 보내도 **무시**
- 400 `VALIDATION_FAILED`: name 필수·200자 이하, price 0.01 이상, stockQuantity 0 이상
- 403 `FORBIDDEN`: "관리자만 상품을 등록할 수 있습니다" — 관리자 여부는 세션 authority가 아니라 **서비스가 DB의 role**로 판단
- 409 `DUPLICATE`: "이미 등록된 상품명입니다"

### 5-3. 주문

#### `GET /api/orders` ✅ 구현됨 (2-3단계)
- 200 → `OrderResponse[]` (최신순. ADMIN은 전체, USER는 본인 것만)

#### `POST /api/orders` ✅ 구현됨 (2-3단계)
```json
// 요청 — ⚠️ price 필드는 받지 않는다 (가격 조작 방지, study/study_4.md). 보내도 무시됨.
{ "productId": 1, "quantity": 2, "orderNote": "문 앞에 두세요" }
```
- 201 → `OrderResponse` (`Location`은 단건 조회 API와 함께 결정), 저장되는 단가는 서버가 조회한 `product.price`
- 400 `VALIDATION_FAILED`: productId 필수, quantity 1 이상, orderNote 500자 이하
- 404 `NOT_FOUND`: 상품 없음
- 409 `INVALID_STATE`: "재고가 부족합니다 (상품: …, 현재 재고: N개)"
- 409 `CONCURRENT_MODIFICATION`: 동시 주문 충돌

#### `GET /api/orders/{id}` ✅ 구현됨 (2-3단계)
- 200 → `OrderDetailResponse` (주문 + 상태 변경 이력 최신순)
- 403 `FORBIDDEN`: 타인 주문 ("접근 권한이 없습니다")
- 404 `NOT_FOUND`

#### `PATCH /api/orders/{id}/status` (ADMIN) ✅ 구현됨 (2-3단계)
```json
// 요청
{ "status": "PROCESSING" }
```
- 204
- `CANCELLED`로 바꾸면 재고가 복구된다 (같은 상태로 "변경"하면 이력·재고 변화 없음)
- 400 `BAD_REQUEST`: 알 수 없는 status 값
- 403 `FORBIDDEN`: "관리자만 상태를 변경할 수 있습니다"
- 404 `NOT_FOUND`, 409 `CONCURRENT_MODIFICATION`

#### `POST /api/orders/{id}/cancel` ✅ 구현됨 (2-3단계)
- 204 (재고 복구 + 이력 기록)
- 403 `FORBIDDEN`: 타인 주문
- 404 `NOT_FOUND`
- 409 `INVALID_STATE`: "이미 취소된 주문입니다" / "완료된 주문은 취소할 수 없습니다"
- 409 `CONCURRENT_MODIFICATION`

> 💡 **왜 status는 `PATCH`, cancel은 `POST`인가**: 상태 변경은 "리소스의 필드 하나를 바꾸는" 부분 수정(PATCH)이고,
> 취소는 재고 복구·이력 기록 등 **부수 효과가 있는 동작(action)** 이라 리소스 수정보다 "명령"에 가깝다(POST 하위 동작 경로).

### 5-4. 대시보드

#### `GET /api/dashboard` ✅ 구현됨 (2-4단계)
```json
// 200
{
  "username": "admin",
  "role": "ADMIN",
  "stats": { "total": 12, "pending": 3, "processing": 2, "completed": 5, "cancelled": 2 }
}
```
- ADMIN은 전체 주문 통계, USER는 본인 주문 통계

---

## 6. 공통 DTO

> **엔티티를 직접 반환하지 않는다.** (LAZY 직렬화 오류·순환참조·`password` 같은 내부 필드 노출 방지)

### `UserResponse`
```json
{ "username": "admin", "email": "admin@orderhub.com", "role": "ADMIN" }
```
- `password`는 절대 포함하지 않는다.

### `ProductResponse`
```json
{ "id": 1, "name": "무선 키보드", "price": 45000, "stockQuantity": 50 }
```
- `version`, `createdAt` 등 내부용 필드는 노출하지 않는다.

### `OrderResponse` (목록 · 생성 응답)
```json
{
  "id": 5,
  "username": "user1",
  "productId": 1,
  "productName": "무선 키보드",
  "quantity": 2,
  "price": 45000,
  "totalPrice": 90000,
  "status": "PENDING",
  "statusLabel": "대기중",
  "orderNote": "문 앞에 두세요",
  "createdAt": "2026-09-27T12:24:41",
  "updatedAt": "2026-09-27T12:24:41"
}
```
- `productName`/`price`는 **주문 시점 스냅샷** (상품이 바뀌어도 유지, `study/study_2.md` 스냅샷 패턴)
- `totalPrice`는 서버가 계산 (`price × quantity`)
- `username`: ADMIN이 목록에서 주문자를 구분하는 용도

### `OrderDetailResponse` (상세)
`OrderResponse`의 모든 필드 + 상태 이력:
```json
{
  "...OrderResponse 필드...": "",
  "statusHistory": [
    {
      "fromStatus": "PENDING", "fromStatusLabel": "대기중",
      "toStatus": "CANCELLED",  "toStatusLabel": "취소",
      "changedBy": "user1",
      "changedAt": "2026-09-27T13:00:00"
    },
    {
      "fromStatus": null, "fromStatusLabel": null,
      "toStatus": "PENDING", "toStatusLabel": "대기중",
      "changedBy": "user1",
      "changedAt": "2026-09-27T12:24:41"
    }
  ]
}
```
- `fromStatus`가 `null`이면 "최초 생성" (주문 생성도 이력의 첫 기록)
- `changedBy`가 `null`이면 시스템 처리(결제 기한 만료 취소)

---

## 7. 백엔드 구현 메모

1. **[구현됨 · 1단계, 검증 실패/깨진 JSON 400은 2-1단계에서 추가]** **예외 → 상태 코드는 `@RestControllerAdvice` 한 곳에서.** 지금 컨트롤러마다 있는 `try-catch`(낙관적 락 catch 3곳 포함)를 대체한다.
2. **[구현됨 · 1단계]** **세분화된 예외를 추가하되 기존 예외를 상속**한다:
   ```java
   public class ResourceNotFoundException extends IllegalArgumentException { ... }   // → 404
   public class DuplicateResourceException extends IllegalArgumentException { ... }  // → 409
   ```
   - 지금 서비스는 "찾을 수 없음"/"중복"도 모두 `IllegalArgumentException`이라 400 하나로만 매핑하면 의미가 부정확하다.
   - `IllegalArgumentException`을 **상속**하면 기존 서비스 테스트(`assertThrows(IllegalArgumentException.class, …)`)가 그대로 통과한다. 핸들러는 구체 예외를 먼저 매핑한다.
3. **DTO 변환 위치**: `spring.jpa.open-in-view`가 기본값(true)이라 컨트롤러에서 LAZY 연관(`order.getUser()`)에 접근해도 동작은 하지만, 계층이 새는 구조다.
   → **서비스의 `@Transactional(readOnly = true)` 안에서 응답 DTO로 변환**하거나 fetch join을 쓰는 방향을 우선 검토한다. (목록에서 `username`을 뽑을 때 N+1 주의 — `study/study_2.md` N+1 참고)
4. **[구현됨 · 1단계]** **`/api/**`와 기존 화면의 Security 동작 분리**: `/api/**`는 401/403 JSON, 기존 `/auth/**`·화면은 리다이렉트를 유지 (병행 기간). `SecurityFilterChain`을 경로별로 두 개로 나누는 방안 검토.
5. **[구현됨 · 1단계]** **CSRF**: `CookieCsrfTokenRepository.withHttpOnlyFalse()` + SPA용 토큰 핸들러. Spring Security 6+의 지연 로딩 때문에 첫 GET에서 쿠키가 실제로 내려가는지 테스트로 확인.
6. **낙관적 락**: 자동 재시도는 하지 않고 409 `CONCURRENT_MODIFICATION`으로만 알린다 (`study/study_20260927.md` §4).

---

## 8. 결정 사항 · 미결 사항

### ✅ 이 문서에서 정한 것
| 결정 | 내용 |
|---|---|
| 관리자 전용 범위 | 상품 등록(`POST /api/products`), 주문 상태 변경 (`idea.md` 열린 질문 1번 → 코드 확인 완료) |
| 응답 래퍼 | 쓰지 않고 HTTP 상태 코드 + 에러 JSON |
| 상태 변경 / 취소 | `PATCH .../status` / `POST .../cancel`, 둘 다 204 |
| 에러 코드 | `code` 식별자 + 한국어 `message` + `fieldErrors` |
| 예외 세분화 | `ResourceNotFoundException`, `DuplicateResourceException`(둘 다 `IllegalArgumentException` 상속) |

### ❓ 미결 (구현 단계에서 확정)
| 항목 | 메모 |
|---|---|
| 목록 페이지네이션 | 데이터가 적어 현재는 생략. 주문이 많아지면 `?page=&size=` + 응답 형식 변경 필요 |
| 금액 직렬화 | JSON number로 시작. 소수 금액이 생기면 문자열 전환 검토 (JS 부동소수점) |
| 회원가입 후 자동 로그인 | 현재 동작(안 함) 유지 |
| 상품 수정/삭제, 주문 검색·필터 | 현재 기능에 없으므로 이번 범위 밖 |
| OpenAPI(springdoc) | 명세를 코드에서 자동 생성할지, 이 문서를 수동 유지할지 (2단계 이후 결정) |
