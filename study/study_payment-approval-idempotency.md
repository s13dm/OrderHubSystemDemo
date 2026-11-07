# 📕 Study — 결제 승인 멱등성(Idempotency)

> 같은 요청이 중복으로 들어와도 결과는 딱 한 번만 반영되어야 한다 — "확인 후 생성"만으로는 그걸 보장할 수 없다.

## 목차
1. [배경/문제](#1-배경문제)
2. [원인](#2-원인)
3. [해결 방법](#3-해결-방법)
4. [테스트로 검증](#4-테스트로-검증)
5. [수정 전/후 비교](#5-수정-전후-비교)
6. [체크리스트](#6-체크리스트)

---

## 1. 배경/문제

결제 승인처럼 "한 번만 일어나야 하는 일"을 다루는 API는 **같은 요청이 실제로 두 번 도착하는 상황**을 피할 수 없다.

- 사용자가 결제 버튼을 더블클릭한다.
- 모바일 앱이 응답을 못 받고 타임아웃돼서, 서버는 이미 처리했는데 클라이언트가 똑같은 요청을 재전송한다.
- 프록시/로드밸런서가 요청을 재시도한다.

이런 상황에서 "결제 승인 처리"가 멱등(idempotent)하지 않으면 — 즉 같은 요청을 여러 번 보내면 그만큼 여러 번 효과가 생기면 — 같은 주문이 두 번 결제 처리되거나, 상태 변경 이력에 의미 없는 중복 기록이 쌓인다.

주문 생성/취소처럼 "사용자가 명확히 다시 버튼을 눌러야" 재시도가 일어나는 액션과 달리, 결제 승인은 "자동 재시도"가 자연스러운 영역이라 이 문제를 반드시 설계 단계에서 다뤄야 한다.

## 2. 원인

### 2-1. "확인 후 생성"은 원자적이지 않다 (TOCTOU)

가장 직관적인 구현은 이렇다.

```java
if (이 키로 이미 처리된 결제가 있으면) return 기존 결과;
결제를 새로 저장;
```

이 코드는 **조회(Time-Of-Check)와 저장(Time-Of-Use) 사이에 틈이 있다.** 두 요청이 거의 동시에 들어오면:

```
요청 A: 조회 → 없음
요청 B: 조회 → 없음   (A가 아직 저장 전)
요청 A: 저장 (성공)
요청 B: 저장 (성공?!) → 중복 결제
```

애플리케이션 레벨의 "if 없으면 생성"만으로는 동시 요청을 막을 수 없다 — 이건 `Product`의 재고 검증을 `@Version` 없이 "재고 확인 후 차감"으로만 짰을 때와 **완전히 같은 레이스 컨디션**이다(참고: `study/study_2.md` "동시성 문제와 재고 관리").

### 2-2. "같은 재시도"와 "진짜 충돌"을 구분하지 않으면 응답이 틀린다

요청을 구분하는 식별자(Idempotency-Key)가 없으면, 두 번째 요청이 "방금 그 요청의 재전송"인지 "다른 의도의 새 요청인데 우연히 같은 자원을 노리는 것"인지 구분할 수 없다. 전자는 성공을 그대로 돌려줘야 하고, 후자는 충돌로 거부해야 한다. 이 둘을 섞으면 둘 중 하나는 반드시 잘못된 응답을 받는다.

## 3. 해결 방법

### 3-1. 요청 범위의 키 + DB unique 제약으로 "최종 방어선"을 만든다

`Payment.idempotencyKey`에 `unique = true`를 건다(`src/main/java/demo/order_hub_system/payment/entity/Payment.java`). 애플리케이션의 "조회 후 생성"은 **빨리 끝내기 위한 최적화**일 뿐이고, 진짜 방어는 DB가 한다 — 두 번째 INSERT는 DB가 반드시 거부한다.

같은 발상을 리소스 범위에도 적용했다: `Payment.order`에도 `unique = true`를 걸어서 "주문 1건당 승인된 결제는 최대 1건"이라는 업무 규칙도 DB가 지키게 했다. 둘 다 `Product.@Version`이 재고 레이스 컨디션을 막는 것과 같은 원리 — **동시성 문제는 애플리케이션 코드의 if문이 아니라 DB 제약으로 최종 방어한다.**

### 3-2. INSERT 실패를 "같은 재시도"와 "진짜 충돌"로 구분해서 응답한다

`PaymentService.approve()`가 unique 제약 위반(`DataIntegrityViolationException`)을 잡으면, 같은 `idempotencyKey`로 재조회한다.

- **찾아지면**: 나와 동일한 요청이 방금 먼저 끝난 것 → 그 결과를 그대로 반환 (멱등 재생)
- **못 찾으면**: `order_id` 제약 위반인데 내 키로는 없다는 뜻 → 다른 요청(다른 키)이 같은 주문을 먼저 결제함 → `IllegalStateException("이미 결제된 주문입니다")`로 진짜 충돌을 알린다

```java
try {
    saved = paymentWriter.insert(order, idempotencyKey, approvedBy);
} catch (DataIntegrityViolationException e) {
    return paymentWriter.findByIdempotencyKey(idempotencyKey)
            .orElseThrow(() -> new IllegalStateException("이미 결제된 주문입니다"));
}
```

### 3-3. INSERT를 별도 트랜잭션(REQUIRES_NEW)으로 분리한다

여기서 새로운 함정이 생긴다. INSERT 실패 후 **같은 트랜잭션**에서 재조회를 시도하면, Hibernate 영속성 컨텍스트가 flush 실패로 이미 깨진 상태라 이후 작업이 `UnexpectedRollbackException`으로 전부 실패한다 (4장에서 실제로 재현/확인함).

해결: INSERT 자체를 `@Transactional(propagation = Propagation.REQUIRES_NEW)`로 분리해, 실패해도 **그 트랜잭션만** 롤백되고 바깥 트랜잭션(`approve()` 전체)은 영향받지 않게 한다.

```java
@Component
public class PaymentWriter {
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Payment insert(Order order, String idempotencyKey, User approvedBy) { ... }

    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public Optional<Payment> findByIdempotencyKey(String key) { ... } // 재조회도 새 트랜잭션
}
```

재조회(`findByIdempotencyKey`)도 REQUIRES_NEW로 분리했다 — 바깥 트랜잭션이 이미 같은 행을 한 번 읽었다면 격리 수준에 따라 오래된 스냅샷을 다시 돌려줄 수 있으므로, 새 트랜잭션에서 읽어야 그 시점의 최신 커밋 데이터를 확실히 가져온다.

**왜 `PaymentService` 안의 메서드로는 안 되는가 (self-invocation 함정)**: `@Transactional(REQUIRES_NEW)`는 Spring AOP 프록시를 거쳐야 적용된다. `PaymentService.approve()` 안에서 같은 클래스의 `insert()`를 `this.insert(...)`로 호출하면 프록시를 거치지 않는 self-invocation이 되어 `REQUIRES_NEW`가 조용히 무시된다 — 이건 `PessimisticLockTestHelper`를 테스트 전용 빈으로 분리한 이유(`study/study_2.md`)와 **정확히 같은 함정**이다. 그래서 `PaymentWriter`를 완전히 다른 빈으로 분리했다.

### 3-4. Idempotency-Key를 어디서 발급하는가 — 화면(hidden input) 방식

이 프로젝트는 React 프론트 분리를 중단하고 Thymeleaf로 돌아온 상태라(참고: `result/HANDOVER.md` "2026-10-03 결정"), API 헤더(`Idempotency-Key: ...`) 대신 **상세 페이지를 렌더링할 때 서버가 키를 발급해 숨은 필드(hidden input)에 담아두는 방식**을 택했다.

```html
<input type="hidden" name="idempotencyKey" th:value="${idempotencyKey}" />
```

페이지를 새로 열 때마다 새 키가 발급되지만, **같은 페이지에서 폼을 두 번 제출(더블클릭, 느린 응답에 재클릭)하면 같은 값이 그대로 다시 전송**되므로 멱등성이 지켜진다. API 헤더 패턴과 본질은 같다 — "요청을 식별하는 값을 클라이언트가 재전송 시에도 그대로 들고 있게 한다"는 것.

## 4. 테스트로 검증

- `PaymentServiceTest` (Mockito 단위 테스트): 같은 키 재요청이 기존 결과를 그대로 반환하는지, 이미 결제된 주문/취소된 주문/완료된 주문에 결제를 거부하는지 — DB 없이 분기 로직만 빠르게 검증
- `PaymentIdempotencyConcurrencyTest` (`@SpringBootTest`, 실제 스레드 2개 + `CountDownLatch`): 같은 `idempotencyKey`로 정말 동시에 두 번 호출해도 Payment가 1건만 생성되고 주문이 COMPLETED로 한 번만 전이되는지 검증
- **변이 확인**: `PaymentWriter.insert()`의 `@Transactional(propagation = REQUIRES_NEW)`를 일시적으로 평범한 `@Transactional`로 바꿔서 같은 테스트를 돌려보면 `UnexpectedRollbackException`으로 실패한다 — 이 테스트가 "3-3에서 설명한 트랜잭션 분리가 실제로 필요하다"는 것을 증명한다는 뜻 (원복 후 다시 통과 확인함)
- `OrderControllerPaymentTest` (`@MockitoBean PaymentService`): 성공/상태충돌/권한없음 세 분기에서 컨트롤러가 500/403 대신 안내 메시지로 응답하는지 확인 (기존 `OrderOptimisticLockHandlingTest`와 동일한 스타일)

## 5. 수정 전/후 비교

| | 수정 전 (가정) | 수정 후 |
|---|---|---|
| 중복 요청 방어 | 없음(결제 기능 자체가 없었음) | idempotencyKey 애플리케이션 체크 + DB unique 제약 2중 방어 |
| 동시 요청 시 | - | REQUIRES_NEW로 INSERT를 분리해 충돌해도 바깥 트랜잭션 안전 |
| 같은 재시도 vs 진짜 충돌 | - | 재조회로 구분해 각각 다르게 응답(멱등 반환 vs 409성 예외) |
| 주문 상태 전이 책임 | - | `OrderService.completeAfterPayment()`로 집중(payment → order 단방향 의존) |

## 6. 체크리스트

- [ ] "한 번만 일어나야 하는" 액션인가? → 멱등성 키 설계가 필요하다
- [ ] 애플리케이션의 "조회 후 생성" 체크만으로 끝내지 않았는가? → DB unique 제약으로 최종 방어했는가
- [ ] 제약 위반 처리를 바깥 트랜잭션과 분리했는가? (REQUIRES_NEW, self-invocation 주의)
- [ ] "같은 재시도"와 "다른 요청의 충돌"을 구분해서 응답하는가?
- [ ] 동시성 보장은 실제 스레드로 테스트했는가? (순차 호출로는 재현되지 않음)
