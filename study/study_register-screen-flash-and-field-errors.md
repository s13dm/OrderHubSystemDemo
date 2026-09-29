# 📕 Study — 회원가입 화면: 필드별 오류 재사용, 일회성 플래시 메시지

> `study_20260927_7.md`가 "fetch 래퍼와 세션/CSRF 골격"이었다면, 이 문서는 4단계 첫 화면(회원가입)을
> 만들며 나온 두 가지 재사용 가능한 패턴을 짧게 정리한 노트입니다.

---

## 1. 클라이언트에서 검증을 다시 하지 않는 이유

회원가입 폼은 비밀번호 길이, 이메일 형식 같은 **형식 검증을 프론트에서 다시 하지 않는다.** 서버(`RegisterRequest`)가
이미 검증하고, 실패하면 `400 VALIDATION_FAILED` + `fieldErrors`로 어떤 필드가 왜 틀렸는지 내려준다
(`result/api-spec.md` 3장). 같은 규칙을 프론트에도 적으면 두 곳의 규칙이 **다르게 바뀔 위험**이 생긴다 — 예를 들어
서버의 "비밀번호 6자 이상" 규칙이 8자로 바뀌었는데 프론트 코드를 깜빡 잊고 안 바꾸면, 화면에서는 통과됐는데
서버에서 거절되는 상황이 생긴다. ("서버가 유일한 진실" — `study_4.md`)

## 2. `getFieldError()` — 필드별 오류를 한곳에서 찾기

```ts
export function getFieldError(fieldErrors: FieldError[] | undefined, field: string): string | undefined {
  return fieldErrors?.find((e) => e.field === field)?.message
}
```

회원가입뿐 아니라 앞으로 만들 주문 생성, 상품 등록 폼도 모두 같은 모양의 `fieldErrors`를 받는다. 이 조회 로직을
각 폼에서 반복해서 짜면 필드명 오타 같은 실수가 나기 쉬워서, `api/fieldErrors.ts` 한곳에 모으고 단위 테스트
3건(정상 조회 / 없는 필드 / `fieldErrors` 자체가 `undefined`인 경우)으로 검증했다.

## 3. 회원가입 성공 → 로그인 화면에 "일회성" 성공 메시지 전달

기존 화면은 리다이렉트 후 한 번만 보이는 메시지(Flash Attribute)로 "회원가입이 완료되었습니다"를 보여줬다
(`study_1.md` §10 PRG 패턴). SPA에는 서버 세션에 잠깐 담아두는 Flash Attribute가 없으므로, 같은 효과를
React Router의 **네비게이션 state**로 낸다.

```ts
navigate('/login', { state: { registered: true } })
```

```ts
const justRegistered = Boolean((location.state as { registered?: boolean } | null)?.registered)
```

- 이 state는 `history.state`에만 남고 URL에는 드러나지 않는다(쿼리 파라미터로 하면 새로고침 후에도 남아
  계속 보이는 문제가 생긴다).
- 브라우저 새로고침을 하면 state가 사라져 메시지가 다시 뜨지 않는다 — Flash Attribute가 "한 번만 보이는" 것과
  같은 성질이다.

---

## ✅ 이해도 점검 체크리스트

- [ ] 프론트에서 서버와 같은 형식 검증을 반복하지 않는 이유를 설명할 수 있는가?
- [ ] `getFieldError()`를 여러 폼이 공유하게 만든 이유를 설명할 수 있는가?
- [ ] React Router의 네비게이션 state가 서버의 Flash Attribute와 어떤 점에서 비슷한지 설명할 수 있는가?
