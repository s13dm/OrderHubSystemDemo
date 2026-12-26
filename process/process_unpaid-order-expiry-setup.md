# 📘 Process — 미결제 주문 만료 구현 (브랜치 `order-expiry-20261226`)

> 개념: `study/study_unpaid-order-expiry.md`

## 1. 테스트 먼저
빈 `OrderExpiryService`(항상 0)로 테스트 10건을 먼저 실행해 7건 실패를 확인했다. 통과한 3건은 "아무것도 취소하지 않아야 한다"를 보는 것이다.

## 2. 구현
`OrderService.expire` → `OrderExpiryService`(후보 조회, 건별 호출) → `OrderExpiryScheduler`(설정으로 켤 때만), V2 마이그레이션, 화면·API의 시스템 이력 표시.

## 3. 결과
- H2 전체 194건 통과
- 변이 확인: `expire`에서 행 잠금 제거 → 2건 실패 / 후보 조회의 결제 제외 조건 제거 → 1건 실패 (확인 후 원복)
- 실제 MySQL(확인용 스키마 `orderdb_expirycheck`): V1→V2 적용, 만료·결제 경합·이력 테스트 15건 통과. V2 파일이 없는 상태로도 같은 스키마에서 기동하는 것을 확인. 스키마는 삭제
- 하지 않은 것: 기존 `orderdb`에 V2 적용(이 브랜치를 실행하면 적용된다), 부하 테스트, Docker로 켜 보기

## 4. 겪은 문제
`build/`에 `… 2.class` 복사본이 다시 생겨 테스트가 실행되지 않았다(HANDOVER 9장의 iCloud 추정 문제). `build/` 안의 복사본만 삭제하고 재실행했다.

## 5. 켜는 방법
```bash
ORDER_EXPIRY_ENABLED=true ./gradlew bootRun
```
30분이 지난 대기중 주문이 모두 취소되므로, 남겨야 할 데이터가 있는 DB에서는 먼저 확인한다.
