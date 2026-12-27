package demo.order_hub_system.payment.service;

import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.order.repository.OrderRepository;
import demo.order_hub_system.order.repository.OrderStatusHistoryRepository;
import demo.order_hub_system.order.service.OrderService;
import demo.order_hub_system.payment.entity.Payment;
import demo.order_hub_system.payment.entity.PaymentStatus;
import demo.order_hub_system.payment.repository.PaymentRepository;
import demo.order_hub_system.product.entity.Product;
import demo.order_hub_system.product.repository.ProductRepository;
import demo.order_hub_system.product.service.ProductService;
import demo.order_hub_system.user.entity.User;
import demo.order_hub_system.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;

/**
 * payment-concurrency-hardening-20261226: 결제와 취소가 겹쳐도 "취소됐는데 결제됨" 같은 상태가 생기지 않는지 검증
 *
 * 문제: Order에는 버전도 잠금도 없어서, 결제와 취소가 둘 다 "PENDING"을 읽고 각자 커밋할 수 있었다.
 *   결과는 결제가 남은 취소 주문, 또는 재고가 복구된 완료 주문이었다.
 * 검증 방법: 한쪽 트랜잭션을 중간에 멈춰 둔 상태에서 다른 쪽을 실행해, 겹치는 순서를 결정적으로 만든다.
 *
 * 마지막 테스트: 동시 요청 뒤 unique 위반 → 재조회했더니 "다른 주문의 키"였던 분기(HANDOVER에 미테스트로 남아 있던 것)
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class PaymentCancelRaceTest extends PaymentFixture {

    @Autowired
    private PaymentService paymentService;
    @Autowired
    private TransactionTemplate transactionTemplate;
    @MockitoSpyBean
    private OrderService orderService;
    @MockitoSpyBean
    private ProductService productService;

    @Test
    @DisplayName("결제가 진행 중일 때 들어온 취소는 기다렸다가 거부되고, 재고는 복구되지 않는다")
    void cancelDuringPayment_waitsAndIsRejected() throws Exception {
        CountDownLatch paying = new CountDownLatch(1);
        doAnswer(invocation -> {
            paying.countDown();
            Thread.sleep(500); // 결제 트랜잭션이 아직 커밋 전인 구간
            return invocation.callRealMethod();
        }).when(orderService).completeAfterPayment(any(), any());

        CompletableFuture<Payment> payment = CompletableFuture.supplyAsync(
                () -> paymentService.approve(orderId, UUID.randomUUID().toString(), username));
        assertThat(paying.await(5, TimeUnit.SECONDS)).isTrue();

        assertThatThrownBy(() -> orderService.cancel(orderId, username))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("완료된 주문은 취소할 수 없습니다");

        payment.get(5, TimeUnit.SECONDS);
        assertThat(status(orderId)).isEqualTo(OrderStatus.COMPLETED);
        assertThat(hasPayment(orderId)).isTrue();
        assertThat(stock()).as("취소가 거부됐으니 재고가 복구되면 안 된다").isEqualTo(10);
    }

    @Test
    @DisplayName("취소가 진행 중일 때 들어온 결제는 기다렸다가 거부되고, 결제가 남지 않는다")
    void paymentDuringCancel_waitsAndIsRejected() throws Exception {
        CountDownLatch cancelling = new CountDownLatch(1);
        doAnswer(invocation -> {
            cancelling.countDown();
            Thread.sleep(500); // 취소 트랜잭션이 아직 커밋 전인 구간
            return invocation.callRealMethod();
        }).when(productService).increaseStock(any(), anyInt());

        CompletableFuture<Void> cancel = CompletableFuture.runAsync(() -> orderService.cancel(orderId, username));
        assertThat(cancelling.await(5, TimeUnit.SECONDS)).isTrue();

        assertThatThrownBy(() -> paymentService.approve(orderId, UUID.randomUUID().toString(), username))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("취소된 주문은 결제할 수 없습니다");

        cancel.get(5, TimeUnit.SECONDS);
        assertThat(status(orderId)).isEqualTo(OrderStatus.CANCELLED);
        assertThat(hasPayment(orderId)).isFalse();
    }

    @Test
    @DisplayName("같은 키를 두 주문이 동시에 쓰면, 늦은 쪽은 unique 제약에 걸린 뒤 남의 결제를 받지 않고 거부된다")
    void keyTakenByOtherOrderAtInsertTime_isRejected() throws Exception {
        String key = UUID.randomUUID().toString();
        Long otherOrderId = newOrder();
        CountDownLatch firstInserted = new CountDownLatch(1);
        doAnswer(invocation -> {
            firstInserted.countDown();
            Thread.sleep(500); // 첫 결제는 INSERT까지 했지만 아직 커밋 전 → 두 번째 요청의 조회에는 안 보인다
            return invocation.callRealMethod();
        }).doCallRealMethod().when(orderService).completeAfterPayment(any(), any());

        CompletableFuture<Payment> first = CompletableFuture.supplyAsync(
                () -> paymentService.approve(orderId, key, username));
        assertThat(firstInserted.await(5, TimeUnit.SECONDS)).isTrue();

        assertThatThrownBy(() -> paymentService.approve(otherOrderId, key, username))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("다른 주문에 이미 사용된 멱등성 키입니다");

        first.get(5, TimeUnit.SECONDS);
        assertThat(hasPayment(otherOrderId)).isFalse();
        assertThat(status(otherOrderId)).isEqualTo(OrderStatus.PENDING);
    }

    /**
     * payment-gateway-failure-20261227: PENDING 결제가 커밋되는 순간과 겹친 취소.
     * MySQL(REPEATABLE READ)에서는 취소 트랜잭션이 잠금 전에 스냅샷을 잡으므로, PENDING을 일반 SELECT로
     * 읽으면 놓친다. H2에서는 드러나지 않는다.
     */
    @Test
    @DisplayName("결제를 시작하는 도중에 들어온 취소는 기다렸다가 거부된다")
    void cancelWhilePaymentIsBeingReserved_isRejected() throws Exception {
        CountDownLatch locked = new CountDownLatch(1);
        CompletableFuture<Void> reserving = CompletableFuture.runAsync(() ->
                transactionTemplate.executeWithoutResult(tx -> {
                    Order order = orderRepository.findByIdForUpdate(orderId).orElseThrow();
                    paymentRepository.saveAndFlush(Payment.builder()
                            .order(order)
                            .idempotencyKey(UUID.randomUUID().toString())
                            .amount(order.getTotalPrice())
                            .approvedBy(userRepository.findById(userId).orElseThrow())
                            .status(PaymentStatus.PENDING)
                            .build());
                    locked.countDown();
                    pause();
                }));
        assertThat(locked.await(5, TimeUnit.SECONDS)).isTrue();

        assertThatThrownBy(() -> orderService.cancel(orderId, username))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("확인 중");

        reserving.get(5, TimeUnit.SECONDS);
        assertThat(status(orderId)).isEqualTo(OrderStatus.PENDING);
        assertThat(stock()).isEqualTo(10);
    }

    private static void pause() {
        try {
            Thread.sleep(500);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
