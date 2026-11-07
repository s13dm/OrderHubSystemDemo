# 📘 Process — 결제 승인 시뮬레이션 + 멱등성 구현 과정

> 관련 개념: `study/study_payment-approval-idempotency.md`

## 1. 배경

2026-10-27에 정리한 "백엔드·인프라 학습 로드맵"(`result/HANDOVER.md` 9단계)에서 사용자가 "좀 더 기능적인 것"을 추가하고 싶다고 요청했고, 로드맵 후보 중 **결제 승인 시뮬레이션 + 멱등성(Idempotency-Key)**을 선택했다. 목적은 "같은 요청이 중복으로 들어와도 결제가 한 번만 처리되어야 한다"는 문제를 실제로 겪어보는 것이다.

## 2. 범위를 좁힌 결정들

- **결제는 항상 승인 성공으로 시뮬레이션한다.** 실패/재시도/외부 PG 장애 재현은 로드맵의 별도 과제(6번: "외부 결제 장애 재현, Timeout·Retry·Circuit Breaker·보상 처리")라 이번 범위에서 제외했다. 그래서 `Payment`에 `status`(PENDING/APPROVED/FAILED 같은) enum을 두지 않았다 — row가 존재한다는 사실 자체가 "승인 완료"를 의미한다. 지금 당장 쓰이지 않을 enum을 미리 만들어두는 건 "하지 않는다"는 프로젝트 원칙과도 맞지 않는다.
- **`/api/**` REST 쪽은 건드리지 않는다.** 2026-10-03 결정으로 React 프론트 분리가 중단되고 화면은 Thymeleaf로 돌아왔기 때문에(`result/HANDOVER.md` "2026-10-03 결정"), 새 화면 기능은 기존 Thymeleaf 컨트롤러/템플릿에 구현했다.
- **Idempotency-Key는 API 헤더가 아니라 화면의 hidden input으로 다룬다.** REST API를 안 쓰기로 했으므로, 실제 서비스에서 흔한 "클라이언트가 헤더에 키를 담아 보낸다" 패턴 대신 "서버가 페이지 렌더링 시 키를 발급해 폼에 심어둔다" 패턴을 택했다. 본질은 같다(재전송에도 같은 식별자를 유지) — 자세한 이유는 study 문서 3-4절 참고.

## 3. 설계하면서 바꾼 것

처음 계획에서는 INSERT 실패를 바깥 트랜잭션에서 그대로 catch해 재조회하려 했는데, 구현 중 "같은 영속성 컨텍스트에서 flush 실패 이후 계속 작업하면 위험하다"는 점을 떠올려 INSERT와 재조회 모두를 `PaymentWriter`(별도 빈)의 `REQUIRES_NEW` 트랜잭션으로 분리했다. 이게 실제로 필요한지 변이 확인으로 검증했다(5장).

`PaymentService`가 `User`를 조회하는 로직은 `OrderService.findUser()`와 내용이 같지만 그대로 복제했다. `OrderService`의 private 헬퍼를 꺼내 쓰려고 public API를 넓히는 대신, 이 정도의 3줄짜리 조회는 각 서비스가 자기 책임 범위 안에서 직접 하는 쪽을 택했다(서비스 간 결합을 늘리지 않기 위함).

주문 상태를 `COMPLETED`로 바꾸는 책임은 `PaymentService`가 아니라 `OrderService.completeAfterPayment()`에 뒀다 — "주문 상태를 누가 어떻게 바꿀 수 있는가"라는 규칙이 `updateStatus()`/`cancel()`처럼 `OrderService` 한 곳에 모여 있어야 하기 때문이다(의존 방향: `payment → order`, 반대가 아님 - 기존 `order → product`, `order → user`와 같은 원칙).

## 4. TDD 진행 순서

1. `Payment` 엔티티/`PaymentRepository`/`PaymentWriter`/`PaymentService`/`OrderService.completeAfterPayment` 구현
2. `PaymentServiceTest`(Mockito 단위 테스트) 작성 — 분기 로직(같은 키 재생, 다른 키 충돌, 취소/완료 주문 거부, 정상 승인) 5건
3. `PaymentIdempotencyConcurrencyTest`(`@SpringBootTest`, 실제 스레드 2개) 작성 — 동시 요청 시 Payment 1건만 생성되는지 검증
4. `OrderController`에 `POST /orders/{id}/payments` 추가 + `detail.html`에 결제 정보/액션 카드 추가
5. `OrderControllerPaymentTest` 작성 — 성공/상태충돌/권한없음 분기의 리다이렉트+Flash 메시지 검증

## 5. 동시성 테스트 설계와 결과

`PaymentIdempotencyConcurrencyTest`는 `ProductPessimisticLockTest`와 같은 방식(실제 스레드 2개)을 쓰지만, 목적이 다르다. 비관적 락 테스트는 "두 번째가 대기하는가"를 검증하지만, 이 테스트는 "둘 다 성공하지만 결과가 하나로 합쳐지는가(멱등)"를 검증한다. 그래서 `Thread.sleep`으로 순서를 유도하는 대신, `CountDownLatch` 2개(`readyLatch`/`startLatch`)로 두 스레드가 **거의 같은 시점**에 `approve()`에 진입하도록 맞췄다 — 순서대로 호출하면 TOCTOU 틈이 재현되지 않는다.

**변이 확인**: `PaymentWriter.insert()`의 `@Transactional(propagation = REQUIRES_NEW)`를 일반 `@Transactional`로 바꿔서 같은 테스트를 실행해봤다.

```
PaymentIdempotencyConcurrencyTest > ... FAILED
    java.util.concurrent.ExecutionException
        Caused by: org.springframework.transaction.UnexpectedRollbackException
```

예상대로 실패했다 — INSERT가 바깥 트랜잭션 안에서 일어나면, 제약 위반으로 flush가 실패한 뒤 같은 트랜잭션에서 이어지는 작업이 전부 `UnexpectedRollbackException`으로 막힌다는 것을 직접 확인했다. 원복 후 다시 통과하는 것도 확인했다.

## 6. 최종 테스트 결과

`./gradlew test` 전체 실행 — 기존 101건 + 신규 9건(`PaymentServiceTest` 5, `PaymentIdempotencyConcurrencyTest` 1, `OrderControllerPaymentTest` 3) = **110건 모두 통과**, 회귀 없음.
