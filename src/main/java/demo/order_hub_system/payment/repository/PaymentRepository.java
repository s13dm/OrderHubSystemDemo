package demo.order_hub_system.payment.repository;

import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.payment.entity.Payment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    // 멱등성 재생(replay) 확인용 - 같은 idempotencyKey로 들어온 요청은 이걸로 기존 결과를 찾는다
    Optional<Payment> findByIdempotencyKey(String idempotencyKey);

    // "이 주문이 이미 결제됐는지" 확인용 - Payment.order에 걸린 unique 제약과 짝을 이룬다
    Optional<Payment> findByOrder(Order order);
}