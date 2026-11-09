# 📕 Study — 멱등성 키를 "주문"과 "접근 권한"에 묶기

> 멱등성 키는 "이 요청을 이미 처리했는가"를 알려 주는 번호표일 뿐, 누구의 어느 주문 번호표인지는 몰랐다.
> 그래서 **남의 번호표로 결제 정보를 받아 가거나, 다른 주문에 번호표를 재사용해도 성공처럼 보이는** 틈이 있었다.
> 권한 검사를 키 조회보다 앞으로 옮기고, 키가 처음 쓴 주문에만 유효하게 막았다.

---

## 목차

1. 배경/문제
2. 원인
3. 해결 방법
4. 테스트로 검증
5. 수정 전/후 비교
6. 정하지 않은 것과 남은 허점
7. 체크리스트

---

## 1. 배경/문제

결제 승인 `approve(orderId, idempotencyKey, username)`는 맨 앞에서 키부터 조회했다.

```java
// 수정 전
Optional<Payment> alreadyProcessed = paymentRepository.findByIdempotencyKey(idempotencyKey);
if (alreadyProcessed.isPresent()) return alreadyProcessed.get();   // 권한 검사도, 주문 비교도 없이 반환
Order order = orderService.getOrder(orderId, username);            // 접근 권한 검사는 그 뒤
```

코드로 확인한 결과(테스트 2건이 수정 전에 실패):

1. **정보 노출**: 사용자 B가 사용자 A의 결제 키(`keyA`)를 알고 있으면, **접근 권한이 없는 A의 주문**으로 요청해도 A의 `Payment`를 그대로 받았다.
   (키가 UUID라 추측은 어렵다. 그래도 로그·화면 공유 등으로 알려질 수 있고, "키를 모르면 안전하다"는 보안 방어로 기댈 수 없다.)
2. **거짓 성공**: B가 `keyA`를 **B 본인의 주문**에 쓰면 예외 없이 A의 결제가 돌아왔다.
   화면에는 "결제가 승인되었습니다"가 뜨는데 B의 주문은 결제되지 않고 `PENDING`이다.

## 2. 원인

- 키 조회가 **"이 요청이 이 주문에 대해 해도 되는 요청인가"를 판단하기 전**에 실행됐다.
- 키 조회는 **키만 비교**하고, 그 키가 어느 주문에 쓰였는지는 보지 않았다.

멱등성 키는 "같은 요청의 재시도"를 알아보는 도구다. **같은 요청**이려면 최소한 같은 주문이어야 한다. 키만 같고 주문이 다르면 재시도가 아니라 **잘못된 키 재사용**이다.

## 3. 해결 방법

```java
// 수정 후 PaymentService.approve()
Order order = orderService.getOrder(orderId, username);          // ① 접근 권한 검사를 가장 먼저

Optional<Payment> alreadyProcessed = paymentRepository.findByIdempotencyKey(idempotencyKey);
if (alreadyProcessed.isPresent()) {
    if (!alreadyProcessed.get().isForOrder(orderId)) {           // ② 키는 처음 쓴 주문에만 유효
        throw new IllegalStateException("다른 주문에 이미 사용된 멱등성 키입니다");
    }
    return alreadyProcessed.get();
}
```

- **사용자 바인딩은 ①로 얻는다.** 요청자가 해당 주문에 접근할 수 있어야만(본인 주문이거나 ADMIN) 재생 결과를 받는다.
  `Payment.approvedBy`와 요청자가 정확히 같은지까지 따지지는 않았다. 접근 권한이 있는 사람이 **그 주문의** 결제를 받는 것은 노출이 아니고,
  더 엄격하게 막으면 "관리자가 승인한 결제를 주문자가 새로고침으로 재전송" 같은 정상 흐름이 오류가 된다.
- **주문 바인딩은 ②로 얻는다.** `Payment.isForOrder(orderId)`가 결제의 주문 id와 요청한 주문 id를 비교한다
  (`order.getId()`는 지연 로딩 프록시여도 쿼리 없이 id를 돌려준다).
- **동시 요청 경로도 같은 검사를 한다.** INSERT가 unique 위반으로 실패한 뒤 재조회하는 `PaymentWriter.findByIdempotencyKey(key, orderId)`도
  주문이 다르면 예외를 던진다. 검사를 REQUIRES_NEW 트랜잭션 **안에서** 하는 이유는, 반환 후(영속성 컨텍스트가 닫힌 뒤)에 지연 로딩 연관을 만지지 않으려는 것이다.
- 화면 컨트롤러는 이미 `AccessDeniedException | IllegalStateException`을 잡아 플래시 메시지로 보여 주므로 컨트롤러는 바꾸지 않았다.

### 비용

멱등 재생 요청도 이제 `getOrder`(주문 조회 + 권한 검사) 쿼리를 한 번 더 한다.
이전에는 재생이 쿼리 1건(결제 조회)으로 끝났다. 정확성 대 비용 중 정확성을 택했다.

## 4. 테스트로 검증

| 테스트 | 검증 내용 |
|---|---|
| `PaymentIdempotencyKeyBindingTest` (신규, 3건) | ① B가 A의 키로 A의 주문에 요청 → `AccessDeniedException` ② B가 A의 키로 B의 주문에 요청 → "다른 주문에 이미 사용된 멱등성 키입니다" + B 주문은 결제 없음·PENDING ③ A가 같은 키로 재시도 → 같은 결제 + 완료 이력 1건 |
| `PaymentServiceTest.sameIdempotencyKey_...` (수정) | 재생 시에도 접근 검사가 먼저 일어나고, 저장/완료 처리는 하지 않음 |

**TDD**: 신규 3건 중 ①②가 수정 전에 실패(Red), ③은 통과(회귀 방지용) → 구현 → 전체 144건 통과.

**변이 확인**: 서비스의 "주문 불일치 검사"를 끄면(`if (false)`) ② 테스트가 실패했다. 확인 후 원복.

- 동시 요청 경로(`PaymentWriter.findByIdempotencyKey(key, orderId)`)의 주문 불일치 분기는 **직접 테스트하지 않았다.** 재현하려면 "같은 키·다른 주문"을 동시에 보내
  정확히 INSERT 직후에 겹치게 해야 해서 결정적이지 않다. 같은 검사를 쓰는 코드라는 점으로만 보장한다.

## 5. 수정 전/후 비교

| | 수정 전 | 수정 후 |
|---|---|---|
| 처리 순서 | 키 조회 → 접근 권한 검사 | **접근 권한 검사 → 키 조회** |
| 남의 키로 권한 없는 주문 요청 | 남의 결제를 돌려받음 | `AccessDeniedException` |
| 같은 키를 다른 주문에 사용 | 거짓 성공(결제 없음) | "다른 주문에 이미 사용된 멱등성 키입니다" |
| 정상 재시도(같은 사용자·주문·키) | 기존 결제 반환 | 동일 (쿼리 1건 증가) |

## 6. 정하지 않은 것과 남은 허점

- **요청 내용 비교는 안 한다.** Stripe 같은 서비스는 같은 키에 금액 등 요청 본문이 다르면 오류로 처리한다. 이 프로젝트의 요청은 `orderId`뿐이고 금액은 서버가 주문에서 읽어서 비교할 값이 없다.
- 키 TTL(만료)과 키 길이·형식 검증은 아직 없다 (길이 100자 초과 등은 넓은 `catch`로 엉뚱한 메시지가 나갈 수 있음).
- 취소와 결제의 경합, `REQUIRES_NEW`의 커넥션 2개 점유는 그대로다.

## 7. 체크리스트

- [x] 접근 권한 검사가 키 조회보다 먼저 실행된다
- [x] 키가 처음 쓴 주문이 아니면 거부한다 (재생 경로 + 동시 요청 재조회 경로)
- [x] 수정 전 코드에서 신규 테스트 2건이 실패함을 확인했다 (Red)
- [x] 변이 확인으로 주문 불일치 검사가 필요함을 확인했다
- [ ] 동시 요청 재조회 경로의 불일치 분기 테스트 (결정적 재현이 어려움)
- [ ] 키 길이·형식 검증과 `DataIntegrityViolationException` catch 범위 좁히기
- [ ] 키 TTL
