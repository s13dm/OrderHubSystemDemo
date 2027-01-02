package demo.order_hub_system.payment.service;

import demo.order_hub_system.payment.entity.Payment;
import demo.order_hub_system.payment.entity.PaymentStatus;
import demo.order_hub_system.payment.gateway.PaymentGateway;
import demo.order_hub_system.payment.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * payment-gateway-failure-20261227: 결과를 모르는 결제(PENDING)를 PG에 물어 확정한다.
 * 트랜잭션을 걸지 않는다 - PG 조회는 밖에서, 반영은 결제마다 PaymentWriter의 짧은 트랜잭션에서 한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentReconciliationService {

    private final PaymentRepository paymentRepository;
    private final PaymentWriter paymentWriter;
    private final PaymentGateway paymentGateway;

    /**
     * @param cutoff 이 시각 전에 만든 PENDING만 확인한다. 방금 만든 것은 PG 응답을 기다리는 중일 수 있어
     *               "PG에 없음"으로 잘못 실패 처리할 수 있다.
     * @return 확정한 건수
     */
    public int reconcile(LocalDateTime cutoff) {
        List<Payment> pending = paymentRepository.findByStatusAndCreatedAtBeforeOrderByCreatedAt(
                PaymentStatus.PENDING, cutoff, Limit.of(100));
        int settled = 0;
        for (Payment payment : pending) {
            try {
                PaymentGateway.Result result = paymentGateway.find(payment.getIdempotencyKey());
                paymentWriter.settle(payment.getOrder().getId(), payment.getId(), result);
                settled++;
            } catch (RuntimeException e) {
                // 한 건의 실패가 나머지를 막지 않게 하고, 다음 주기에 다시 시도한다
                log.warn("결제 결과 확인 실패 (paymentId={}): {}", payment.getId(), e.toString());
            }
        }
        return settled;
    }
}
