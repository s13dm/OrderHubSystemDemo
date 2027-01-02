package demo.order_hub_system.payment.service;

import demo.order_hub_system.order.entity.OrderStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * payment-gateway-failure-20261227: 설정을 켜면 결과 확인 작업이 스스로 돌아 PENDING을 확정하는지 검증.
 * 스케줄러가 다른 테스트의 데이터를 건드리지 않게 끝나면 컨텍스트를 버린다.
 */
@SpringBootTest(properties = {
        "payment.gateway.mode=timeout-after-approval",
        "payment.reconcile.enabled=true",
        "payment.reconcile.older-than=0s",
        "payment.reconcile.check-interval=100ms"
})
@DirtiesContext
class PaymentReconciliationSchedulerTest extends PaymentFixture {

    @Autowired
    private PaymentService paymentService;

    @Test
    @DisplayName("PG가 승인한 PENDING 결제는 스케줄러가 주문 완료로 확정한다")
    void scheduler_settlesPendingPayment() throws InterruptedException {
        paymentService.approve(orderId, UUID.randomUUID().toString(), username);

        long deadline = System.currentTimeMillis() + 5_000;
        while (status(orderId) != OrderStatus.COMPLETED && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }

        assertThat(status(orderId)).isEqualTo(OrderStatus.COMPLETED);
    }
}
