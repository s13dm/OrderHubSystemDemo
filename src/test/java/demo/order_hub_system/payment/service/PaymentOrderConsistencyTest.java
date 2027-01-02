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
import demo.order_hub_system.user.entity.User;
import demo.order_hub_system.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;

/**
 * fix-payment-order-consistency-20261109: "결제 저장"과 "주문 완료 처리"가 함께 성공하거나 함께 실패하는지 검증
 *
 * 문제: 결제 INSERT는 REQUIRES_NEW로 먼저 커밋되고, 주문 완료 처리는 그 뒤 바깥 트랜잭션에서 실행됐다.
 * 그 사이에 완료 처리가 실패하면 "결제는 있는데 주문은 PENDING"인 상태가 남고,
 * 같은 키로 재시도해도 맨 앞의 "이미 처리된 키" 분기가 결제만 돌려줘서 주문이 영영 완료되지 않았다.
 *
 * payment-gateway-failure-20261227: PG 호출이 생기면서 "결제 기록까지 롤백"은 더 이상 옳지 않다
 *   (PG는 이미 승인했으므로 기록이 사라지면 돈만 빠진다). 이제는 PENDING으로 남기고 나중에 확정한다.
 *
 * 검증 방법: OrderService.completeAfterPayment를 스파이로 한 번 실패시킨 뒤
 *   1) 승인 확정이 함께 롤백되어 결제는 PENDING, 주문도 PENDING인지
 *   2) 결과 확인 작업이 돌면 결제 1건 APPROVED + 주문 COMPLETED + 완료 이력 1건으로 복구되는지
 * 트랜잭션을 걸지 않는 테스트다 (커밋 여부가 검증 대상). 만든 데이터는 테스트 끝에 직접 지운다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class PaymentOrderConsistencyTest {

    @Autowired
    private UserRepository userRepository;
    @Autowired
    private ProductRepository productRepository;
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private OrderStatusHistoryRepository orderStatusHistoryRepository;
    @Autowired
    private PaymentRepository paymentRepository;
    @Autowired
    private PaymentService paymentService;
    @Autowired
    private PaymentReconciliationService reconciliationService;

    @MockitoSpyBean
    private OrderService orderService; // 실제 동작은 그대로 두고, 필요할 때만 실패하게 만든다

    private long orderCountBefore;
    private Long userId;
    private Long productId;
    private Long orderId;
    private String username;
    private String idempotencyKey;

    @BeforeEach
    void setUp() {
        orderCountBefore = orderRepository.count();

        User user = userRepository.saveAndFlush(User.builder()
                .username("consistency-" + UUID.randomUUID())
                .password("encoded")
                .email("consistency-" + UUID.randomUUID() + "@example.com")
                .role(User.Role.USER)
                .build());
        userId = user.getId();
        username = user.getUsername();

        Product product = productRepository.saveAndFlush(Product.builder()
                .name("결제 일관성 테스트 상품-" + UUID.randomUUID())
                .price(new BigDecimal("1000"))
                .stockQuantity(10)
                .build());
        productId = product.getId();

        Order order = orderRepository.saveAndFlush(Order.builder()
                .user(user)
                .product(product)
                .productName(product.getName())
                .quantity(2)
                .price(product.getPrice())
                .status(OrderStatus.PENDING)
                .build());
        orderId = order.getId();
        idempotencyKey = UUID.randomUUID().toString();
    }

    @AfterEach
    void cleanUp() {
        // 외래키 순서: 결제 → 상태 이력 → 주문 → 상품/사용자
        paymentRepository.findAll().stream()
                .filter(p -> idempotencyKey.equals(p.getIdempotencyKey()))
                .forEach(paymentRepository::delete);
        orderRepository.findById(orderId).ifPresent(order -> {
            orderStatusHistoryRepository.deleteAll(orderStatusHistoryRepository.findByOrderOrderByChangedAtDesc(order));
            orderRepository.delete(order);
        });
        productRepository.deleteById(productId);
        userRepository.deleteById(userId);

        // 정리가 빠지면 다른 테스트가 아니라 여기서 실패하게 한다 (DashboardApiControllerTest 간헐 실패 교훈)
        assertThat(orderRepository.count()).as("이 테스트가 남긴 주문이 없어야 한다").isEqualTo(orderCountBefore);
    }

    @Test
    @DisplayName("주문 완료 처리가 실패하면 결제는 PENDING으로 남고, 결과 확인 작업이 결제·주문 완료를 함께 복구한다")
    void completionFailure_leavesPending_andReconciliationRecovers() {
        doThrow(new IllegalStateException("주문 완료 처리 실패(시뮬레이션)"))
                .when(orderService).completeAfterPayment(any(), any());

        Payment first = paymentService.approve(orderId, idempotencyKey, username);

        assertThat(first.getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(paymentRepository.findByIdempotencyKey(idempotencyKey).orElseThrow().getStatus())
                .as("완료 처리가 실패했는데 승인만 커밋되면 안 된다").isEqualTo(PaymentStatus.PENDING);
        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.PENDING);

        doCallRealMethod().when(orderService).completeAfterPayment(any(), any());
        reconciliationService.reconcile(LocalDateTime.now().plusSeconds(1));

        assertThat(paymentRepository.findByIdempotencyKey(idempotencyKey).orElseThrow().getStatus())
                .isEqualTo(PaymentStatus.APPROVED);
        Order reloaded = orderRepository.findById(orderId).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(OrderStatus.COMPLETED);
        assertThat(orderStatusHistoryRepository.findByOrderOrderByChangedAtDesc(reloaded).stream()
                .filter(h -> h.getToStatus() == OrderStatus.COMPLETED).count()).isEqualTo(1);
    }
}
