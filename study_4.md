# 📕 Study 4 — 가격 조작(Price Tampering) 취약점 정리

> `study_1.md`가 "소스코드 문법", `study_2.md`가 "설계 방법론", `study_3.md`가 "배포/인프라"였다면,
> 이 문서는 **보안(Security)** 쪽 개념을 정리한 노트입니다.
> 실제로 이 프로젝트의 주문 등록 기능에서 발견되고 수정된 **"가격 조작" 취약점**을
> 소재로, 왜 이런 문제가 생기는지 · 일반적으로 어떻게 막는지를 정리했습니다.

---

## 📑 목차

1. [무슨 문제였나 — 한 줄 요약](#1-무슨-문제였나--한-줄-요약)
2. [문제의 코드 — 무엇이 잘못되어 있었나](#2-문제의-코드--무엇이-잘못되어-있었나)
3. [왜 이게 위험한가 — 공격 시나리오](#3-왜-이게-위험한가--공격-시나리오)
4. [근본 원인 — "신뢰 경계(Trust Boundary)"를 지키지 못함](#4-근본-원인--신뢰-경계trust-boundary를-지키지-못함)
5. [일반화하면: OWASP 관점의 분류](#5-일반화하면-owasp-관점의-분류)
6. [비슷하지만 다른 개념과 구분](#6-비슷하지만-다른-개념과-구분)
7. [수정 방법 — 3단계](#7-수정-방법--3단계)
8. [테스트로 증명하기 (Red → Green)](#8-테스트로-증명하기-red--green)
9. [수정 전/후 비교](#9-수정-전후-비교)
10. [일반적인 예방 체크리스트](#10-일반적인-예방-체크리스트)
11. [✅ 이해도 점검 체크리스트](#11-이해도-점검-체크리스트)

---

## 1. 무슨 문제였나 — 한 줄 요약

> **"얼마를 낼지"를 서버가 아니라 클라이언트(사용자의 브라우저/요청)가 결정하고 있었다.**

주문 등록 화면(`/orders/new`)에 "단가" 입력창이 있었고, 사용자가 그 값을 자유롭게 바꿔서 제출하면
서버는 별다른 검증 없이 그 값을 그대로 주문 가격으로 저장했다. 즉 32만원짜리 모니터를
`1원`으로 조작해서 주문할 수 있었다.

---

## 2. 문제의 코드 — 무엇이 잘못되어 있었나

**① DTO가 클라이언트로부터 가격을 입력받고 있었다** (`OrderCreateRequest.java`)

```java
@NotNull(message = "가격을 입력해주세요")
@DecimalMin(value = "0.01", message = "가격은 0보다 커야 합니다")
private BigDecimal price;
```

`@DecimalMin("0.01")`은 "0보다는 커야 한다"는 형식 검증일 뿐, **"상품의 실제 단가와 같아야 한다"는
검증이 아니다.** 즉 1원도, 100만원도 형식상으로는 전부 유효한 값이다.

**② 화면에서 그 필드가 누구나 편집 가능한 입력창이었다** (`order/create.html`)

```html
<label for="price">단가 (원)</label>
<input type="number" id="price" th:field="*{price}" placeholder="0" min="1" step="1">
```

`min="1"`은 브라우저에서 보여주는 힌트일 뿐, **HTML 속성은 클라이언트 측 UX일 뿐 서버에
아무런 강제력이 없다.** 개발자도구로 지우거나, 폼을 무시하고 `curl -d "price=1"`을 직접
보내면 이 제약은 전혀 의미가 없어진다.

**③ 서비스 계층이 그 입력값을 검증 없이 그대로 저장했다** (`OrderService.java`)

```java
Order order = Order.builder()
        .user(user)
        .product(product)
        .productName(product.getName())
        .quantity(req.getQuantity())
        .price(req.getPrice())   // ← 클라이언트가 보낸 값을 그대로 신뢰
        .orderNote(req.getOrderNote())
        .status(OrderStatus.PENDING)
        .build();
```

이미 `product` 객체를 조회해서 들고 있었는데도(`product.getPrice()`로 실제 단가를 알 수 있었는데도),
정작 저장할 때는 요청 DTO의 값을 썼다. **서버가 이미 알고 있는 진실을 놔두고, 사용자가 부른 값을 믿은 것.**

---

## 3. 왜 이게 위험한가 — 공격 시나리오

정상적인 사용자라면 화면의 단가 입력창을 건드리지 않고 그대로 제출할 것이다. 하지만 공격자는
브라우저 화면과 무관하게 **서버가 실제로 받는 HTTP 요청 자체를 조작**할 수 있다.

```bash
# 정상 주문이라면 폼이 자동으로 이렇게 보냈을 요청
curl -X POST http://localhost:8082/orders \
  -d "productId=3&quantity=1&price=320000"   # 27인치 모니터, 정가 320,000원

# 공격자가 브라우저 개발자도구 또는 curl로 직접 조작한 요청
curl -X POST http://localhost:8082/orders \
  -d "productId=3&quantity=1&price=1"        # 같은 상품을 1원에 주문
```

서버 코드는 이 두 요청을 구분할 방법이 없었다 — **둘 다 "형식적으로 유효한 요청"이기 때문**이다.
브라우저의 `<input min="1">`이나 자바스크립트 검증은 애초에 요청을 만드는 그 브라우저 안에서만
의미가 있고, curl로 직접 보내는 요청에는 아무 영향도 못 준다.

> 💡 **핵심 원칙**: **"클라이언트가 보낸 데이터는 전부 사용자가 마음대로 바꿀 수 있는 데이터"**라고
> 가정하고 서버를 설계해야 한다. HTML의 `readonly`, `disabled`, `min`/`max`, 심지어 자바스크립트
> 검증까지도 전부 "친절한 사용자를 돕는 UX"일 뿐, **보안 장치가 아니다.**

---

## 4. 근본 원인 — "신뢰 경계(Trust Boundary)"를 지키지 못함

이 문제를 한 마디로 정리하면 **"누가 이 값의 진실(source of truth)을 갖고 있는가"를 착각한 것**이다.

```
[잘못된 흐름]
사용자 입력(price) ──────────────────────▶ Order.price 에 그대로 저장
                     (서버는 이 값을 검증 없이 신뢰)

[올바른 흐름]
사용자 입력(productId) ──▶ 서버가 Product를 조회 ──▶ product.getPrice() ──▶ Order.price 에 저장
                                                  (사용자는 "무엇을" 살지만 고를 뿐,
                                                   "얼마인지"는 서버가 결정한다)
```

- **가격**은 상품(Product) 엔티티가 DB에 갖고 있는 값이 유일한 진실이어야 한다.
- 사용자가 폼에서 "선택"할 수 있는 것은 **"어떤 상품을, 몇 개"**까지다.
- **"그래서 얼마인지"는 절대 사용자 입력에서 가져오면 안 되고, 항상 서버가 다시 조회해서 계산해야 한다.**

이 원칙은 가격뿐 아니라 "권한", "소유권", "재고" 등 **서버만이 판단할 수 있어야 하는 모든 값**에
동일하게 적용된다. (실제로 이 프로젝트의 `Order.getUser()`, `Product.decreaseStock()`도 같은
원칙 — 클라이언트가 아니라 서버가 최종 판단자 — 을 따르고 있다.)

---

## 5. 일반화하면: OWASP 관점의 분류

이런 유형의 취약점은 업계에서 이미 이름과 분류가 있다.

| 분류 | 설명 |
|---|---|
| **OWASP Top 10 — A04:2021 Insecure Design** | "안전하지 않은 설계" — 애초에 클라이언트를 신뢰하는 구조로 설계된 것 자체가 근본 원인이라는 관점 |
| **비즈니스 로직 취약점 (Business Logic Vulnerability)** | SQL 인젝션처럼 "코드에 특수문자를 넣어서" 터뜨리는 게 아니라, **정상적인 기능을 정상적인 방식으로 사용하되 값만 바꿔서** 비즈니스 규칙(가격은 상품 단가와 같아야 한다)을 깨는 유형 |
| **파라미터 변조 (Parameter Tampering)** | 클라이언트가 보내는 요청의 파라미터(폼 필드, 쿼리스트링, 숨겨진 필드 등)를 서버가 기대한 범위 밖으로 조작하는 공격 기법 자체를 가리키는 말 |

같은 뿌리를 가진 유명한 실제 사례 유형들:
- 온라인 쇼핑몰에서 `discount=0.99`(99% 할인) 같은 숨겨진 필드를 조작
- 항공권/호텔 예약 사이트에서 결제 직전 `amount` 파라미터를 가로채 변조
- 게임 아이템 구매 시 클라이언트가 계산한 "가격"을 그대로 서버가 믿는 경우

---

## 6. 비슷하지만 다른 개념과 구분

**Mass Assignment(대량 할당 취약점)과의 차이**
- Mass Assignment는 "DTO/엔티티에 있는 필드 중 사용자가 채우면 안 되는 필드(예: `role`, `isAdmin`)까지
  요청 파라미터로 덮어써지는" 문제다 (예: 회원가입 요청에 `role=ADMIN`을 몰래 끼워 보내는 것).
- 이번 문제는 "그 필드가 애초에 DTO에 있으면 안 되는 필드"였다는 점에서 다르다.
  → **가장 확실한 해법은 Mass Assignment 예방법과 결이 같다: 애초에 DTO에 그 필드를 두지 않는 것.**
  (실제로 이번 수정도 "검증 로직 추가"가 아니라 **"필드 자체를 제거"**하는 방식을 택했다.)

**입력값 검증(Validation)과의 차이**
- `@DecimalMin`, `@NotNull` 같은 Bean Validation은 "형식이 유효한가"만 본다.
- 가격 조작 문제는 형식은 멀쩡한(0.01 이상의 정상적인 숫자) 값이 **의미적으로 틀린** 경우라서,
  아무리 검증 어노테이션을 추가해도 (예: `@DecimalMin("100")`) 근본적으로 막을 수 없다.
  → **"검증을 강화"하는 게 아니라 "애초에 그 입력을 받지 않는 것"이 정답.**

---

## 7. 수정 방법 — 3단계

### ① DTO에서 가격 필드를 제거한다

```java
// OrderCreateRequest.java — Before
private Long productId;
private Integer quantity;
private BigDecimal price;      // ← 삭제
private String orderNote;

// After
private Long productId;
private Integer quantity;
private String orderNote;
```

필드 자체가 없으면, 사용자가 `price` 파라미터를 아무리 보내도 `@ModelAttribute` 바인딩 대상이
없으므로 **조용히 무시된다.** "검증해서 막는다"가 아니라 "애초에 받을 방법을 없앤다"는 게 핵심이다.

### ② 서비스 계층에서 항상 서버가 조회한 값을 쓴다

```java
// OrderService.create() — Before
Product product = productService.getProduct(req.getProductId());
...
.price(req.getPrice())   // 클라이언트 입력

// After
Product product = productService.getProduct(req.getProductId());
...
.price(product.getPrice())   // 서버가 방금 조회한 실제 단가
```

### ③ 화면에서도 편집 가능한 가격 입력창을 없앤다

`order/create.html`에서 `<input>` 가격 필드를 지우고, 대신 상품을 고르고 수량을 입력하면
"예상 금액"을 자바스크립트로 계산해 **참고용으로만** 보여주도록 바꿨다.

```html
<div class="form-group">
    <label>예상 금액</label>
    <div id="estimatedTotal" class="field-hint">상품과 수량을 선택하세요</div>
</div>
```

> ⚠️ 이 "예상 금액"은 어디까지나 화면에 보여주는 참고용 계산일 뿐, **서버로 전송되지 않고
> 서버도 이 값을 전혀 신뢰하지 않는다.** 실제 결제(주문) 금액은 항상 서버가 `product.getPrice()`로
> 다시 계산한다. 사용자가 이 자바스크립트를 끄거나 조작해도 실제 주문 금액에는 영향이 없다 —
> 이게 바로 "클라이언트는 UX만 담당하고, 서버가 유일한 진실"이라는 원칙이 실제로 지켜지고 있다는 증거다.

---

## 8. 테스트로 증명하기 (Red → Green)

이 프로젝트는 동시성/N+1 문제도 전부 테스트로 증명해왔다(`study_2.md` 참고). 보안 수정도
같은 방식으로 **"공격이 실패한다"는 것을 테스트 코드로 증명**했다 (`OrderPriceTamperingTest.java`).

```java
mockMvc.perform(post("/orders")
                .with(csrf())
                .param("productId", String.valueOf(product.getId()))
                .param("quantity", "2")
                .param("price", "1"))   // 공격 시도: 조작된 가격
        .andExpect(status().is3xxRedirection());

Order saved = orderRepository.findAll().get(0);
assertThat(saved.getPrice()).isEqualByComparingTo(new BigDecimal("50000")); // 실제 단가
```

**RED (수정 전 코드로 이 테스트를 돌려봄):**

```
org.opentest4j.AssertionFailedError:
expected: 50000
 but was: 1
```

→ 실제로 1원이 저장되어 테스트가 실패했다. **공격이 성공한다는 것 자체가 증명된 셈.**

**GREEN (수정 후):** 동일한 공격 요청을 보내도 `price` 파라미터가 무시되고, 저장된 가격은
상품의 실제 단가(50,000원)와 일치해 테스트가 통과한다.

> 💡 **왜 굳이 진짜 HTTP 요청(MockMvc)으로 테스트했는가**: `OrderCreateRequest`에 이미
> `price` 필드가 없으므로, 자바 코드로 `new OrderCreateRequest().setPrice(...)`를 호출하는
> 테스트는 애초에 작성이 불가능하다(컴파일이 안 됨). 하지만 실제 공격자는 자바 코드가 아니라
> **HTTP 요청 자체**를 조작하므로, "DTO에 없는 필드를 폼 파라미터로 강제로 끼워 보내는" 상황을
> 재현하려면 `MockMvc.perform(post(...).param("price", "1"))`처럼 HTTP 레벨에서 검증해야
> 실제 공격 시나리오와 정확히 같아진다.

---

## 9. 수정 전/후 비교

| 항목 | 수정 전 | 수정 후 |
|---|---|---|
| 가격의 출처 | 클라이언트가 보낸 `price` 파라미터 | 서버가 조회한 `product.getPrice()` |
| `OrderCreateRequest`에 `price` 필드 | 있음 | **제거** |
| 화면의 가격 입력창 | 자유 입력 가능한 `<input>` | 제거, "예상 금액"은 참고용 표시로만 |
| `price=1` 같은 조작된 요청 | 그대로 저장됨 (공격 성공) | 무시됨, 실제 단가로 저장 |
| 회귀 테스트 | 없음 | `OrderPriceTamperingTest` 추가 |

---

## 10. 일반적인 예방 체크리스트

이 프로젝트뿐 아니라, **"돈/권한/소유권처럼 서버만 판단해야 하는 값"을 다루는 모든 폼**에
적용할 수 있는 원칙:

- [ ] 이 값을 사용자가 "선택"만 해야 하는가, 아니면 "결정"해도 되는 값인가? (가격은 선택 X, 결정 X — 오직 상품이 결정)
- [ ] 이 DTO 필드가 있으면, 사용자가 그 필드 값을 자유롭게 바꿔 보냈을 때 비즈니스 규칙이 깨지는가?
- [ ] 서버가 이미 알고 있는 값(DB에 있는 값)을, 굳이 클라이언트에게 다시 물어보고 있지는 않은가?
- [ ] 화면의 `readonly`/`disabled`/`min`/`max`/JS 검증에만 의존하고, 서버에서 다시 검증/재계산하지 않는 부분이 있는가?
- [ ] "형식 검증"(`@NotNull`, `@Min` 등)과 "의미 검증"(그 값이 실제로 맞는 값인가)을 혼동하고 있지 않은가?

---

## 11. ✅ 이해도 점검 체크리스트

- [ ] 왜 브라우저의 `<input min="1">`이나 자바스크립트 검증이 "보안 장치"가 될 수 없는지 설명할 수 있는가?
- [ ] "형식적으로 유효한 값"과 "의미적으로 올바른 값"의 차이를 이 사례로 설명할 수 있는가?
- [ ] "신뢰 경계(Trust Boundary)" 개념을 이용해, 왜 가격은 클라이언트가 아니라 서버가 결정해야 하는지 설명할 수 있는가?
- [ ] 이 문제를 "검증 강화"가 아니라 "필드 제거"로 고친 이유를 설명할 수 있는가? (Mass Assignment 예방 원칙과 연결지어)
- [ ] `OrderPriceTamperingTest`가 왜 `new OrderCreateRequest().setPrice(...)`가 아니라 `MockMvc`로 실제 HTTP 요청을 보내는 방식으로 작성됐는지 설명할 수 있는가?
- [ ] 이 프로젝트에서 같은 원칙(서버가 유일한 진실)이 적용된 다른 사례를 하나 더 찾을 수 있는가? (힌트: 재고 차감, 권한 검사)

---

*(실제 수정 파일: `OrderCreateRequest.java`, `OrderService.java`, `templates/order/create.html`,
회귀 테스트: `OrderPriceTamperingTest.java` 참고.)*
