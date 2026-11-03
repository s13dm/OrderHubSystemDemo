# 📕 Study — 주문 상태 머신: 종료 상태(COMPLETED/CANCELLED)에서는 전이를 막아야 하는 이유

> 짧은 노트. `result/HANDOVER.md` 9장 로드맵 2번("주문 상태 머신과 허용 상태 전이 명시")의
> 첫 조각으로, 가장 기초적인 규칙 하나(종료 상태는 되돌릴 수 없다)만 먼저 다룹니다.

---

## 1. 배경/문제

`cancel()`은 이미 COMPLETED 주문의 취소를 막는다. 그런데 관리자용 임의 상태 변경인
`updateStatus()`엔 같은 제약이 없어서, 관리자가 COMPLETED 주문을 PROCESSING으로,
CANCELLED 주문을 COMPLETED로 되돌릴 수 있었다. 두 메서드가 "주문의 상태를 바꾼다"는
같은 일을 하면서 보호 규칙만 서로 달랐던 것이다.

## 2. 왜 종료 상태는 보호해야 하는가

COMPLETED/CANCELLED는 단순 라벨이 아니라 **부수효과(재고 복구, 이력 기록)가 이미
끝났다는 신호**다. 이걸 되돌리면:

- 이력(`OrderStatusHistory`)에 "완료→처리중"처럼 앞뒤가 안 맞는 레코드가 남고
- 재고는 이미 복구/소진된 상태에서 다시 건드리면 어긋난다 — 실제로 수정 전 코드에서
  CANCELLED→COMPLETED로 바꾸는 경로는 재고를 다시 차감하지 않으므로, 재고 수량과
  실제 주문량이 맞지 않게 된다.

## 3. 수정 방법

"바꾸기 전 상태가 종료 상태이면서, 실제로 다른 상태로 바꾸려는 경우"만 막는다.
같은 상태를 다시 선택하는 것(no-op)은 통과시킨다 — 기존에 있던
"`previousStatus != status`일 때만 이력을 기록한다"는 규칙과 같은 선상이다.

```java
if (previousStatus != status && isTerminal(previousStatus)) {
    throw new IllegalStateException("완료 또는 취소된 주문은 상태를 변경할 수 없습니다");
}
```

## 4. 테스트로 검증 (Red → Green)

- **Red**: COMPLETED 주문에 `updateStatus(..., PROCESSING)`을 호출하면 (수정 전)
  예외 없이 조용히 성공해버린다 — 기대한 예외가 나지 않아 테스트가 실패한다.
- **Green**: 가드 추가 후 `IllegalStateException` 발생, 이력 저장소/상품 서비스는
  호출되지 않음(`verifyNoInteractions`)을 함께 확인.
- 같은 상태로의 no-op 변경은 여전히 허용되는지도 별도 테스트로 확인했다(변이 확인에
  해당 — 가드 조건에서 `previousStatus != status`를 빼면 이 테스트가 실패해야 한다).

## 5. 수정 전/후 비교

| 시나리오 | 수정 전 | 수정 후 |
|---|---|---|
| COMPLETED → PROCESSING (관리자) | 성공 (버그) | `IllegalStateException` |
| CANCELLED → COMPLETED (관리자) | 성공, 재고 미조정 (버그) | `IllegalStateException` |
| COMPLETED → COMPLETED | 성공(no-op) | 그대로 성공(no-op) |

## 6. 이 노트가 다루지 않는 것

"허용된 모든 전이표"(예: PENDING에서 바로 COMPLETED로 건너뛸 수 있는지)는 다루지
않는다. 지금은 가장 명확한 규칙 하나(종료 상태는 못 되돌린다)만 넣었고, 나머지
전이 규칙은 실제로 필요해지면 추가한다 — 당장 필요하지 않은 제약을 미리 만들지
않는다.

---

## ✅ 이해도 점검 체크리스트

- [ ] `cancel()`과 `updateStatus()`가 왜 같은 "종료 상태 보호" 개념을 공유해야
      하는지 설명할 수 있는가?
- [ ] no-op(같은 상태로 재설정)을 막지 않은 이유를 설명할 수 있는가?
- [ ] 이 수정이 아직 막지 않는 전이(예: PENDING→COMPLETED 직행)가 왜 범위
      밖인지 설명할 수 있는가?
