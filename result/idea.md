# 💡 Idea — 프론트/백엔드 분리 (백엔드 API화 + React 프론트)

> 작성일: 2026-09-27
> 지금의 Thymeleaf 서버 렌더링 구조에서 **백엔드는 REST API로만 남기고, 화면은 `front/`의 React로 분리**하기 위한
> 아이디어 · 선택지 비교 · 확정된 결정 · 단계별 계획을 정리한 문서입니다.
> (아직 구현 전 — 구상 단계. 진행하면서 이 문서와 `result/HANDOVER.md`를 갱신한다.)
> 진행 상황: **0단계(API 계약 설계) ~ 3단계(React 프론트 골격) 완료**, 다음은 4단계(화면 구현).

---

## 📑 목차

1. [현재 구조와 목표](#1-현재-구조와-목표)
2. [확정된 결정](#2-확정된-결정)
3. [선택지 비교 (검토한 아이디어)](#3-선택지-비교-검토한-아이디어)
4. [백엔드에서 바꿔야 할 것](#4-백엔드에서-바꿔야-할-것)
5. [단계별 계획](#5-단계별-계획)
6. [API 엔드포인트 초안](#6-api-엔드포인트-초안)
7. [문서화 계획](#7-문서화-계획)
8. [주의할 점 / 리스크](#8-주의할-점--리스크)
9. [열려 있는 질문](#9-열려-있는-질문)

---

## 1. 현재 구조와 목표

**현재**
- 화면 8개(Thymeleaf): 로그인, 회원가입, 대시보드, 주문(목록/생성/상세), 상품(목록/생성)
- 인증: `formLogin` + 세션(`JSESSIONID`), CSRF 기본 활성화
- 컨트롤러가 뷰 이름(`String`)을 반환, PRG + Flash Attribute로 메시지 전달
- 예외는 컨트롤러마다 `try-catch`로 처리

**목표**
- 백엔드: `/api/**` JSON API만 제공 (서비스 계층은 그대로 재사용)
- 프론트: `front/` 폴더의 React 앱이 API를 호출해 화면을 그림
- 기존 화면은 전환이 끝날 때까지 병행 → 완료 후 제거

---

## 2. 확정된 결정

| 항목 | 결정 | 이유 |
|---|---|---|
| 프론트 스택 | **React + Vite + TypeScript** | 자료가 가장 많고 무난 |
| 인증 | **세션 유지** (JWT 아님) | 지금 Security 구조 재사용, CSRF 방어 유지 |
| 저장소 | **모노레포** (`front/`) | PR 하나로 API와 화면을 함께 변경 가능 |
| 도메인 | 개발: Vite 프록시 `/api` → `localhost:8082` / 배포: nginx 프록시 | 같은 origin → CORS·`SameSite` 문제 회피 |
| CSRF | **유지** — `XSRF-TOKEN` 쿠키 + `X-XSRF-TOKEN` 헤더 | 세션을 쓰는 한 CSRF 방어를 끄면 안 됨 |
| URL | 새 API는 `/api/**`, 기존 Thymeleaf 컨트롤러는 병행 | 기존 화면을 깨뜨리지 않고 점진 전환 |
| 응답 | 엔티티 직접 노출 금지, 응답 DTO 사용 | LAZY 직렬화 오류·순환참조·내부 필드 노출 방지 |

---

## 3. 선택지 비교 (검토한 아이디어)

### 3-1. 인증 방식

| 방식 | 장점 | 단점 |
|---|---|---|
| **세션 유지 + 쿠키** ✅ 선택 | Security 설정 거의 그대로, CSRF 방어 유지 | 도메인이 다르면 `SameSite`/CORS/CSRF 토큰 전달 신경 써야 함 |
| JWT (Access + Refresh) | 완전 분리·모바일 확장에 유리 | 토큰 저장 위치(XSS/CSRF 트레이드오프), 갱신·폐기 설계 필요 |

→ 나중에 학습 목적으로 JWT 전환을 **후속 과제**로 검토할 수 있다.

### 3-2. 프론트 스택

- **React + Vite (+ TS)** ✅ 선택
- Vue 3 + Vite: 러닝 커브가 낮음
- Next.js: SSR/SEO가 필요할 때만. 관리 화면 성격이라 과함

### 3-3. 저장소 구조

- **모노레포** ✅ 선택 (학습용, 변경 단위 통일)
- 분리 레포: 배포/권한 분리는 되지만 지금 규모엔 관리 부담

---

## 4. 백엔드에서 바꿔야 할 것

- **`@RestController` 전환**: 뷰 이름 반환 → JSON 응답. 응답 DTO(`OrderResponse` 등) 신규
- **PRG + Flash 제거**: 리다이렉트/Flash 대신 상태 코드 + 응답 본문
- **예외 처리를 `@RestControllerAdvice`로 통일** — 지금 컨트롤러별 catch(낙관적 락 catch 3곳 포함)를 한곳으로

| 예외 | HTTP 상태 |
|---|---|
| `IllegalArgumentException` | 400 |
| `AccessDeniedException` | 403 |
| `IllegalStateException` (재고 부족, 중복 취소) | 409 |
| `ObjectOptimisticLockingFailureException` | 409 |

  공통 에러 포맷: `{ "code": "...", "message": "..." }`
- **인증 실패 응답**: `/api/**`는 로그인 페이지 리다이렉트 대신 401 JSON (`AuthenticationEntryPoint`), 접근 거부는 403 JSON (`AccessDeniedHandler`)
- **로그인/로그아웃 JSON화**: 성공 200, 실패 401
- **엔티티 노출 금지**: 현재 `detail()`은 `Order` 엔티티를 모델에 담음 → 응답 DTO 필수 (`OrderDetail` record가 출발점)
- **(선택) springdoc-openapi**: Swagger UI로 API 계약 공유

---

## 5. 단계별 계획

각 단계는 `claude/<작업>` 브랜치 + PR, 성격이 다른 변경은 커밋 분리, 커밋 전 관련 테스트 실행 (CLAUDE.md 규칙).

### 0단계. API 계약 설계 (문서만) — `claude/api-contract`
- ✅ **진행됨** — 명세: `result/api-spec.md`, 개념: `study/study_20260927_2.md`, 기록: `process/process_20260927_3.md`
- `result/api-spec.md`: 엔드포인트, 요청/응답 JSON, 에러 포맷, 상태 코드
- `study/`: REST 설계와 상태 코드 선택 기준, 세션 + CSRF + CORS 정리
- 상품 생성이 ADMIN 전용인지 등 권한 규칙을 코드에서 확인해 명세에 반영

### 1단계. 백엔드 기반 (인증 + 공통 처리) — `claude/api-foundation`
- ✅ **진행됨** — 기록: `process/process_20260927_4.md`, 개념: `study/study_20260927_2.md` §8 (로그인/세션 ID 갱신 확인, 검증 실패 핸들러는 API가 생기는 2-1단계로 이동. 리뷰 후 임시 컨트롤러 대신 실제 `GET /api/auth/me`로 검증하도록 변경)
- `@RestControllerAdvice` 공통 예외 처리
- Security JSON 응답(401/403), 로그인/로그아웃 JSON
- CSRF 쿠키 방식 설정 + 기존 Thymeleaf 화면이 깨지지 않는지 확인
- 테스트(MockMvc): 401/403/409 응답 형식, CSRF 없이 POST 시 403

### 2단계. 도메인별 API 전환 (각각 별도 PR)
- 2-1 `claude/api-auth`: 로그인/로그아웃/회원가입/`me` ✅ **완료** — 기록: `process/process_20260927_5.md`, 개념: `study/study_20260927_3.md`
- 2-2 `claude/api-products`: 상품 목록/생성 ✅ **완료** — 기록: `process/process_20260927_6.md`, 개념: `study/study_20260927_4.md`
- 2-3 `claude/api-orders`: 주문 CRUD, 상태 변경, 취소, 이력 포함 상세 ✅ **완료** — 기록: `process/process_20260927_7.md`, 개념: `study/study_20260927_5.md`
- 2-4 `claude/api-dashboard`: 통계 ✅ **완료** — 기록: `process/process_20260927_8.md`, 개념: `study/study_20260927_6.md`. **2단계(도메인별 API 전환) 전체 완료**
- 각 PR: Red → Green MockMvc JSON 테스트. **기존 가격 조작 / 중복 취소 / 낙관적 락 시나리오가 API에서도 유지되는지 회귀 확인**
- 서비스 계층은 재사용, 컨트롤러 + DTO만 신규

### 3단계. 프론트 골격 — `claude/front-scaffold`
- ✅ **완료** — 기록: `process/process_20260927_9.md`, 개념: `study/study_20260927_7.md`
- Vite + React + TypeScript, `/api` 프록시
- fetch 래퍼: 쿠키 포함, `X-XSRF-TOKEN` 자동 첨부, 401이면 로그인 화면으로 이동
- React Router(라우팅), TanStack Query(서버 상태) 권장

### 4단계. 화면 구현 (기능별 PR)
- 로그인(3단계 완료) → **회원가입 ✅ 완료** → 주문 목록 → 주문 생성(예상 금액은 참고용 표시) → 주문 상세(이력 타임라인, 취소/관리자 상태 변경) → 상품 목록/생성 → 대시보드
- 409(낙관적 락 충돌 등)는 서버 메시지를 그대로 표시
- 회원가입: 개념 `study/study_register-screen-flash-and-field-errors.md`, 기록 `process/process_front-register-screen.md`

### 5단계. 배포 통합 — `claude/front-deploy`
- `front/Dockerfile` (멀티스테이지: 빌드 → nginx), `docker-compose`에 front 서비스 추가
- nginx: 정적 파일 서빙 + `/api` → app 프록시 + SPA 라우팅 fallback

### 6단계. 마무리
- Thymeleaf 화면/템플릿 제거 (전환 완료 확인 후)
- HANDOVER 갱신, `process_*.md` 작업 기록
- 선택: springdoc-openapi, 프론트 테스트(Vitest), JWT 전환 검토

---

## 6. API 엔드포인트 초안

| 영역 | 메서드 · 경로 | 설명 |
|---|---|---|
| 인증 | `POST /api/auth/login` | 로그인 (세션 발급) |
| | `POST /api/auth/logout` | 로그아웃 |
| | `POST /api/auth/register` | 회원가입 |
| | `GET /api/auth/me` | 현재 사용자 (앱 시작 시 호출 → CSRF 쿠키 확보에도 활용) |
| 상품 | `GET /api/products` | 목록 |
| | `POST /api/products` | 등록 |
| 주문 | `GET /api/orders` | 목록 (ADMIN 전체 / USER 본인) |
| | `POST /api/orders` | 생성 (`productId`, `quantity`, `orderNote` — **price 받지 않음**) |
| | `GET /api/orders/{id}` | 상세 + 상태 이력 |
| | `POST /api/orders/{id}/status` | 상태 변경 (ADMIN) |
| | `POST /api/orders/{id}/cancel` | 취소 |
| 대시보드 | `GET /api/dashboard` | 통계 |

> 초안이며 0단계에서 확정한다. 상태 변경/취소를 `PATCH`/`DELETE`로 표현할지도 그때 결정.

---

## 7. 문서화 계획

- `study/`: REST 설계와 상태 코드, 세션 + CSRF + CORS + `SameSite`, DTO/엔티티 분리, SPA에서의 CSRF 토큰 처리
- `process/`: 단계별 진행 과정과 테스트 설계
- `result/api-spec.md`: API 명세
- 각 PR마다 `result/HANDOVER.md` 갱신

---

## 8. 주의할 점 / 리스크

- **CSRF와 SPA**: 첫 요청 전에 `XSRF-TOKEN` 쿠키가 있어야 한다. Spring Security 6+의 지연 CSRF 토큰 로딩 때문에 초기 요청 처리에 함정이 있으므로 1단계에서 테스트로 확인한다.
- **세션 고정 방어**: JSON 로그인에서도 로그인 성공 시 세션 ID가 갱신되는지 확인한다.
- **테스트 제약**: `@AutoConfigureMockMvc`를 쓸 수 없어 `webAppContextSetup` + `springSecurity()` 패턴을 계속 사용한다.
- **`ddl-auto: create`**: 재기동 시 DB 초기화 → 프론트 개발 중 데이터 유실 주의.
- **병행 기간의 보안 설정**: `/api/**`와 기존 화면의 Security 동작(리다이렉트 vs 401)이 서로 다르므로 경로별로 분리해야 한다.
- **충돌 처리**: 낙관적 락 충돌은 현재 "안내 메시지"만 처리. 프론트에서도 409 메시지 표시로 동일하게 유지 (`study/study_20260927.md` §4).

---

## 9. 열려 있는 질문

1. ~~상품 생성 등 **관리자 전용 기능 범위**~~ → ✅ 해결: 상품 등록, 주문 상태 변경이 ADMIN 전용 (`result/api-spec.md` 4장)
2. **UI 라이브러리** — 기존 블랙 테마를 직접 CSS로 재현할지, Tailwind/UI 라이브러리를 쓸지 (4단계 전에 결정)
3. **Node.js 설치 여부** (18+ 필요) — 3단계 전에 확인
4. JWT 전환, springdoc-openapi, 프론트 테스트는 **후속 과제**로 둘지
