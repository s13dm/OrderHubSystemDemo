# 📗 Process — 4단계 첫 화면: 회원가입

> `result/idea.md` 4단계(화면 구현) 진행 기록입니다. 로그인은 3단계에서 이미 실동작했으므로,
> 순서상 다음인 회원가입 화면부터 만들었습니다. 개념: `study/study_register-screen-flash-and-field-errors.md`

---

## 진행한 것

| 파일 | 역할 |
|---|---|
| `src/api/auth.ts` (`register`) | `POST /api/auth/register` 호출 |
| `src/api/types.ts` (`RegisterPayload`) | 요청 타입 (백엔드 `RegisterRequest`와 필드 일치, `role` 없음) |
| `src/api/fieldErrors.ts` + 테스트 3건 | `fieldErrors` 배열에서 특정 필드 메시지를 찾는 공용 함수 (앞으로 주문/상품 폼도 재사용) |
| `src/pages/RegisterPage.tsx` | 회원가입 폼. 성공 시 로그인 화면으로 이동 + 성공 메시지 전달 |
| `src/pages/LoginPage.tsx` | 회원가입 성공 메시지 표시, 회원가입 링크 추가 |
| `src/App.tsx` | `/register` 라우트 추가 |

## 검증

- `npx tsc -b`, `npx vitest run`(9건, 신규 3건 포함), `npx vite build` 모두 통과.
- **이번엔 실제 dev 서버/Docker를 직접 띄워 확인하지 않았다** — 사용자가 "실행은 직접 하겠다"고 정정한 이후라,
  타입 체크·단위 테스트·코드 재검토로 검증을 대신했다. 실제 화면 동작 확인은 사용자가 직접 `npm run dev` +
  `docker compose up`으로 확인할 수 있다.
- 코드 재검토로 확인한 것: `fieldErrors` 필드명(`username`/`password`/`confirmPassword`/`email`)이
  백엔드 `RegisterRequest`와 정확히 일치하는지, 중복(409)·비밀번호 불일치(400)는 `fieldErrors`가 없어
  일반 오류 문구로 떨어지는지, CSRF 쿠키가 `/register` 진입 시 `AuthProvider`의 `/api/auth/me` 호출로
  이미 확보되어 있는지.

## 결정 사항

| 결정 | 이유 |
|---|---|
| 클라이언트 측 비밀번호 형식 재검증 없음 | 서버가 유일한 진실 — 규칙 이원화 방지 |
| 성공 메시지는 라우터 `state`로 전달 | 서버 Flash Attribute와 같은 "1회성" 성질, URL에 남지 않음 |
| 가입 후 자동 로그인 안 함 | 기존 화면 동작 유지 |

## 남은 것

- [ ] 다음: 주문 목록 화면
