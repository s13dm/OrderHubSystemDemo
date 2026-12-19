# 📕 Study — 주문 상태 머신: 허용 전이표를 enum 한 곳에 두는 이유

> 종료 상태 가드(12단계)에서 한 걸음 더 나가, "어느 상태에서 어느 상태로 갈 수 있는가"를 `OrderStatus` enum의
> 표 하나로 정의하고 `updateStatus`·`cancel`·결제 완료가 모두 그 표를 보게 만든 기록.

## 📑 목차
1. 배경/문제
2. 원인 — 규칙이 흩어져 있었다
3. 해결 방법 — 전이표를 상태 자신에게
4. 테스트로 검증
5. 수정 전/후 비교
6. 결정 사항과 다루지 않은 것
7. 체크리스트

---

## 1. 배경/문제

12단계에서 `updateStatus()`에 "종료 상태(COMPLETED/CANCELLED)는 못 바꾼다" 가드를 넣었다. 그런데 전체를 다시 보니 같은 계열의 구멍이 더 있었다.

| 경로 | 남아 있던 구멍 |
|---|---|
| 관리자 `updateStatus` | `PROCESSING → PENDING` 같은 **되돌리기**가 가능 |
| 결제 승인 후 `completeAfterPayment` | `COMPLETED`만 확인하고 `setStatus` → **CANCELLED 주문도 COMPLETED로 되살릴 수 있음** |
| 화면 `POST /orders/{id}/status` | 서비스가 던지는 `IllegalStateException`을 catch하지 않아 **500 에러** |
| 화면 상세 select | 갈 수 없는 상태까지 전부 보여줘서 관리자가 실패할 요청을 쉽게 만듦 |

## 2. 원인 — 규칙이 흩어져 있었다

"주문 상태를 누가 어떻게 바꿀 수 있는가"가 메서드마다 따로 `if`로 쓰여 있었다. 하나를 고칠 때 다른 곳을 놓치기 쉽고, 새 경로(결제)가 생길 때마다 규칙을 새로 떠올려야 한다. 12단계 가드가 `updateStatus` 한 곳에만 있었던 것이 그 증거다.

## 3. 해결 방법 — 전이표를 상태 자신에게

```
PENDING    → PROCESSING, COMPLETED(결제 승인), CANCELLED
PROCESSING → COMPLETED, CANCELLED          (PENDING으로 되돌리기 불가)
COMPLETED  → (없음)
CANCELLED  → (없음)
```

- `OrderStatus.canTransitionTo(next)` / `isTerminal()` / `selectableStatuses()` — 표의 실체는 enum 안의 `switch` 한 곳.
- `OrderService.validateTransition(from, to)`가 표를 보고 예외 메시지만 만든다. `updateStatus`, `cancel`, `completeAfterPayment`가 모두 이것을 호출한다.
- 같은 상태로의 전이(no-op)는 항상 허용 — 화면에서 같은 값을 다시 선택해도 에러가 아니다(이력도 안 남김).
- 화면: select는 `selectableStatuses()`만 보여주고(UX), 서버 검사가 최종 방어선이다. 컨트롤러는 `IllegalStateException`을 Flash 메시지로 변환한다.

**왜 enum인가?** "이 상태에서 어디로 갈 수 있나"는 상태 자신이 아는 규칙이고 DB·서비스 없이 순수하게 판단된다(study_2의 "규칙은 데이터 가까이"). 그래서 단위 테스트도 스프링 없이 16개 조합을 전부 돌릴 수 있다.

**왜 State 패턴/라이브러리(Spring Statemachine)가 아닌가?** 상태 4개·전이 6개에 부수효과(재고 복구, 이력)는 서비스가 이미 담당한다. 지금 규모에선 표 하나가 가장 읽기 쉽다. 상태가 늘고 전이마다 다른 동작이 붙으면 그때 고려한다.

## 4. 테스트로 검증

- `OrderStatusTransitionTest` — 4×4 = 16개 조합을 기대표와 비교(표에 없는 조합까지 전부), 종료 상태, select 목록.
- `OrderServiceTest` — `PROCESSING→PENDING` 거부, `PENDING→PROCESSING` 정상 + 이력, 취소된 주문의 `completeAfterPayment` 거부.
- `OrderStatusChangeErrorHandlingTest` — 전이 위반 시 화면이 500이 아니라 리다이렉트 + `errorMsg`.
- Red: 서비스 2건·컨트롤러 1건이 수정 전 코드에서 실패(전이표 테스트는 메서드가 없어 컴파일 실패).
- 변이 확인: ① `PROCESSING`의 허용 목록에 `PENDING`을 넣으면 4건 실패 ② 컨트롤러의 `IllegalStateException` catch를 빼면 1건 실패. 둘 다 원복 후 전체 160건 통과.

## 5. 수정 전/후 비교

| | 수정 전 | 수정 후 |
|---|---|---|
| 규칙 위치 | 메서드마다 흩어진 `if` | `OrderStatus` 전이표 1곳 |
| PROCESSING → PENDING | 허용 | 거부 |
| 취소 주문 + 결제 완료 경로 | COMPLETED로 되살아남 | 거부 |
| 화면 전이 위반 | 500 | 안내 메시지 |
| 화면 select | 모든 상태 | 갈 수 있는 상태만 |

## 6. 결정 사항과 다루지 않은 것

- **PENDING → COMPLETED 직행은 허용**: 결제 승인이 PENDING 주문을 바로 COMPLETED로 만들기 때문(PROCESSING을 거치지 않음). 관리자 화면에서도 같은 표를 쓰므로 직행이 가능하다. 관리자만 PROCESSING을 거치게 하려면 "경로별 허용 표"가 필요한데, 지금은 과하다고 판단.
- **PROCESSING → PENDING 불허**: 처리 시작 후 되돌리면 이력이 "처리중 → 대기중"으로 남아 의미가 흐려진다. 필요하면 취소 후 재주문이 흐름상 맞다.
- 다루지 않음: 상태 전이의 **동시성**(두 요청이 동시에 같은 주문의 전이를 시도) — 현재는 `Order`에 `@Version`이 있는 낙관적 락에 의존. 결제와 취소가 경합할 때의 실제 재현 테스트는 아직 없다.
- 다루지 않음: 상태 전이를 DB 제약(트리거 등)으로도 막는 것.

## ✅ 체크리스트

- [ ] 규칙이 여러 메서드에 흩어지면 왜 위험한지 설명할 수 있다 (12단계가 `updateStatus`에만 있던 사례)
- [ ] 전이표에서 "자기 자신으로의 전이"를 허용한 이유를 설명할 수 있다
- [ ] 화면 select 제한과 서버 검증 중 어느 쪽이 최종 방어선인지, 왜 둘 다 두는지 설명할 수 있다
- [ ] 표를 enum에 두는 것과 Spring Statemachine 같은 도구를 쓰는 것의 선택 기준을 말할 수 있다
- [ ] 전이 순서(PENDING → COMPLETED 직행)가 결제 흐름 때문에 허용된 이유를 설명할 수 있다
