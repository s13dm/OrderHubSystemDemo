# 📕 Study — 결제 저장과 주문 완료 처리를 한 트랜잭션으로 묶기

> `REQUIRES_NEW`로 결제만 먼저 커밋하면, 그 뒤 주문 완료 처리가 실패했을 때 **"결제는 있는데 주문은 PENDING"** 인 상태가 남고 재시도로도 복구되지 않았다.
> 결제 저장과 주문 완료 처리를 **같은 새 트랜잭션** 안에서 하도록 옮겨 "함께 성공, 함께 롤백"으로 고쳤다.

---

## 목차

1. 배경/문제
2. 원인
3. 해결 방법
4. 테스트로 검증
5. 수정 전/후 비교
6. 남은 허점
7. 체크리스트

---

## 1. 배경/문제

멱등성 구현을 점검하다 발견한 허점이다 (`study/study_payment-approval-idempotency.md`의 구현 기준).

```java
// 수정 전 PaymentService.approve() 끝부분
saved = paymentWriter.insert(order, idempotencyKey, approvedBy);   // REQUIRES_NEW → 여기서 이미 커밋
orderService.completeAfterPayment(order, approvedBy);              // 바깥 트랜잭션 → 이게 실패하면?
```

- 결제가 커밋된 뒤 주문 완료 처리가 예외로 실패하면 결제는 남고 주문은 `PENDING`이다.
- **재시도해도 복구되지 않는다.**
  - 같은 키: 맨 앞의 "이미 처리된 키" 분기가 결제만 돌려주고 끝난다 (`completeAfterPayment`를 다시 부르지 않음).
  - 다른 키: "이미 결제된 주문입니다" 예외.
  - 화면: 결제 정보 카드는 보이는데 결제 버튼은 숨겨져 사용자가 할 수 있는 일이 없다.

## 2. 원인

`REQUIRES_NEW`를 쓴 이유는 정당했다. unique 제약 위반으로 INSERT가 실패해도 바깥 트랜잭션을 오염시키지 않게 하려는 것이다.
그런데 **"INSERT"만** 새 트랜잭션에 넣고 **"그 결과에 따라 해야 하는 후속 변경(주문 완료)"** 은 밖에 남겨서,
두 변경이 서로 다른 커밋 단위가 되었다. 둘 사이의 틈이 곧 불일치 구간이다.

> 원칙: **함께 성공해야 하는 변경은 같은 트랜잭션에 넣는다.** 트랜잭션을 분리할 때는 "분리한 쪽에 무엇이 같이 들어가야 하는가"까지 따져야 한다.

## 3. 해결 방법

`PaymentWriter.insert()`를 `insertAndCompleteOrder()`로 바꿔, 새 트랜잭션 안에서 결제 저장 + 주문 완료를 함께 한다.

```java
@Transactional(propagation = Propagation.REQUIRES_NEW)
public Payment insertAndCompleteOrder(Long orderId, String idempotencyKey, User approvedBy) {
    Order order = orderRepository.findById(orderId).orElseThrow(...);   // 이 트랜잭션 안에서 다시 조회
    Payment saved = paymentRepository.saveAndFlush(Payment.builder()...build());
    orderService.completeAfterPayment(order, approvedBy);               // REQUIRED → 같은 트랜잭션에 합류
    return saved;
}
```

- 완료 처리가 예외를 던지면 같은 트랜잭션이므로 **결제 INSERT도 롤백**된다. 결제가 없으니 같은 키 재시도가 정상 경로로 다시 처리된다.
- **주문을 id로 넘기고 안에서 다시 조회하는 이유**: 바깥 트랜잭션이 읽은 `Order`는 바깥 영속성 컨텍스트 소속이다.
  새 트랜잭션은 영속성 컨텍스트도 새로 만들기 때문에, 그 엔티티의 `setStatus()`는 변경 감지 대상이 아니어서 UPDATE가 나가지 않는다.
- 동시 요청의 unique 위반 처리(`DataIntegrityViolationException` catch → 재조회)는 그대로다. 먼저 커밋한 요청은 결제와 주문 완료를 **함께** 커밋하므로, 뒤늦게 재조회해서 받는 결제는 항상 "주문 완료까지 끝난" 결제다.

## 4. 테스트로 검증

| 테스트 | 검증 내용 |
|---|---|
| `PaymentOrderConsistencyTest` (신규) | `OrderService.completeAfterPayment`를 스파이로 한 번 실패시킴 → ① 결제가 남지 않고 주문은 PENDING ② 같은 키로 재시도하면 결제 1건 + 주문 COMPLETED + 완료 이력 1건 |
| `PaymentServiceTest.newPayment_...` | 서비스가 완료 처리를 따로 호출하지 않음을 고정 (다시 틈이 생기는 것을 방지) |
| `PaymentIdempotencyConcurrencyTest` (기존) | 같은 키 동시 요청 → 결제 1건, 완료 이력 1건 (수정 후에도 통과) |

**TDD**: 신규 테스트가 수정 전에 실패(Red, "완료 처리 실패 후에도 결제가 커밋되어 남아 있음")함을 확인 → 구현 → 통과(Green).
수정 전 코드에서 실패했다는 것이 이 테스트가 실제로 문제를 잡는다는 증거다.

- 전체 141건 통과, JUnit 클래스 순서를 이름순으로 고정한 실행도 통과.
- 이 테스트는 `@Transactional`이 아니라 커밋이 일어나므로, 다른 테스트에 데이터가 새지 않게 `@AfterEach`에서 직접 정리하고 주문 수를 확인한다
  (`study/study_flaky-test-shared-db-leak-and-class-order.md`의 교훈 적용).
- `@MockitoSpyBean`이 붙은 테스트는 별도 스프링 컨텍스트를 하나 더 띄운다 (테스트 시간이 조금 늘어남).

## 5. 수정 전/후 비교

| | 수정 전 | 수정 후 |
|---|---|---|
| 결제 저장 | 새 트랜잭션에서 먼저 커밋 | 주문 완료와 같은 새 트랜잭션 |
| 완료 처리 실패 시 | 결제만 남고 주문 PENDING, 복구 불가 | 결제도 롤백, 같은 키 재시도로 정상 처리 |
| 서비스의 역할 | 결제 저장 호출 + 완료 처리 호출 | 검증 + `insertAndCompleteOrder` 한 번 호출 |
| 동시 요청 패배자가 받는 결제 | 주문 완료 전일 수 있음 | 항상 주문 완료까지 끝난 결제 |

## 6. 남은 허점

이번에 고친 것은 "결제와 주문 상태의 불일치"뿐이다. 아래는 그대로다.

- **이미 불일치가 생긴 과거 데이터는 복구하지 않는다.** 수정 이후 새로 만들어지지 않을 뿐이다.
- 키가 사용자·주문에 묶여 있지 않고, 맨 앞 분기가 권한 검사보다 먼저 실행된다 (다른 사람의 결제를 돌려줄 수 있는 설계상 틈).
- 요청 하나가 DB 커넥션 2개를 동시에 점유한다 (`REQUIRES_NEW`) — 풀 크기만큼 동시 요청이 오면 서로 막힐 수 있다.
- `catch (DataIntegrityViolationException)`이 넓어서 키 길이 초과 같은 다른 무결성 오류도 "이미 결제된 주문입니다"로 보일 수 있다.
- 새 트랜잭션 안에서는 주문 상태를 다시 검사하지 않는다. 바깥 검사와 안쪽 커밋 사이에 취소가 끼어들면 취소된 주문이 완료로 바뀔 수 있다 (코드 추론, 재현하지 않음).
- 외부 결제사(PG) 호출은 아직 없다. 붙이면 PG에도 같은 멱등성 키를 전달해야 한다.

## 7. 체크리스트

- [x] 결제 저장과 주문 완료가 같은 트랜잭션에서 커밋/롤백되는지 테스트로 확인했다
- [x] 수정 전 코드에서 신규 테스트가 실패함을 확인했다 (Red)
- [x] 다른 트랜잭션에서 읽은 엔티티를 새 트랜잭션에서 수정하지 않고, id로 다시 조회한다
- [x] 동시성 테스트와 클래스 순서 고정 실행 모두 통과했다
- [ ] 키를 사용자·주문에 묶고 권한 검사를 앞으로 옮기는 작업
- [ ] 안쪽 트랜잭션에서 주문 상태를 다시 검사해 취소와의 경합을 막는 작업
- [ ] `REQUIRES_NEW` 커넥션 2개 점유 문제 (동시 요청 부하 테스트로 확인 필요)
