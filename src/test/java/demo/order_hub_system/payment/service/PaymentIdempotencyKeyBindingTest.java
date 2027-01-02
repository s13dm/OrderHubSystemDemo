package demo.order_hub_system.payment.service;

import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.order.repository.OrderRepository;
import demo.order_hub_system.order.repository.OrderStatusHistoryRepository;
import demo.order_hub_system.payment.entity.Payment;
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
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * bind-idempotency-key-to-order-20261109: 멱등성 키가 "그 키를 처음 쓴 주문"과 "접근 권한이 있는 사용자"에 묶이는지 검증
 *
 * 문제: approve()의 맨 앞 "이미 처리된 키" 분기가 권한 검사보다 먼저 실행되고, 키가 어느 주문의 것인지도 보지 않아서
 *   - 남의 결제 키를 알면 접근 권한이 없는 주문 요청으로도 그 결제를 돌려받을 수 있었다 (정보 노출)
 *   - 같은 키를 다른 주문에 쓰면 "그 주문도 결제됨"처럼 성공 응답이 나가는데 실제로는 아무 결제도 일어나지 않았다
 *
 * 시나리오 (사용자 A, B 각자 본인 주문 보유. A가 keyA로 자기 주문을 결제한 상태에서):
 *   1) B가 keyA로 A의 주문에 요청 → 접근 거부 (결제를 돌려받으면 안 됨)
 *   2) B가 keyA로 B 본인의 주문에 요청 → 거부 (키는 처음 쓴 주문에만 유효), B의 주문은 결제되지 않음
 *   3) A가 keyA로 같은 주문을 다시 요청 → 기존 결제 그대로 반환 (멱등 재시도는 계속 정상 동작)
 *
 * 트랜잭션 없이 커밋하는 테스트라, 만든 데이터는 끝에 직접 지우고 주문 수까지 확인한다
 * (study/study_flaky-test-shared-db-leak-and-class-order.md).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class PaymentIdempotencyKeyBindingTest {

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

    private long orderCountBefore;
    private User userA;
    private User userB;
    private Product product;
    private Order orderA;
    private Order orderB;
    private String keyA;
    private Payment paymentOfA;

    @BeforeEach
    void setUp() {
        orderCountBefore = orderRepository.count();
        userA = saveUser("binding-a-");
        userB = saveUser("binding-b-");
        product = productRepository.saveAndFlush(Product.builder()
                .name("키 바인딩 테스트 상품-" + UUID.randomUUID())
                .price(new BigDecimal("1000"))
                .stockQuantity(10)
                .build());
        orderA = savePendingOrder(userA);
        orderB = savePendingOrder(userB);

        // A가 keyA로 자기 주문을 결제해 둔 상태
        keyA = UUID.randomUUID().toString();
        paymentOfA = paymentService.approve(orderA.getId(), keyA, userA.getUsername());
    }

    @AfterEach
    void cleanUp() {
        // 외래키 순서: 결제 → 상태 이력 → 주문 → 상품/사용자
        List<Long> orderIds = List.of(orderA.getId(), orderB.getId());
        paymentRepository.findAll().stream()
                .filter(p -> orderIds.contains(p.getOrder().getId()))
                .forEach(paymentRepository::delete);
        orderIds.forEach(id -> orderRepository.findById(id).ifPresent(order -> {
            orderStatusHistoryRepository.deleteAll(orderStatusHistoryRepository.findByOrderOrderByChangedAtDesc(order));
            orderRepository.delete(order);
        }));
        productRepository.deleteById(product.getId());
        userRepository.deleteById(userA.getId());
        userRepository.deleteById(userB.getId());

        assertThat(orderRepository.count()).as("이 테스트가 남긴 주문이 없어야 한다").isEqualTo(orderCountBefore);
    }

    @Test
    @DisplayName("다른 사용자가 남의 결제 키로 그 주문에 요청하면 결제를 돌려받지 못하고 접근 거부된다")
    void otherUserReplayingKeyOnForeignOrder_isDenied() {
        assertThatThrownBy(() -> paymentService.approve(orderA.getId(), keyA, userB.getUsername()))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("같은 키를 다른 주문에 쓰면 거부되고, 그 주문은 결제되지 않는다")
    void sameKeyOnDifferentOrder_isRejected_andOrderStaysUnpaid() {
        assertThatThrownBy(() -> paymentService.approve(orderB.getId(), keyA, userB.getUsername()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("다른 주문에 이미 사용된 멱등성 키입니다");

        assertThat(paymentRepository.findAllByOrder(orderRepository.findById(orderB.getId()).orElseThrow())).isEmpty();
        assertThat(orderRepository.findById(orderB.getId()).orElseThrow().getStatus()).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    @DisplayName("같은 사용자가 같은 주문에 같은 키로 재시도하면 기존 결제를 그대로 받고 완료 이력이 늘지 않는다")
    void sameUserSameOrderSameKey_replaysExistingPayment() {
        Payment replayed = paymentService.approve(orderA.getId(), keyA, userA.getUsername());

        assertThat(replayed.getId()).isEqualTo(paymentOfA.getId());
        Order reloaded = orderRepository.findById(orderA.getId()).orElseThrow();
        assertThat(orderStatusHistoryRepository.findByOrderOrderByChangedAtDesc(reloaded).stream()
                .filter(h -> h.getToStatus() == OrderStatus.COMPLETED).count()).isEqualTo(1);
    }

    private User saveUser(String prefix) {
        return userRepository.saveAndFlush(User.builder()
                .username(prefix + UUID.randomUUID())
                .password("encoded")
                .email(prefix + UUID.randomUUID() + "@example.com")
                .role(User.Role.USER)
                .build());
    }

    private Order savePendingOrder(User user) {
        return orderRepository.saveAndFlush(Order.builder()
                .user(user)
                .product(product)
                .productName(product.getName())
                .quantity(1)
                .price(product.getPrice())
                .status(OrderStatus.PENDING)
                .build());
    }
}
