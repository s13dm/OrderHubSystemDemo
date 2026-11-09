package demo.order_hub_system.payment.service;

import demo.order_hub_system.common.exception.ResourceNotFoundException;
import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.order.repository.OrderRepository;
import demo.order_hub_system.order.service.OrderService;
import demo.order_hub_system.payment.entity.Payment;
import demo.order_hub_system.payment.repository.PaymentRepository;
import demo.order_hub_system.user.entity.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 결제 INSERT를 별도의 새 트랜잭션(REQUIRES_NEW)으로 분리하는 전용 컴포넌트
 *
 * 왜 PaymentService 안의 메서드로 두지 않았는가 (self-invocation 함정):
 *   @Transactional(propagation = REQUIRES_NEW)는 Spring AOP 프록시를 통해 호출돼야 적용된다.
 *   만약 PaymentService.approve() 안에서 같은 클래스의 insert 메서드를 this.insert(...)로 호출하면
 *   프록시를 거치지 않는 "self-invocation"이 되어 REQUIRES_NEW가 조용히 무시되고
 *   바깥 트랜잭션 안에서 그대로 실행된다 (PessimisticLockTestHelper의 주석과 동일한 함정).
 *   그래서 완전히 다른 빈으로 분리해, PaymentService가 프록시를 통해 호출하게 만들었다.
 *
 * 왜 INSERT를 새 트랜잭션으로 분리해야 하는가 (멱등성 동시성 처리의 핵심):
 *   같은 idempotencyKey로 두 요청이 동시에 들어오면, "조회해서 없으면 생성"만으로는
 *   둘 다 조회 시점에 "없음"을 보고 둘 다 INSERT를 시도할 수 있다(TOCTOU 레이스 컨디션).
 *   최종 방어는 Payment.idempotencyKey/order의 DB unique 제약이 맡는데, 이 제약을 위반한
 *   INSERT가 실패(DataIntegrityViolationException)하면 그 순간 Hibernate 영속성 컨텍스트가
 *   깨진 상태가 될 수 있다. INSERT 실패가 바깥 트랜잭션(approve() 전체)까지 오염시키면
 *   그 뒤에 이어지는 재조회·주문 상태 변경까지 함께 실패할 위험이 있다.
 *   INSERT를 REQUIRES_NEW로 분리하면, 실패해도 그 트랜잭션만 깨끗하게 롤백되고
 *   바깥 트랜잭션은 영향을 받지 않는다.
 *
 * 재조회(findByIdempotencyKey)도 REQUIRES_NEW로 분리한 이유:
 *   INSERT 실패 후 "그 사이 커밋된 다른 트랜잭션의 결과"를 봐야 하는데, 바깥 트랜잭션이
 *   이미 같은 행에 대해 읽은 적이 있다면 격리 수준에 따라 오래된 스냅샷을 다시 돌려줄 수 있다.
 *   새 트랜잭션에서 다시 읽으면 그 시점의 최신 커밋 데이터를 확실히 가져온다.
 * (참고: study/study_payment-approval-idempotency.md)
 */
@Component
@RequiredArgsConstructor
public class PaymentWriter {

    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final OrderService orderService;

    /**
     * 결제 저장 + 주문 완료 처리를 "하나의 새 트랜잭션"으로 묶어서 실행한다.
     *
     * fix-payment-order-consistency-20261109: 예전에는 INSERT만 REQUIRES_NEW로 먼저 커밋하고
     * 주문 완료 처리는 바깥 트랜잭션에서 따로 했다. 그 사이에 완료 처리가 실패하면
     * "결제는 있는데 주문은 PENDING"인 상태가 남고, 같은 키 재시도로도 복구되지 않았다.
     * 둘을 같은 트랜잭션에 넣으면 완료 처리 실패 시 결제 INSERT도 함께 롤백된다.
     *
     * 주문은 바깥 트랜잭션의 엔티티를 쓰지 않고 이 트랜잭션 안에서 다시 조회한다
     * (다른 영속성 컨텍스트의 엔티티를 바꾸면 변경 감지가 되지 않아 UPDATE가 안 나간다).
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Payment insertAndCompleteOrder(Long orderId, String idempotencyKey, User approvedBy) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("주문을 찾을 수 없습니다"));
        Payment payment = Payment.builder()
                .order(order)
                .idempotencyKey(idempotencyKey)
                .amount(order.getTotalPrice())
                .approvedBy(approvedBy)
                .approvedAt(LocalDateTime.now())
                .build();
        // saveAndFlush : INSERT를 이 메서드 안에서 즉시 실행해, unique 제약 위반이면
        // 이 REQUIRES_NEW 트랜잭션이 커밋되기 전에(=여기서) 예외가 발생하게 한다
        Payment saved = paymentRepository.saveAndFlush(payment);

        // 결제 승인 후 주문 상태 전이는 OrderService가 책임진다 (REQUIRED라서 이 트랜잭션에 합류)
        orderService.completeAfterPayment(order, approvedBy);
        return saved;
    }

    /** bind-idempotency-key-to-order-20261109: 키를 다른 주문에 재사용했을 때의 안내 문구 (PaymentService도 사용) */
    static final String KEY_USED_FOR_OTHER_ORDER = "다른 주문에 이미 사용된 멱등성 키입니다";

    /**
     * 같은 키의 결제를 새 트랜잭션에서 재조회한다.
     *
     * bind-idempotency-key-to-order-20261109: 찾은 결제가 요청한 주문의 것이 아니면 예외로 막는다
     * (같은 키를 다른 주문에 동시에 쓴 경우에도 남의 결제를 돌려주지 않게 하려는 것).
     * 검사는 이 트랜잭션 안에서 한다 - 반환 후(영속성 컨텍스트가 닫힌 뒤)에 지연 로딩 연관에 접근하지 않으려는 안전장치.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public Optional<Payment> findByIdempotencyKey(String idempotencyKey, Long orderId) {
        Optional<Payment> found = paymentRepository.findByIdempotencyKey(idempotencyKey);
        found.ifPresent(payment -> {
            if (!payment.isForOrder(orderId)) {
                throw new IllegalStateException(KEY_USED_FOR_OTHER_ORDER);
            }
        });
        return found;
    }
}
