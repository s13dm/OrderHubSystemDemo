# 📕 Study — 로그아웃은 왜 POST여야 하는가

> 상태를 바꾸는 요청(로그아웃, 결제, 취소 등)을 `<a href>`(GET)로 만들면, 브라우저도 중간의 CSRF 방어막도 그 요청을 "안전한 조회"로 취급한다.

## 목차
1. [배경/문제](#1-배경문제)
2. [원인](#2-원인)
3. [해결 방법](#3-해결-방법)
4. [테스트로 검증](#4-테스트로-검증)
5. [수정 전/후 비교](#5-수정-전후-비교)
6. [체크리스트](#6-체크리스트)

---

## 1. 배경/문제

이 프로젝트의 모든 화면(`dashboard.html`, `order/list.html`, `order/create.html`, `order/detail.html`, `product/list.html`, `product/create.html`)에서 "로그아웃" 버튼이 다음처럼 구현되어 있었다.

```html
<a th:href="@{/auth/logout}" class="btn-logout">로그아웃</a>
```

버튼을 눌러도 로그아웃이 되지 않고 **404** 가 발생했다. 이유는 버튼이 GET 요청을 보내는데, 로그아웃 처리는 POST만 받아들이기 때문이다.

## 2. 원인

`SecurityConfig.filterChain()`에는 이미 로그아웃 설정이 있다.

```java
.logout(logout -> logout
    .logoutUrl("/auth/logout")
    .logoutSuccessUrl("/auth/login?logout=true")
    .permitAll()
);
```

Spring Security의 `LogoutFilter`는 `logoutUrl`을 **POST 요청에만** 매칭한다(기본 `RequestMatcher`가 `AntPathRequestMatcher(logoutUrl, "POST")`). 로그아웃처럼 서버 상태(세션)를 바꾸는 요청은 CSRF 공격 대상이 될 수 있어서, Spring Security는 애초에 "안전한 메서드(GET)로는 상태를 바꿀 수 없다"는 원칙을 강제한다.

그래서 `<a href>`로 보낸 GET 요청은:
1. 로그아웃 필터를 통과하지 못하고,
2. `anyRequest().authenticated()`를 그대로 만족한 뒤,
3. `AuthController`에는 `GET /auth/logout`을 처리하는 메서드가 없어서 404로 끝난다.

(참고: `study/study_payment-approval-idempotency.md`의 "같은 재시도 vs 진짜 충돌"과는 다른 종류의 문제지만, 둘 다 "상태를 바꾸는 요청을 어떤 HTTP 메서드/보호장치로 다룰 것인가"라는 같은 범주의 설계 질문이다.)

## 3. 해결 방법

버튼을 `th:action` 기반 POST form으로 바꾼다.

```html
<form th:action="@{/auth/logout}" method="post" class="logout-form">
    <button type="submit" class="btn-logout">로그아웃</button>
</form>
```

CSRF 토큰을 직접 넣지 않은 이유: 이 프로젝트는 `thymeleaf-extras-springsecurity6`를 쓰고 있어서, `th:action`이 있는 `<form>`에는 Thymeleaf가 자동으로 `<input type="hidden" name="_csrf" .../>`를 주입한다. `order/detail.html`의 결제 승인 폼, 주문 취소 폼 등 기존 POST form들도 전부 같은 방식이라 별도 처리를 하지 않았다.

`<button>`이 `<a>`와 똑같이 보이도록 `.btn-logout` CSS에 `cursor: pointer`, `font-family: inherit`만 보강했고(기존 `text-decoration: none` 등은 그대로 재사용), `<form>` 자체가 레이아웃을 깨지 않도록 `.logout-form { margin: 0; }`을 추가했다.

## 4. 테스트로 검증

`AuthControllerLogoutTest` (`OrderControllerPaymentTest`와 동일한 MockMvc + `springSecurity()` 스타일):

- `POST /auth/logout`(+csrf) → `/auth/login?logout=true`로 리다이렉트, `unauthenticated()` 확인 (실제로 세션이 끝나는지)
- `GET /auth/logout` → 404 (수정 전 버그였던 경로가 여전히 지원되지 않음을 재확인 - 즉 "고쳤다"는 뜻은 화면이 더 이상 이 경로로 보내지 않는다는 뜻이지, 백엔드가 GET을 받아주게 바꾼 게 아니라는 점을 명확히 함)
- `GET /dashboard` 렌더링 결과에 `action="/auth/logout"`은 있고 `href="/auth/logout"`은 없음 (화면이 실제로 POST form으로 바뀌었는지 확인)

## 5. 수정 전/후 비교

| | 수정 전 | 수정 후 |
|---|---|---|
| 로그아웃 버튼 | `<a href="/auth/logout">` (GET) | `<form method="post"><button>` (POST) |
| 클릭 시 결과 | 404 (로그아웃 안 됨) | `/auth/login?logout=true`로 정상 리다이렉트 |
| CSRF 토큰 | 해당 없음(GET이라 애초에 검사 안 함) | `th:action` form에 자동 주입(`thymeleaf-extras-springsecurity6`) |

## 6. 체크리스트

- [ ] 상태를 바꾸는 액션(로그아웃/삭제/취소/승인)을 `<a href>`로 만들지 않았는가?
- [ ] `<form th:action="...">`을 썼다면 CSRF hidden 필드가 자동으로 들어가는지 확인했는가(Thymeleaf Security dialect)
- [ ] 버튼을 `<button>`으로 바꿨을 때 기존 링크 스타일(`cursor`, `font`)이 그대로 유지되는지 확인했는가
