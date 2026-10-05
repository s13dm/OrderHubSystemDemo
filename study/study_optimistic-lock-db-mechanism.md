# 📕 Study — 낙관적 락이 DB 레벨에서 실제로 일어나는 일 + k6 smoke 모드

> `study/study_20260927.md` §4가 "왜 안내 메시지를 택했는가"(설계 판단)였다면, 이 문서는 그 판단의 전제인
> **"`@Version` 충돌이 실제로 어떤 SQL로 어떻게 일어나는가"**를 더 깊이 풀어쓴 노트입니다.
> `loadtest/order_concurrency_test.js`(주문 동시성 측정 스크립트)를 준비하며 나온 질문에 답하는 과정에서
> 정리했습니다.

---

## 📑 목차

1. [배경 — 무엇에 대한 설명인가](#1-배경--무엇에-대한-설명인가)
2. [`@Version` 필드는 평범한 컬럼일 뿐이다](#2-version-필드는-평범한-컬럼일-뿐이다)
3. [조회 → 메모리 수정 → 커밋, 그리고 실제 UPDATE SQL](#3-조회--메모리-수정--커밋-그리고-실제-update-sql)
4. [두 트랜잭션이 동시에 들어오면 — 타임라인으로 보기](#4-두-트랜잭션이-동시에-들어오면--타임라인으로-보기)
5. [왜 "진짜 동시 덮어쓰기"는 물리적으로 안 일어나는가](#5-왜-진짜-동시-덮어쓰기는-물리적으로-안-일어나는가)
6. [k6 smoke 모드(`--env SMOKE=1`)는 무엇을 검증하는가](#6-k6-smoke-모드---env-smoke1는-무엇을-검증하는가)
7. [✅ 이해도 점검 체크리스트](#7-이해도-점검-체크리스트)

---

## 1. 배경 — 무엇에 대한 설명인가

`loadtest/order_concurrency_test.js`는 같은 상품(Product) 1개에 여러 요청을 동시에 몰아넣어 낙관적 락
충돌률을 측정하려고 만든 스크립트다(`process/process_order-conflict-load-test.md`). 이 스크립트를 실행하기
전에 "애초에 이 충돌이 DB에서 어떻게 일어나는 현상인가"를 짚고 넘어간다.

## 2. `@Version` 필드는 평범한 컬럼일 뿐이다

```java
// Product.java
@Version
private Long version;
```

`@Version`은 마법이 아니다. `products` 테이블에 `version BIGINT` 컬럼 하나를 추가할 뿐이고, Hibernate가 이
컬럼을 "이 행을 조회한 시점의 버전표"로 특별 취급하는 것뿐이다.

## 3. 조회 → 메모리 수정 → 커밋, 그리고 실제 UPDATE SQL

재고 차감은 `OrderService.create()` → `ProductService.decreaseStock()` 경로로 일어난다.

```java
// ProductService.decreaseStock()
Product product = getProduct(productId);   // SELECT ... FROM products WHERE product_id = ?
product.decreaseStock(quantity);            // 변경 감지로 UPDATE 자동 실행
```

```java
// Product.decreaseStock()
public void decreaseStock(int quantity) {
    ...
    this.stockQuantity -= quantity;   // ← 이 줄은 자바 객체의 필드만 바꾼다. 여기선 SQL이 안 나간다.
}
```

- **조회 시점**: `SELECT`로 읽어온 `product` 객체에는 `stockQuantity`뿐 아니라 그 순간의 `version`
  값도 함께 들어온다. 예: `version = 42`.
- **차감 시점**: `this.stockQuantity -= quantity`는 메모리 값만 바꾸는 평범한 자바 코드다. DB에는 아직
  아무 일도 일어나지 않는다.
- **커밋 시점**: `@Transactional` 메서드가 끝나고 트랜잭션이 커밋될 때, Hibernate가 "조회했을 때와
  필드 값이 달라진 엔티티"를 찾아내(변경 감지, Dirty Checking) 그제서야 UPDATE를 만든다. 이때 생성되는
  SQL이 핵심이다:

```sql
UPDATE products
SET stock_quantity = ?, version = version + 1
WHERE product_id = ? AND version = 42
```

`WHERE` 절에 **"내가 읽었을 때의 version 값"**이 조건으로 들어간다는 것, 그리고 `SET`에서 `version`을
자동으로 `+1` 하는 것 — 이 두 가지가 `@Version`이 자동으로 붙여주는 전부다.

## 4. 두 트랜잭션이 동시에 들어오면 — 타임라인으로 보기

k6 스크립트의 VU 두 개가 거의 동시에 `POST /api/orders`를 보낸 상황:

```
VU-A: SELECT ... → version=42 읽음 ─┐
VU-B: SELECT ... → version=42 읽음 ─┤  (둘 다 "아직 아무도 안 바꾼" 같은 시점을 봄)
VU-A: UPDATE ... WHERE version=42  → 1 row 영향받음(성공) → DB의 version이 43이 됨
VU-B: UPDATE ... WHERE version=42  → DB엔 이제 version=42인 행이 없음(이미 43) → 0 rows 영향받음
```

JDBC는 UPDATE 문이 몇 건에 영향을 줬는지(affected row count)를 항상 알려준다. Hibernate는 "분명 1건
갱신될 거라 기대했는데 0건이네 → 누군가 먼저 바꿨구나"라고 판단해 `OptimisticLockException`을 던진다.
Spring Data JPA는 이를 `ObjectOptimisticLockingFailureException`으로 감싸고, 우리 `ApiExceptionHandler`가
이를 잡아 `409 CONCURRENT_MODIFICATION`으로 변환한다(`ApiErrorCode.CONCURRENT_MODIFICATION`).

## 5. 왜 "진짜 동시 덮어쓰기"는 물리적으로 안 일어나는가

"둘 다 동시에 UPDATE를 보냈는데 왜 하나는 항상 먼저 끝나는가?"가 의아할 수 있다. 애플리케이션 코드가
명시적으로 잠그지 않아도(그래서 "낙관적"), **DB 스토리지 엔진(MySQL InnoDB)이 UPDATE 문을 실행하는 그
찰나의 순간에는 해당 행에 짧은 배타적 잠금을 건다.** 즉 두 UPDATE는 DB 엔진 레벨에서 항상 순차적으로
처리된다.

> 💡 **낙관적 락이 막는 건 "동시 실행 자체"가 아니라 "내가 본 뒤로 아무도 안 바꿨을 거라는 착각"이다.**
> 먼저 끝난 쪽은 성공하고, 늦게 도착한 쪽은 "네가 봤던 버전은 이미 낡았다"고 거부당하는 구조다. 이게
> 비관적 락(조회 시점부터 미리 잠그고 대기시키는 방식, `study/study_20260927.md` §4-2의 "C")과의
> 결정적 차이다 — 낙관적 락은 "대기" 없이 진행하다가 **저장 시점에만** 충돌 여부를 확인한다.

## 6. k6 smoke 모드(`--env SMOKE=1`)는 무엇을 검증하는가

```js
const IS_SMOKE = __ENV.SMOKE === '1';
vus: IS_SMOKE ? 5 : 100,
iterations: IS_SMOKE ? 10 : 500,
```

`k6 run --env SMOKE=1 ...`로 실행하면 k6가 `__ENV.SMOKE`에 문자열 `'1'`을 넣어주고, 이게 VU 5개 / 총
10회라는 작은 규모로 스크립트를 돌리게 만든다. 실행 순서는 이렇다:

1. `setup()`이 **딱 한 번** 실행된다: `GET /api/auth/me`로 CSRF 쿠키 확보 → `POST /api/auth/login`으로
   admin 로그인(세션 고정 방어로 `JSESSIONID`/`XSRF-TOKEN`이 재발급됨, `study/study_20260927_3.md`) →
   `POST /api/products`로 테스트 전용 상품 생성(smoke는 재고 1,000개). 이 결과(쿠키, `productId`)가
   모든 VU에 공유된다.
2. VU 5개가 병렬로 총 10번을 나눠 `POST /api/orders`를 반복한다 — **모두 같은 세션 쿠키 + 같은
   productId**를 써서, 일부러 같은 DB 행에 동시 쓰기가 몰리게 만든다.
3. 응답을 `201`(성공) / `409 CONCURRENT_MODIFICATION`(락 충돌) / `409 INVALID_STATE`(재고 부족) /
   그 외(예상 못 한 실패)로 집계한다.

smoke는 VU 5 / 10건이라 **충돌률이 얼마인지 알아내는 용도가 아니다.** 로그인/CSRF/상품 생성이 제대로
되는지, 스크립트에 오타가 없는지를 10번만 빠르게 돌려서 미리 걸러내는 용도다. smoke에서 "그 외(예상 못
한 실패)"가 0이면 본 실행(VU 100 / 500건)으로 넘어가 실제 충돌률을 측정한다.

---

## 7. ✅ 이해도 점검 체크리스트

- [ ] `@Version` 필드가 DB에 실제로 어떤 컬럼으로 존재하는지 설명할 수 있는가?
- [ ] 엔티티 필드를 바꾸는 코드(`this.stockQuantity -= quantity`)가 왜 그 즉시 SQL을 만들지 않는지
      설명할 수 있는가? (변경 감지/커밋 시점)
- [ ] Hibernate가 만드는 UPDATE 문의 `WHERE version = ?` 조건이 왜 충돌 감지의 핵심인지 설명할 수
      있는가?
- [ ] "0 rows affected"가 어떻게 `ObjectOptimisticLockingFailureException`으로 이어지는지 설명할 수
      있는가?
- [ ] 낙관적 락에서 "진짜 동시 덮어쓰기"가 물리적으로 안 일어나는 이유(DB 엔진의 짧은 행 잠금)를
      설명할 수 있는가?
- [ ] 낙관적 락과 비관적 락의 차이를 "언제 충돌을 확인하는가" 관점에서 설명할 수 있는가?
- [ ] k6 smoke 모드가 "충돌률 측정"이 아니라 "스크립트 자체 검증"인 이유를 설명할 수 있는가?
