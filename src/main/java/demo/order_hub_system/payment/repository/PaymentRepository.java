package demo.order_hub_system.payment.repository;

import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.payment.entity.Payment;
import demo.order_hub_system.payment.entity.PaymentStatus;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    // 멱등성 재생(replay) 확인용 - 같은 idempotencyKey로 들어온 요청은 이걸로 기존 결과를 찾는다
    Optional<Payment> findByIdempotencyKey(String idempotencyKey);

    // payment-gateway-failure-20261227: 실패를 뺀 결제(PENDING/APPROVED)는 주문당 최대 1건
    Optional<Payment> findByOrderAndStatusNot(Order order, PaymentStatus status);

    List<Payment> findAllByOrder(Order order);

    // payment-gateway-failure-20261227: 결과 확인 대상 (오래된 것부터)
    List<Payment> findByStatusAndCreatedAtBeforeOrderByCreatedAt(PaymentStatus status, LocalDateTime cutoff, Limit limit);
}