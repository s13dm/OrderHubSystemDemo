# 📗 Process — 주문 목록: 상품명/주문일 기간/상태 검색

> React 프론트 작업 중단 결정(`result/HANDOVER.md` 9장, 2026-10-03) 이후 Thymeleaf 화면에 추가한 첫 기능입니다.
> 2026-10-05에 상태별 필터를 이어서 추가했습니다 (부하 테스트 실행은 보류하고 이쪽을 먼저 진행하기로 결정).
> 개념: `study/study_order-list-search-by-name-and-date-range.md`

---

## 배경

`/orders` 목록 화면(`OrderController.list`, `templates/order/list.html`)은 원래 모놀리식 앱 때부터 이미
구현되어 있었다 — React 분리 작업(0~3단계)과 무관하게 계속 동작 중이었다. 그래서 "4단계: 화면 구현" 로드맵을
Thymeleaf 기준으로 다시 보면, 주문 목록/생성/상세·취소/상품/대시보드는 **이미 전부 존재**했고 React로 새로
만들 것만 남아 있던 상태였다 (화면 자체가 미구현인 게 아니었음).

사용자에게 이 사실을 확인받은 뒤, "그럼 주문 목록에 뭘 추가하면 좋을까?"로 범위를 좁혀 **상품명 + 주문일
기간 검색**을 추가하기로 했다.

## 진행한 것

| 파일 | 역할 |
|---|---|
| `order/repository/OrderRepository.java` | `search()`(ADMIN 전체), `searchByUser()`(USER 본인) — 상품명/기간/상태 선택적 조건 `@Query` 2개 |
| `order/service/OrderService.java` | `searchOrdersForUser()` — 권한 분기 + `LocalDate`→`LocalDateTime` 변환(종료일은 `LocalTime.MAX`까지 포함) + `status` 전달 |
| `order/controller/OrderController.java` | `list()`에 `productName`/`startDate`/`endDate`/`status` 쿼리 파라미터, 시작일>종료일이면 에러 메시지 + 날짜 조건 무시. `status`는 `String`으로 받아 빈 문자열→`null` 변환(이유: study 문서 5장) |
| `templates/order/list.html` | 검색 폼(GET, `/orders`로 그대로 제출) + 상태 `<select>`("전체" 포함), 검색 조건 입력값 유지, 결과 없을 때 문구를 검색 여부에 따라 다르게 표시 |
| `order/controller/OrderListSearchTest.java` | 상품명/기간/조합/잘못된 기간/권한 범위(5건) + 상태 검색/전체/상품명+상태 조합(3건) — 총 8건 |

## 검증

- `./gradlew test --tests '*OrderListSearchTest*'` → 8건 통과 (상품명/기간 검색 5건 + 상태 필터 3건)
- `./gradlew test` (전체) → 101건 통과, 실패 0 (기존 테스트 회귀 없음)
- 실제 브라우저 확인은 하지 않음 — `prefers-manual-run-instructions` 메모리에 따라 실행은 사용자가 직접 함
  (`./gradlew bootRun`으로 확인 가능, `study/study_3.md` §12 참고 — 로컬 MySQL 접속 전제)

## 결정 사항

| 결정 | 이유 |
|---|---|
| 파생 쿼리 메서드 대신 `@Query` + `:param IS NULL OR 조건` | 조건 조합(상품명만/기간만/상태만/조합/없음)마다 메서드를 따로 만들면 비현실적 |
| 시작일 > 종료일 검증을 컨트롤러에서 | 비즈니스 규칙이 아니라 사용자 입력 실수를 보정하는 UX에 가까움 — 서비스까지 내려보낼 필요 없음 |
| 검색 폼을 GET으로 `/orders`에 제출 | 검색 결과에 북마크/새로고침/뒤로가기가 자연스럽게 동작하고, CSRF 토큰도 필요 없음(GET은 CSRF 보호 대상 아님) |
| 날짜 검증 테스트는 JPQL 벌크 UPDATE로 `createdAt` 조작 | `@Column(updatable = false)`라 일반 `save()`로는 안 바뀜 — 자세한 원인은 study 문서 참고 |
| 상태 파라미터를 `OrderStatus`가 아니라 `String`으로 받음 | "전체" 옵션이 빈 문자열을 제출하는데 `OrderStatus`로 바로 받으면 바인딩 예외 — study 문서 5장 참고 |

## 남은 것

- [x] 주문 상태별 필터 — 2026-10-05 완료 (이 문서)
- [ ] 다음 후보: 페이지네이션(주문이 많아질 경우) — 이번엔 범위에서 제외
- [x] ~~"4단계: 화면 구현" 로드맵~~ — Thymeleaf 기준으로는 이미 전부 구현되어 있었음을 확인. 앞으로는
      화면별로 필요한 기능 개선 단위로 작업 (이번처럼)
