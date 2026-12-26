package demo.order_hub_system.order.service;

import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.order.entity.OrderStatusHistory;
import demo.order_hub_system.payment.entity.Payment;
import demo.order_hub_system.payment.service.PaymentFixture;
import demo.order_hub_system.payment.service.PaymentService;
import demo.order_hub_system.product.entity.Product;
import demo.order_hub_system.product.service.ProductService;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;

/**
 * order-expiry-20261226: 기한이 지난 미결제 주문만 한 번 취소되고 재고가 돌아오는지 검증
 *
 * 검증 대상: 만료 조건(상태·기한·결제 여부), 결제와의 경합, 중복 실행(여러 서버), 한 건 실패의 격리
 * 방식: 주문의 created_at을 과거로 돌리고, 겹치는 순서는 한쪽 트랜잭션을 멈춰 결정적으로 만든다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class OrderExpiryTest extends PaymentFixture {

    @Autowired
    private OrderExpiryService orderExpiryService;
    @Autowired
    private PaymentService paymentService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private MeterRegistry meterRegistry;
    @MockitoSpyBean
    private OrderService orderService;
    @MockitoSpyBean
    private ProductService productService;

    private final LocalDateTime cutoff = LocalDateTime.now().minusMinutes(30);

    private void createdHoursAgo(Long id, int hours) {
        jdbcTemplate.update("UPDATE orders SET created_at = ? WHERE id = ?",
                Timestamp.valueOf(LocalDateTime.now().minusHours(hours)), id);
    }

    private void setStatus(Long id, OrderStatus status) {
        jdbcTemplate.update("UPDATE orders SET status = ? WHERE id = ?", status.name(), id);
    }

    private double expiredCount() {
        return meterRegistry.counter("orders.expired").count();
    }

    @Test
    @DisplayName("기한이 지난 미결제 주문은 취소되고 재고가 돌아오며, 이력의 변경자는 비어 있다(시스템)")
    void expiresOldPendingOrder() {
        createdHoursAgo(orderId, 2);
        double before = expiredCount();

        assertThat(orderExpiryService.expireOrdersCreatedBefore(cutoff)).isEqualTo(1);

        assertThat(status(orderId)).isEqualTo(OrderStatus.CANCELLED);
        assertThat(stock()).isEqualTo(12);
        OrderStatusHistory history = orderStatusHistoryRepository
                .findByOrderOrderByChangedAtDesc(orderRepository.findById(orderId).orElseThrow()).get(0);
        assertThat(history.getToStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(history.getChangedBy()).isNull();
        assertThat(expiredCount() - before).isEqualTo(1);
    }

    @Test
    @DisplayName("기한 전 주문, 처리중·완료 주문은 건드리지 않는다")
    void keepsRecentAndNonPendingOrders() {
        Long processing = newOrder();
        Long completed = newOrder();
        createdHoursAgo(processing, 2);
        createdHoursAgo(completed, 2);
        setStatus(processing, OrderStatus.PROCESSING);
        setStatus(completed, OrderStatus.COMPLETED);

        assertThat(orderExpiryService.expireOrdersCreatedBefore(cutoff)).isZero();

        assertThat(status(orderId)).isEqualTo(OrderStatus.PENDING);
        assertThat(status(processing)).isEqualTo(OrderStatus.PROCESSING);
        assertThat(status(completed)).isEqualTo(OrderStatus.COMPLETED);
        assertThat(stock()).isEqualTo(10);
    }

    @Test
    @DisplayName("결제 기록이 있는데 대기중으로 남은 옛 데이터는 취소하지 않는다")
    void keepsPaidOrderLeftPending() {
        paymentService.approve(orderId, UUID.randomUUID().toString(), username);
        setStatus(orderId, OrderStatus.PENDING); // 18단계 이전에 생길 수 있었던 불일치 재현
        createdHoursAgo(orderId, 2);

        assertThat(orderExpiryService.expireOrdersCreatedBefore(cutoff)).isZero();

        assertThat(status(orderId)).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    @DisplayName("결제가 진행 중인 주문을 만료시키려 하면, 기다렸다가 건너뛴다")
    void expiryDuringPayment_skips() throws Exception {
        createdHoursAgo(orderId, 2);
        CountDownLatch paying = new CountDownLatch(1);
        doAnswer(invocation -> {
            paying.countDown();
            Thread.sleep(500);
            return invocation.callRealMethod();
        }).when(orderService).completeAfterPayment(any(), any());

        CompletableFuture<Payment> payment = CompletableFuture.supplyAsync(
                () -> paymentService.approve(orderId, UUID.randomUUID().toString(), username));
        assertThat(paying.await(5, TimeUnit.SECONDS)).isTrue();

        assertThat(orderExpiryService.expireOrdersCreatedBefore(cutoff)).isZero();

        payment.get(5, TimeUnit.SECONDS);
        assertThat(status(orderId)).isEqualTo(OrderStatus.COMPLETED);
        assertThat(stock()).isEqualTo(10);
    }

    @Test
    @DisplayName("만료 처리 중인 주문을 결제하려 하면, 기다렸다가 거부된다")
    void paymentDuringExpiry_isRejected() throws Exception {
        createdHoursAgo(orderId, 2);
        CountDownLatch expiring = pauseStockRestore();
        CompletableFuture<Integer> expiry = CompletableFuture.supplyAsync(
                () -> orderExpiryService.expireOrdersCreatedBefore(cutoff));
        assertThat(expiring.await(5, TimeUnit.SECONDS)).isTrue();

        assertThatThrownBy(() -> paymentService.approve(orderId, UUID.randomUUID().toString(), username))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("취소된 주문은 결제할 수 없습니다");

        assertThat(expiry.get(5, TimeUnit.SECONDS)).isEqualTo(1);
        assertThat(hasPayment(orderId)).isFalse();
    }

    @Test
    @DisplayName("만료 작업이 동시에 두 번 돌아도(서버 2대) 재고는 한 번만 돌아온다")
    void concurrentRuns_restoreStockOnce() throws Exception {
        createdHoursAgo(orderId, 2);
        CountDownLatch expiring = pauseStockRestore();
        CompletableFuture<Integer> first = CompletableFuture.supplyAsync(
                () -> orderExpiryService.expireOrdersCreatedBefore(cutoff));
        assertThat(expiring.await(5, TimeUnit.SECONDS)).isTrue();

        assertThat(orderExpiryService.expireOrdersCreatedBefore(cutoff)).isZero();

        assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo(1);
        assertThat(stock()).isEqualTo(12);
    }

    @Test
    @DisplayName("한 주문이 재고 충돌로 실패해도 나머지는 처리되고, 실패한 주문은 다음 주기에 처리된다")
    void oneFailureDoesNotBlockOthers() {
        Long second = newOrder();
        createdHoursAgo(orderId, 3);
        createdHoursAgo(second, 2);
        doThrow(new ObjectOptimisticLockingFailureException(Product.class, productId))
                .doCallRealMethod()
                .when(productService).increaseStock(any(), anyInt());

        assertThat(orderExpiryService.expireOrdersCreatedBefore(cutoff)).isEqualTo(1);
        assertThat(status(orderId)).as("실패한 주문은 롤백").isEqualTo(OrderStatus.PENDING);
        assertThat(status(second)).isEqualTo(OrderStatus.CANCELLED);

        assertThat(orderExpiryService.expireOrdersCreatedBefore(cutoff)).isEqualTo(1);
        assertThat(status(orderId)).isEqualTo(OrderStatus.CANCELLED);
        assertThat(stock()).isEqualTo(14);
    }

    private CountDownLatch pauseStockRestore() {
        CountDownLatch paused = new CountDownLatch(1);
        doAnswer(invocation -> {
            paused.countDown();
            Thread.sleep(500);
            return invocation.callRealMethod();
        }).when(productService).increaseStock(any(), anyInt());
        return paused;
    }
}
