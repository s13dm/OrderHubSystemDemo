package demo.order_hub_system.payment.service;

import demo.order_hub_system.common.metrics.BusinessMetrics;
import demo.order_hub_system.common.exception.ResourceNotFoundException;
import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.order.repository.OrderRepository;
import demo.order_hub_system.order.service.OrderService;
import demo.order_hub_system.payment.entity.Payment;
import demo.order_hub_system.payment.entity.PaymentStatus;
import demo.order_hub_system.payment.gateway.PaymentGateway;
import demo.order_hub_system.payment.repository.PaymentRepository;
import demo.order_hub_system.user.entity.User;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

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
 * payment-concurrency-hardening-20261226: approve()에 바깥 트랜잭션이 없어졌으므로 위의 "바깥 오염" 설명은
 *   누군가 트랜잭션 안에서 호출할 때의 방어로만 남는다. (study/study_payment-lock-and-connection-usage.md)
 * (참고: study/study_payment-approval-idempotency.md)
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentWriter {

    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final OrderService orderService;
    private final EntityManager entityManager;
    private final BusinessMetrics businessMetrics;

    /** 예약 결과. created가 false면 같은 키의 기존 결제이므로 PG를 다시 부르면 안 된다 */
    public record Reservation(Payment payment, boolean created) {}

    /**
     * 1단계: PG를 부르기 전에 PENDING 결제를 커밋해 주문을 "결제 중"으로 잡아 둔다.
     *
     * payment-gateway-failure-20261227: 예전에는 저장과 주문 완료를 한 트랜잭션에 묶었지만,
     * 그 사이에 외부 호출이 생기면 응답을 잃었을 때 "요청했다"는 기록까지 사라진다.
     * 기록을 먼저 남기고, 결과는 settle()에서 확정한다. (study/study_payment-gateway-unknown-result.md)
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Reservation reserve(Long orderId, String idempotencyKey, User requestedBy) {
        Order order = lockOrder(orderId);

        // 잠금을 기다리는 동안 같은 키의 요청이 끝났다면 멱등 재생
        Optional<Payment> sameKey = paymentRepository.findByIdempotencyKey(idempotencyKey);
        if (sameKey.isPresent()) {
            if (!sameKey.get().isForOrder(orderId)) {
                throw new IllegalStateException(KEY_USED_FOR_OTHER_ORDER);
            }
            return new Reservation(sameKey.get(), false);
        }
        if (order.getStatus() == OrderStatus.CANCELLED) {
            throw new IllegalStateException("취소된 주문은 결제할 수 없습니다");
        }
        paymentRepository.findByOrderAndStatusNot(order, PaymentStatus.FAILED).ifPresent(active -> {
            throw new IllegalStateException(blockedBy(active));
        });
        if (order.getStatus() == OrderStatus.COMPLETED) {
            throw new IllegalStateException("이미 완료된 주문입니다");
        }

        Payment payment = Payment.builder()
                .order(order)
                .idempotencyKey(idempotencyKey)
                .amount(order.getTotalPrice())
                .approvedBy(requestedBy)
                .status(PaymentStatus.PENDING)
                .build();
        // saveAndFlush : unique 제약 위반이면 이 REQUIRES_NEW 트랜잭션이 커밋되기 전에(=여기서) 예외가 발생하게 한다
        return new Reservation(paymentRepository.saveAndFlush(payment), true);
    }

    /**
     * 2단계: PG 결과를 반영한다. 승인이면 결제 확정과 주문 완료를 한 트랜잭션에서 처리한다
     * (fix-payment-order-consistency-20261109의 "함께 성공/함께 롤백"은 여기서 지킨다).
     * PENDING이 아니면 누가 먼저 확정한 것이므로 건드리지 않는다.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Payment settle(Long orderId, Long paymentId, PaymentGateway.Result result) {
        Order order = lockOrder(orderId);
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("결제를 찾을 수 없습니다"));
        entityManager.refresh(payment);

        if (payment.getStatus() != PaymentStatus.PENDING) {
            if (payment.getStatus() == PaymentStatus.FAILED && result == PaymentGateway.Result.APPROVED) {
                // 돈은 빠졌는데 실패로 확정된 경우. 자동으로 되돌리지 않고 사람이 확인한다
                log.error("실패 처리한 결제를 PG가 승인함 - 환불 확인 필요: paymentId={}", paymentId);
            }
            return payment;
        }
        if (result == PaymentGateway.Result.APPROVED) {
            payment.approve();
            // 결제 승인 후 주문 상태 전이는 OrderService가 책임진다 (REQUIRED라서 이 트랜잭션에 합류)
            orderService.completeAfterPayment(order, payment.getApprovedBy());
            businessMetrics.paymentApproved(); // observability-metrics-20261226: 커밋 뒤에 센다
        } else {
            payment.fail();
            businessMetrics.paymentDeclined();
        }
        return payment;
    }

    // payment-concurrency-hardening-20261226: 주문 행을 잠근 뒤에 상태를 다시 판단한다
    private Order lockOrder(Long orderId) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("주문을 찾을 수 없습니다"));
        // 화면 요청(open-in-view)에서는 앞에서 읽은 객체가 그대로 돌아오고 잠금 조회만으로는 값이 갱신되지 않는다
        entityManager.refresh(order, LockModeType.PESSIMISTIC_WRITE);
        return order;
    }

    /** payment-gateway-failure-20261227: 실패가 아닌 결제가 이미 있을 때의 안내 (PaymentService도 사용) */
    static String blockedBy(Payment active) {
        return active.getStatus() == PaymentStatus.PENDING
                ? "이 주문은 결제 결과를 확인 중입니다. 잠시 후 다시 확인해 주세요"
                : "이미 결제된 주문입니다";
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
