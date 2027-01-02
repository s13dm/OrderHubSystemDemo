package demo.order_hub_system.payment.service;

import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.order.repository.OrderRepository;
import demo.order_hub_system.order.repository.OrderStatusHistoryRepository;
import demo.order_hub_system.payment.entity.PaymentStatus;
import demo.order_hub_system.payment.repository.PaymentRepository;
import demo.order_hub_system.product.entity.Product;
import demo.order_hub_system.product.repository.ProductRepository;
import demo.order_hub_system.user.entity.User;
import demo.order_hub_system.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * payment-concurrency-hardening-20261226: 결제 동시성 테스트 공통 픽스처.
 * 여러 스레드가 커밋된 데이터를 봐야 하므로 트랜잭션을 걸지 않고, 만든 데이터는 테스트 끝에 직접 지운다.
 */
public abstract class PaymentFixture {

    @Autowired
    protected UserRepository userRepository;
    @Autowired
    protected ProductRepository productRepository;
    @Autowired
    protected OrderRepository orderRepository;
    @Autowired
    protected OrderStatusHistoryRepository orderStatusHistoryRepository;
    @Autowired
    protected PaymentRepository paymentRepository;

    private long orderCountBefore;
    protected final List<Long> orderIds = new ArrayList<>();
    protected Long userId;
    protected Long productId;
    protected Long orderId;
    protected String username;

    @BeforeEach
    void createFixture() {
        orderCountBefore = orderRepository.count();
        User user = userRepository.saveAndFlush(User.builder()
                .username("pay-" + UUID.randomUUID())
                .password("encoded")
                .email(UUID.randomUUID() + "@example.com")
                .role(User.Role.USER)
                .build());
        userId = user.getId();
        username = user.getUsername();
        Product product = productRepository.saveAndFlush(Product.builder()
                .name("결제 동시성 상품-" + UUID.randomUUID())
                .price(new BigDecimal("1000"))
                .stockQuantity(10)
                .build());
        productId = product.getId();
        orderId = newOrder();
    }

    protected Long newOrder() {
        Product product = productRepository.findById(productId).orElseThrow();
        Long id = orderRepository.saveAndFlush(Order.builder()
                .user(userRepository.findById(userId).orElseThrow())
                .product(product)
                .productName(product.getName())
                .quantity(2)
                .price(product.getPrice())
                .status(OrderStatus.PENDING)
                .build()).getId();
        orderIds.add(id);
        return id;
    }

    @AfterEach
    void deleteFixture() {
        for (Long id : orderIds) {
            Order order = orderRepository.findById(id).orElseThrow();
            paymentRepository.deleteAll(paymentRepository.findAllByOrder(order));
            orderStatusHistoryRepository.deleteAll(orderStatusHistoryRepository.findByOrderOrderByChangedAtDesc(order));
            orderRepository.delete(order);
        }
        productRepository.deleteById(productId);
        userRepository.deleteById(userId);
        assertThat(orderRepository.count()).as("이 테스트가 남긴 주문이 없어야 한다").isEqualTo(orderCountBefore);
    }

    protected OrderStatus status(Long id) {
        return orderRepository.findById(id).orElseThrow().getStatus();
    }

    protected boolean hasPayment(Long id) {
        return paymentRepository.findByOrderAndStatusNot(
                orderRepository.findById(id).orElseThrow(), PaymentStatus.FAILED).isPresent();
    }

    protected int stock() {
        return productRepository.findById(productId).orElseThrow().getStockQuantity();
    }
}
