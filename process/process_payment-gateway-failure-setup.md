# 📕 Process — 결제 실패·PG 타임아웃 재현과 복구

> 가짜 PG에 거절·타임아웃을 넣고, `PENDING` → 확정 구조로 바꾼 과정. 개념은 `study/study_payment-gateway-unknown-result.md`.

## 목차
1. 테스트 설계
2. 진행 과정
3. 결과
4. 직접 해보기

## 1. 테스트 설계
PG만 `@MockitoBean`으로 바꾸고 DB는 실제로 커밋한다. 거절 / 타임아웃 / 조회 결과 3종 / 만료 / 트랜잭션 밖 호출.

## 2. 진행 과정
1. 상태 컬럼·인터페이스 뼈대만 넣고 테스트 9건 작성 → **9건 모두 실패**(Red)
2. 구현 후 1건 실패: H2에 `uk_payments_order` 인덱스가 남아 재결제 거부 → V3에서 FK를 떼고 다시 걸기
3. 기존 테스트 수정: `PaymentOrderConsistencyTest`는 "실패 시 결제도 롤백"에서 "`PENDING`으로 남고 나중에 확정"으로 **보장 내용이 바뀌었다**
4. 취소와 결제 시작이 겹치는 테스트 추가, 실제 MySQL에서 잠금 조회를 빼면 실패하는 것 확인
5. 화면·스케줄러·거절 메시지 테스트 추가

## 3. 결과
- H2 전체 211건 통과
- 실제 MySQL 9.4 확인용 스키마: 결제·만료 테스트 통과, 기존 결제가 있는 V2 스키마에 V3 적용 확인(기존 행은 `APPROVED`). 확인 후 스키마 삭제, `orderdb`는 건드리지 않음
- 변이 확인: 만료의 `PENDING` 재확인 제거 → 1건 실패, 잠금 조회 제거(MySQL) → 1건 실패
- 하지 않은 것: 브라우저 직접 확인, Docker 실행, 부하 테스트

## 4. 직접 해보기
```bash
PAYMENT_GATEWAY_MODE=timeout-after-approval ./gradlew bootRun
```
결제하면 "확인 중"이 뜨고, 1분~1분 30초 뒤 새로고침하면 완료된다. 다른 값: `decline`, `timeout-before-request`.
**이 브랜치를 실행하면 로컬 `orderdb`에 V3(와 아직 안 됐다면 V2)가 적용된다.**
