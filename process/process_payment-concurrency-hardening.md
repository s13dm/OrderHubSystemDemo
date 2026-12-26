# 📗 Process — 결제 안정성 허점 수정

> 브랜치 `payment-concurrency-hardening-20261226`. 개념은 `study/study_payment-lock-and-connection-usage.md`.

## 진행한 것
1. HANDOVER 결제 후속 허점 ②③④ + 미테스트 분기를 대상으로 정함.
2. Red: 풀 1개 테스트, 경합 2건, 키 검증 6건, 제약 오류 1건 실패 확인.
3. Green: 바깥 트랜잭션 제거, 주문 행 잠금(결제/취소/상태 변경), 키 검증, catch 좁힘.

## 겪은 것
- 리포지토리를 `@MockitoSpyBean`으로 감싸 실제 메서드를 부르려다 실패 → 두 스레드가 같은 키를 다투는 실제 상황으로 바꿈.
- 풀 1개 컨텍스트는 Flyway가 커넥션 2개를 써서 기동 실패 → Flyway 연결을 분리.

## 검증
- 전체 테스트 통과, 실제 MySQL 확인용 스키마에서 결제 테스트 통과 후 스키마 삭제.

## 남은 것
- ⑤ 과거에 생긴 "결제 있음 + 주문 PENDING" 데이터 복구, 잠금 대기 초과 처리, 부하 테스트.
