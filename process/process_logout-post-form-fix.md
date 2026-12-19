# 📘 Process — 로그아웃 POST form 수정 과정

> 관련 개념: `study/study_logout-must-be-post-not-get.md`

## 1. 배경

사용자가 "로그아웃 기능도 구현해줘"라고 요청했다. 코드를 확인해보니 `SecurityConfig`에 로그아웃 처리(`.logoutUrl("/auth/logout")`, `.logoutSuccessUrl("/auth/login?logout=true")`)는 이미 구현돼 있었고, `auth/login.html`도 `logoutMsg` 플래시 메시지를 표시할 준비가 되어 있었다. 그런데 화면 6곳(`dashboard`, `order/list`, `order/create`, `order/detail`, `product/list`, `product/create`)의 "로그아웃" 버튼이 전부 `<a th:href="@{/auth/logout}">`(GET)로 구현되어 있어서, 실제로 눌러보면 404가 나는 상태였다. 즉 "기능이 없다"가 아니라 "백엔드는 준비됐지만 화면이 잘못된 메서드로 호출하고 있어서 동작하지 않는" 버그였다.

## 2. 왜 바로 고쳤는가 (새 기능 추가가 아니라 버그 수정으로 분류)

사용자 요청은 "로그아웃 기능 구현"이었지만 실제로는 기존 백엔드 설정이 이미 올바르게 POST 전용으로 되어 있었다(CSRF 보호 대상인 상태 변경 요청은 GET으로 처리하면 안 된다는 Spring Security의 기본 원칙). 그래서 백엔드를 바꾸는 대신 화면 쪽의 호출 방식을 고치는 쪽을 택했다 — "GET으로도 로그아웃되게" 완화하는 건 보안적으로 후퇴하는 방향이기 때문이다.

## 3. 수정 내용

- 6개 템플릿의 `<a th:href="@{/auth/logout}" class="btn-logout">로그아웃</a>`을 전부 다음으로 교체:
  ```html
  <form th:action="@{/auth/logout}" method="post" class="logout-form">
      <button type="submit" class="btn-logout">로그아웃</button>
  </form>
  ```
- `.btn-logout` CSS에 `cursor: pointer`, `font-family: inherit` 추가(버튼이 기존 링크와 동일하게 보이도록), `.logout-form { margin: 0; }` 추가(폼이 flex 헤더 레이아웃을 깨지 않도록).
- CSRF 토큰은 별도로 추가하지 않았다 - `thymeleaf-extras-springsecurity6`가 `th:action`이 있는 `<form>`에 자동으로 `_csrf` hidden 필드를 넣어준다. 기존 `order/detail.html`의 결제 승인/주문 취소 폼들도 같은 방식이라 일관성을 유지했다.

## 4. 테스트 (TDD)

`AuthControllerLogoutTest` (`OrderControllerPaymentTest`와 동일한 MockMvc + `springSecurity()` 패턴) 3건:

1. `postLogout_endsSessionAndRedirectsToLogin` - POST(+csrf) → `/auth/login?logout=true` 리다이렉트 + `unauthenticated()`
2. `getLogout_isNotHandled` - GET → 404 (수정 전 버그 경로가 여전히 지원되지 않음을 문서화 - 백엔드를 느슨하게 만든 게 아니라는 것을 테스트로 못박음)
3. `dashboard_rendersLogoutAsPostForm` - `/dashboard` 응답 본문에 `action="/auth/logout"`은 있고 `href="/auth/logout"`은 없음 (OrderService는 `@MockitoBean`으로 대체 - 통계 계산 자체는 기존 테스트가 이미 검증하므로 여기서는 화면 렌더링만 확인)

## 5. 테스트 결과 및 발견한 기존 이슈

관련 테스트(`AuthControllerLogoutTest`, `OrderControllerPaymentTest`, `PaymentServiceTest`, `PaymentIdempotencyConcurrencyTest`)는 함께 실행 시 전부 통과했다.

`./gradlew test`로 전체 테스트를 돌리면 `DashboardApiControllerTest > 관리자는 전체 사용자의 주문 통계를 받는다`가 실패하는데, 이번 변경 전(`git stash`로 수정 내용을 빼고) 전체 테스트를 돌려도 동일하게 실패하는 것을 확인했다 - 이번 로그아웃 수정과 무관한 기존 테스트 간 공유 DB 상태 의존성(실행 순서에 따라 누적되는 row 개수를 하드코딩된 값과 비교)으로 보이는 **기존에 있던 테스트 플레이키(flaky) 이슈**다. 이번 작업 범위에서 직접 고치지는 않았다.
