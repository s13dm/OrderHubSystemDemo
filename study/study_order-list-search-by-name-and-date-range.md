# 📕 Study — 주문 목록 검색: 선택적 조건 쿼리와 `updatable=false`가 테스트에 미친 영향

> React 프론트 작업을 중단하고 Thymeleaf로 돌아온 뒤(`result/HANDOVER.md` 9장 "2026-10-03 결정") 처음 추가한
> 기능입니다. 기능 자체는 간단하지만, 구현/테스트 과정에서 나온 두 가지는 다른 화면에도 반복될 만해 정리합니다.

---

## 📑 목차

1. [배경/문제](#1-배경문제)
2. [해결 방법 — 선택적 조건을 하나의 쿼리로](#2-해결-방법--선택적-조건을-하나의-쿼리로)
3. [잘못된 기간(시작일 > 종료일)을 어디서 막을까](#3-잘못된-기간시작일--종료일을-어디서-막을까)
4. [테스트로 검증하다 만난 함정 — `updatable = false`](#4-테스트로-검증하다-만난-함정--updatable--false)
5. [상태 필터 추가 — 빈 문자열을 enum으로 바인딩할 수 없는 문제](#5-상태-필터-추가--빈-문자열을-enum으로-바인딩할-수-없는-문제)
6. [✅ 이해도 점검 체크리스트](#6-이해도-점검-체크리스트)

---

## 1. 배경/문제

`/orders` 목록 화면은 처음부터(React 분리 작업 이전의 원래 모놀리식 앱부터) 있었지만, 항상 **전체 목록**만 보여줬다.
주문이 쌓이면 원하는 주문을 찾을 방법이 브라우저 Ctrl+F뿐이었다. 사용자 요청: "상품명이랑 주문일 기간 둘 다
검색되게" — 두 조건을 **각각 단독으로도, 함께도** 쓸 수 있어야 한다.

## 2. 해결 방법 — 선택적 조건을 하나의 쿼리로

Spring Data JPA의 쿼리 메서드 이름(`findByProductNameContainingAndCreatedAtBetween` 같은)으로는 "조건이 있을
수도, 없을 수도 있다"를 표현할 수 없다. 상품명만 검색/기간만 검색/둘 다 검색을 전부 지원하려면 조합마다 메서드를
따로 만들어야 해서 비현실적이다.

대신 `@Query`에 **"파라미터가 null이면 그 조건을 통과시킨다"**는 패턴을 직접 썼다 (`OrderRepository.search`,
`searchByUser`):

```java
@Query("SELECT o FROM Order o WHERE " +
        "(:productName IS NULL OR LOWER(o.productName) LIKE LOWER(CONCAT('%', :productName, '%'))) AND " +
        "(:startDateTime IS NULL OR o.createdAt >= :startDateTime) AND " +
        "(:endDateTime IS NULL OR o.createdAt <= :endDateTime) " +
        "ORDER BY o.createdAt DESC")
```

- `:param IS NULL OR 실제조건` 형태로, null인 조건은 `TRUE`가 되어 WHERE절에서 사실상 사라진다.
- `LIKE %:param%` 문법은 JPQL에 없다 — `CONCAT('%', :param, '%')`로 와일드카드를 직접 조립해야 한다.
- `LOWER(...)`로 감싸 영문 상품명이 섞여도 대소문자 구분 없이 검색되게 했다.

> 💡 **이 방식의 한계**: 조건이 2~3개일 때는 괜찮지만, 조건이 계속 늘어나면(정렬 기준 선택, 상태 필터까지 추가 등)
> 문자열로 짠 JPQL이 금방 읽기 어려워진다. 그 시점이 되면 Spring Data의 **Specification**(조건을 객체로
> 조합하는 방식)으로 옮기는 게 낫다. 지금은 조건이 적어서 Specification 도입이 오히려 과한 추상화라고 판단했다.

서비스 계층(`OrderService.searchOrdersForUser`)에서는 기존 `getOrdersForUser`와 동일하게 **ADMIN은 전체,
USER는 본인 것만** 분기한다 — 권한 검사 위치를 서비스에 두는 기존 원칙(`study/study_20260927_4.md`)을 그대로
따른 것이다. 화면의 날짜 입력(`<input type="date">`, `LocalDate`)과 `Order.createdAt`(`LocalDateTime`)의
단위 차이는 서비스에서 변환한다 — 종료일은 `LocalTime.MAX`(23:59:59.999...)를 붙여야 "그날 하루 전체"가
포함된다 (자정 00:00:00으로 두면 그날 주문이 전부 범위 밖으로 빠진다).

## 3. 잘못된 기간(시작일 > 종료일)을 어디서 막을까

시작일이 종료일보다 늦은 채로 그대로 쿼리에 넘기면 `WHERE createdAt >= 늦은날 AND createdAt <= 이른날`이 되어
**항상 0건**이 나온다. 사용자 입장에서는 "분명 주문을 만들었는데 검색하면 아무것도 안 나온다"는 당황스러운
상황이다.

컨트롤러(`OrderController.list`)에서 미리 검사해서, 이 경우에는:
1. 에러 메시지("시작일은 종료일보다 늦을 수 없습니다...")를 보여주고
2. 날짜 조건 없이(상품명 조건만) 다시 검색한다

서비스나 Repository가 아니라 **컨트롤러**에서 막은 이유: 이건 "비즈니스 규칙 위반"이 아니라 "사용자 입력 실수를
화면에서 바로잡아 주는 UX"에 가깝다. 서비스까지 내려보내 예외를 던지고 잡는 것보다, 검색 폼을 다루는 계층에서
바로 보정하는 게 더 단순하다.

## 4. 테스트로 검증하다 만난 함정 — `updatable = false`

기간 검색을 테스트하려면 `createdAt`이 서로 다른 주문이 필요하다. 그런데 `Order.createdAt`에는:

```java
@Column(updatable = false) // 최초 생성 시각 - 변경 불가
private LocalDateTime createdAt;
```

이 붙어 있다. 처음에는 "주문을 저장한 뒤 `order.setCreatedAt(과거날짜)`로 바꾸고 다시 `save()`하면 되겠지"라고
생각했는데, 테스트가 **이상하게** 실패했다 — 분명 10일 전으로 바꾼 주문이 "최근 2일" 검색 결과에 계속 끼어
나왔다.

**원인**: `updatable = false`는 Hibernate가 엔티티의 변경을 감지해서(Dirty Checking) 자동으로 만드는 UPDATE
문에서 그 컬럼을 아예 제외시킨다. 즉 `setCreatedAt()`으로 메모리 값은 바뀌지만, `save()`가 실제로 날리는 SQL의
`SET` 절에는 `created_at`이 끼지 않는다 — DB에는 처음 INSERT된 값(생성 시각)이 그대로 남는다. 그 상태에서
검색 쿼리가 DB를 다시 읽으면 당연히 원래 시각 기준으로 판단한다.

**해결**: 엔티티 변경 감지를 거치지 않는 **JPQL 벌크 UPDATE**로 직접 SQL을 날렸다.

```java
em.createQuery("UPDATE Order o SET o.createdAt = :createdAt WHERE o.id = :id")
        .setParameter("createdAt", createdAt)
        .setParameter("id", order.getId())
        .executeUpdate();
```

벌크 UPDATE는 "엔티티 상태를 추적해서 자동으로 UPDATE를 만드는" 경로가 아니라 **그 자체로 완결된 SQL 명령**이라
`updatable = false`의 영향을 받지 않는다. 다만 이 벌크 UPDATE는 1차 캐시(영속성 컨텍스트)를 모른 채 DB만
바꾸기 때문에, 이미 메모리에 올라와 있는 `order` 객체는 여전히 예전 `createdAt`을 들고 있다. 그래서 마지막에
`em.refresh(order)`로 DB 값을 다시 읽어와 메모리 상태까지 맞춰줬다.

> ⚠️ **왜 `em.clear()`가 아니라 `em.refresh(order)`인가**: `em.clear()`는 영속성 컨텍스트에 올라온 **모든**
> 엔티티를 통째로 detach시킨다 — 테스트에서 `@BeforeEach`에 만들어둔 `product` 필드 같은 것까지 영향을 받아
> 부작용이 넓어진다. `em.refresh(order)`는 그 엔티티 하나만 DB 기준으로 다시 맞추므로 영향 범위가 훨씬 좁다.

## 5. 상태 필터 추가 — 빈 문자열을 enum으로 바인딩할 수 없는 문제

상품명/기간 검색에 이어 **상태별 필터**(2026-10-05)를 추가하면서, `OrderRepository.search`/`searchByUser`에
네 번째 선택적 조건(`:status IS NULL OR o.status = :status`)을 똑같은 패턴으로 추가했다. 그런데 컨트롤러
파라미터를 처음엔 `@RequestParam(required = false) OrderStatus status`로 받았다가 문제가 생겼다.

화면의 `<select name="status">`에서 **"전체"** 옵션은 `<option value="">전체</option>`로 만든다 — 값이
없는 게 아니라 **빈 문자열**이다. 사용자가 "전체"를 고르면 요청은 `GET /orders?status=`(파라미터는 있지만
값이 빈 문자열)로 간다. 이건 "파라미터가 아예 없는" 경우(이 경우엔 `required=false`가 `null`을 넣어준다)와
**다르게 취급**된다 — 파라미터 자체는 존재하므로 Spring이 `Enum.valueOf(OrderStatus.class, "")`를 시도하고,
빈 문자열은 어떤 enum 상수와도 일치하지 않아 변환 예외가 난다.

**해결**: 상품명과 똑같은 패턴을 썼다. 컨트롤러는 `status`를 `OrderStatus`가 아니라 **`String`으로 받고**,
빈 문자열/공백이면 `null`로, 아니면 `OrderStatus.valueOf(status)`로 직접 변환한다.

```java
OrderStatus statusFilter = (status == null || status.isBlank()) ? null : OrderStatus.valueOf(status);
```

> 💡 이미 있던 `updateStatus()`(POST, 상태 변경)의 `@RequestParam OrderStatus status`가 지금까지 이 문제를
> 안 겪은 이유: 그 폼의 `<select>`는 "전체" 같은 빈 옵션이 없고 실제 상태값만 선택지로 두기 때문이다. **같은
> `OrderStatus` 바인딩이라도, 그 파라미터가 "선택 안 함"을 표현해야 하는지가 바인딩 방식을 가른다.**

## 6. ✅ 이해도 점검 체크리스트

- [ ] `:param IS NULL OR 조건` 패턴이 "선택적 필터"를 어떻게 표현하는지 설명할 수 있는가?
- [ ] JPQL에서 `LIKE %:param%`이 왜 안 되고 `CONCAT`을 써야 하는지 설명할 수 있는가?
- [ ] 조건이 많아지면 왜 Specification으로 옮기는 게 나은지 설명할 수 있는가?
- [ ] 종료일을 검색 범위에 포함시킬 때 `LocalTime.MAX`를 붙이는 이유를 설명할 수 있는가?
- [ ] `@Column(updatable = false)`가 "엔티티를 고쳐서 save()"하는 경로와 "JPQL 벌크 UPDATE" 경로에 각각
      어떤 영향을 주는지 설명할 수 있는가?
- [ ] `em.clear()`와 `em.refresh(entity)`의 영향 범위 차이를 설명할 수 있는가?
- [ ] "파라미터가 없음"과 "파라미터는 있지만 빈 문자열"이 Spring의 `@RequestParam` enum 바인딩에서 왜
      다르게 취급되는지 설명할 수 있는가?
