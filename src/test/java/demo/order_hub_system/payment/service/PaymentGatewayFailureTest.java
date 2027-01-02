package demo.order_hub_system.payment.service;

import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.order.service.OrderService;
import demo.order_hub_system.payment.entity.Payment;
import demo.order_hub_system.payment.entity.PaymentStatus;
import demo.order_hub_system.payment.gateway.PaymentGateway;
import demo.order_hub_system.payment.gateway.PaymentGateway.Result;
import demo.order_hub_system.user.entity.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * payment-gateway-failure-20261227: PG가 거절하거나 응답하지 않을 때 돈·주문·재고가 어긋나지 않는지 검증
 *
 * 핵심: 타임아웃은 "실패"가 아니라 "모름"이다. 모르는 동안에는 주문을 취소·만료시키지 않고,
 * 다른 결제도 받지 않으며, 나중에 PG에 물어 확정한다.
 * PG만 가짜(@MockitoBean)이고 DB는 실제로 커밋한다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class PaymentGatewayFailureTest extends PaymentFixture {

    @Autowired
    private PaymentService paymentService;
    @Autowired
    private PaymentReconciliationService reconciliationService;
    @Autowired
    private OrderService orderService;

    @MockitoBean
    private PaymentGateway gateway;

    private Long adminId;

    @AfterEach
    void deleteAdmin() {
        // 관리자는 상태 이력을 남기지 않는 경로(거부)에서만 쓰므로 바로 지울 수 있다
        if (adminId != null) userRepository.deleteById(adminId);
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private Payment approve(String key) {
        return paymentService.approve(orderId, key, username);
    }

    private void gatewayTimesOut() {
        when(gateway.charge(anyString(), any())).thenThrow(new IllegalStateException("timeout"));
    }

    private int reconcileNow() {
        return reconciliationService.reconcile(LocalDateTime.now().plusSeconds(1));
    }

    private Payment reload(Payment payment) {
        return paymentRepository.findById(payment.getId()).orElseThrow();
    }

    @Test
    @DisplayName("거절되면 결제는 FAILED, 주문은 대기중 그대로이고 새 키로 다시 결제할 수 있다")
    void declined_keepsOrderPending_andAllowsRetry() {
        when(gateway.charge(anyString(), any())).thenReturn(Result.DECLINED, Result.APPROVED);

        Payment declined = approve(key());
        assertThat(declined.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(status(orderId)).isEqualTo(OrderStatus.PENDING);
        assertThat(stock()).isEqualTo(10);

        Payment retried = approve(key());
        assertThat(retried.getStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(status(orderId)).isEqualTo(OrderStatus.COMPLETED);
        assertThat(paymentRepository.findAllByOrder(orderRepository.findById(orderId).orElseThrow()))
                .as("실패 이력은 남는다").hasSize(2);
    }

    @Test
    @DisplayName("타임아웃이면 PENDING으로 남고, 그동안 취소·상태 변경·만료·다른 결제가 모두 막힌다")
    void timeout_leavesPending_andBlocksEverythingElse() {
        gatewayTimesOut();
        User admin = userRepository.saveAndFlush(User.builder()
                .username("admin-" + UUID.randomUUID()).password("encoded")
                .email(UUID.randomUUID() + "@example.com").role(User.Role.ADMIN).build());
        adminId = admin.getId();

        Payment payment = approve(key());

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThatThrownBy(() -> orderService.cancel(orderId, username))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("확인 중");
        assertThatThrownBy(() -> orderService.updateStatus(orderId, OrderStatus.CANCELLED, admin.getUsername()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("확인 중");
        assertThat(orderService.expire(orderId, LocalDateTime.now().plusSeconds(1))).isFalse();
        assertThatThrownBy(() -> approve(key()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("확인 중");
        assertThat(status(orderId)).isEqualTo(OrderStatus.PENDING);
        assertThat(stock()).isEqualTo(10);
    }

    @Test
    @DisplayName("PENDING에 같은 키로 재요청하면 PG를 다시 부르지 않고 같은 결제를 돌려준다")
    void pendingReplay_doesNotChargeAgain() {
        gatewayTimesOut();
        String key = key();

        Payment first = approve(key);
        Payment again = approve(key);

        assertThat(again.getId()).isEqualTo(first.getId());
        assertThat(again.getStatus()).isEqualTo(PaymentStatus.PENDING);
        verify(gateway, times(1)).charge(anyString(), any());
    }

    @Test
    @DisplayName("PG가 승인한 PENDING은 결과 확인 작업이 주문을 완료시킨다")
    void reconcile_completesOrderApprovedByGateway() {
        gatewayTimesOut();
        Payment payment = approve(key());
        when(gateway.find(payment.getIdempotencyKey())).thenReturn(Result.APPROVED);

        assertThat(reconcileNow()).isEqualTo(1);

        assertThat(reload(payment).getStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(reload(payment).getApprovedAt()).isNotNull();
        assertThat(status(orderId)).isEqualTo(OrderStatus.COMPLETED);
    }

    @Test
    @DisplayName("PG에 없는 PENDING은 실패로 확정되고, 그 뒤에는 취소할 수 있다")
    void reconcile_failsPaymentUnknownToGateway_thenOrderCanBeCancelled() {
        gatewayTimesOut();
        Payment payment = approve(key());
        when(gateway.find(anyString())).thenReturn(Result.NOT_FOUND);

        assertThat(reconcileNow()).isEqualTo(1);

        assertThat(reload(payment).getStatus()).isEqualTo(PaymentStatus.FAILED);
        orderService.cancel(orderId, username);
        assertThat(status(orderId)).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    @DisplayName("방금 만든 PENDING(아직 PG 응답 대기 중일 수 있음)은 확인 대상이 아니다")
    void reconcile_skipsRecentPayments() {
        gatewayTimesOut();
        Payment payment = approve(key());
        when(gateway.find(anyString())).thenReturn(Result.NOT_FOUND);

        assertThat(reconciliationService.reconcile(LocalDateTime.now().minusMinutes(1))).isZero();
        assertThat(reload(payment).getStatus()).isEqualTo(PaymentStatus.PENDING);
    }

    @Test
    @DisplayName("결과 조회도 실패하면 PENDING 그대로 두고 다음 주기에 다시 확인한다")
    void reconcile_keepsPendingWhenLookupFails() {
        gatewayTimesOut();
        Payment payment = approve(key());
        when(gateway.find(anyString())).thenThrow(new IllegalStateException("timeout"));

        assertThat(reconcileNow()).isZero();
        assertThat(reload(payment).getStatus()).isEqualTo(PaymentStatus.PENDING);
    }

    @Test
    @DisplayName("실패한 결제만 있는 주문은 만료 대상이다")
    void failedPayment_doesNotBlockExpiry() {
        when(gateway.charge(anyString(), any())).thenReturn(Result.DECLINED);
        approve(key());
        LocalDateTime cutoff = LocalDateTime.now().plusSeconds(1);

        List<Long> candidates = orderRepository.findUnpaidIdsCreatedBefore(
                OrderStatus.PENDING, cutoff, org.springframework.data.domain.Limit.of(1000));

        assertThat(candidates).contains(orderId);
        assertThat(orderService.expire(orderId, cutoff)).isTrue();
    }

    @Test
    @DisplayName("PG 호출은 DB 트랜잭션 밖에서 한다 (응답을 기다리는 동안 행 잠금을 쥐지 않는다)")
    void gatewayIsCalledOutsideTransaction() {
        AtomicBoolean inTransaction = new AtomicBoolean(true);
        when(gateway.charge(anyString(), any())).thenAnswer(invocation -> {
            inTransaction.set(TransactionSynchronizationManager.isActualTransactionActive());
            return Result.APPROVED;
        });

        approve(key());

        assertThat(inTransaction).isFalse();
    }
}
