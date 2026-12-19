# 📗 Process — 주문 상태 머신: 허용 전이표 도입

> 브랜치 `order-status-state-machine-20261219`. 개념은 `study/study_order-status-transition-table-in-enum.md`.

## 배경
HANDOVER 9장에 "종료 상태 가드만 있고 전체 전이표가 없다"가 남아 있었고, 다음 과제로 주문 상태 머신을 선택했다.

## 진행한 것
1. `origin/main`에서 새 브랜치를 땄다(로컬 `main`은 10커밋 뒤처져 있었음).
2. 현황 조사: `updateStatus`는 종료 상태만 검사, `cancel`은 자체 `if`, `completeAfterPayment`는 `COMPLETED`만 확인. 화면 컨트롤러는 `IllegalStateException`을 catch하지 않음을 발견.
3. Red: 서비스 테스트 3건 + 컨트롤러 1건 + 전이표 테스트 작성 → 서비스 2건·컨트롤러 1건 실패, 전이표 테스트는 컴파일 실패 확인.
4. Green: `OrderStatus`에 전이표 추가, `OrderService.validateTransition`으로 3개 경로 통일, 컨트롤러 catch 추가, 상세 화면 select를 `selectableStatuses()`로 제한. 기존 `isTerminal()` 헬퍼는 enum으로 이동.
5. 변이 확인 2종 후 원복.

## 검증
- 전체 `./gradlew test` 160건 통과(기존 152 + 신규 8: 전이표 4, 서비스 3, 컨트롤러 1).
- 변이 ① 전이표에 `PROCESSING→PENDING` 추가 → 4건 실패. ② 컨트롤러 catch 제거 → 1건 실패.
- **직접 확인하지 못한 것**: 브라우저에서 상세 화면의 select가 실제로 줄어드는지(템플릿 렌더링은 테스트하지 않음 — 모델 값만 단위로 검증).

## 결정 사항
- PENDING → COMPLETED 직행 허용(결제 흐름 때문), PROCESSING → PENDING 불허.
- 취소된 주문의 `completeAfterPayment`는 "이미 취소된 주문입니다"로 거부 — 결제 후속 허점 ④(안쪽 트랜잭션 재검사)의 상태 재검사 부분을 해소.
- 상태 머신 라이브러리는 도입하지 않음(상태 4개).

## 남은 것
- 결제와 취소가 실제로 경합하는 동시성 재현 테스트.
- 전이 규칙이 늘면 경로별(관리자/결제/사용자 취소) 허용 표로 확장 검토.
