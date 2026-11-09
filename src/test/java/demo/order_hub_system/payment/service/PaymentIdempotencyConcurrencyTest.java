package demo.order_hub_system.payment.service;

import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.order.entity.OrderStatusHistory;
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

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * "같은 idempotencyKey로 결제 승인 요청이 동시에 두 번 들어와도 결제는 한 번만 처리되는가"를
 * 실제 스레드 2개로 검증하는 테스트 (ProductPessimisticLockTest와 동일한 스타일)
 *
 * 왜 진짜 스레드가 필요한가:
 *   PaymentService.approve()는 "조회해서 없으면 생성"하는데, 이 조회(SELECT)와 저장(INSERT)
 *   사이의 틈에 두 번째 스레드가 끼어들면 둘 다 "아직 없음"을 보고 둘 다 저장을 시도할 수 있다
 *   (TOCTOU 레이스 컨디션). 이 틈은 한 스레드 안에서 순서대로 호출하면 절대 재현되지 않으므로,
 *   CountDownLatch로 두 스레드가 같은 시점에 approve()에 진입하도록 맞춘다.
 *
 * 이 테스트가 통과하려면(Green):
 *   - PaymentWriter.insertAndCompleteOrder()가 REQUIRES_NEW로 분리되어 있어야 하고
 *   - Payment.idempotencyKey에 DB unique 제약이 걸려 있어야 하고
 *   - PaymentService.approve()가 그 제약 위반(DataIntegrityViolationException)을 잡아
 *     기존 결과로 멱등하게 되돌려줘야 한다.
 *   이 중 하나라도 빠지면(예: REQUIRES_NEW 대신 같은 트랜잭션에서 INSERT) Payment가 2건
 *   생성되거나 예외가 테스트 밖으로 전파되어 이 테스트가 실패한다.
 * (참고: study/study_payment-approval-idempotency.md)
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class PaymentIdempotencyConcurrencyTest {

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

    // fix-flaky-dashboard-test-20261108: 이 테스트는 @Transactional이 아니라 데이터가 실제로 커밋된다.
    //   같은 H2를 쓰는 다른 테스트(DashboardApiControllerTest의 "전체 주문 수" 검증)에 주문이 남아 실행 순서에 따라
    //   간헐 실패했으므로, 만든 데이터를 직접 지운다.
    private long orderCountBefore;
    private Long userId;
    private Long productId;
    private Long orderId;
    private String idempotencyKey;

    @BeforeEach
    void rememberOrderCount() {
        orderCountBefore = orderRepository.count();
    }

    @AfterEach
    void cleanUp() {
        // 외래키 순서: 결제 → 상태 이력 → 주문 → 상품/사용자
        if (idempotencyKey != null) {
            String key = idempotencyKey;
            paymentRepository.findAll().stream()
                    .filter(p -> key.equals(p.getIdempotencyKey()))
                    .forEach(paymentRepository::delete);
        }
        if (orderId != null) {
            orderRepository.findById(orderId).ifPresent(order -> {
                orderStatusHistoryRepository.deleteAll(orderStatusHistoryRepository.findByOrderOrderByChangedAtDesc(order));
                orderRepository.delete(order);
            });
        }
        if (productId != null) productRepository.deleteById(productId);
        if (userId != null) userRepository.deleteById(userId);

        // 정리가 빠지면 여기서 바로 드러나게 한다 (다른 테스트가 아니라 원인 테스트에서 실패)
        assertThat(orderRepository.count()).as("이 테스트가 남긴 주문이 없어야 한다").isEqualTo(orderCountBefore);
    }

    @Test
    @DisplayName("같은 idempotencyKey로 동시에 두 번 결제 승인을 호출해도 Payment는 1건만 생성되고 주문은 한 번만 완료 처리된다")
    void sameIdempotencyKey_concurrentRequests_createsOnlyOnePayment() throws Exception {
        // given: 결제 대상 주문 하나
        User user = userRepository.saveAndFlush(User.builder()
                .username("payer-" + UUID.randomUUID())
                .password("encoded")
                .email("payer-" + UUID.randomUUID() + "@example.com")
                .role(User.Role.USER)
                .build());
        userId = user.getId();
        Product product = productRepository.saveAndFlush(Product.builder()
                .name("결제 동시성 테스트 상품-" + UUID.randomUUID())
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

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch readyLatch = new CountDownLatch(2); // 두 스레드가 준비될 때까지
        CountDownLatch startLatch = new CountDownLatch(1); // 동시에 출발시키는 신호
        try {
            Future<Payment> futureA = executor.submit(
                    () -> callApproveAtSameTime(order.getId(), idempotencyKey, user.getUsername(), readyLatch, startLatch));
            Future<Payment> futureB = executor.submit(
                    () -> callApproveAtSameTime(order.getId(), idempotencyKey, user.getUsername(), readyLatch, startLatch));

            readyLatch.await(5, TimeUnit.SECONDS); // 둘 다 준비될 때까지 대기
            startLatch.countDown(); // 동시에 출발

            Payment resultA = futureA.get(10, TimeUnit.SECONDS);
            Payment resultB = futureB.get(10, TimeUnit.SECONDS);

            // then: 두 호출 모두 "같은" Payment를 가리켜야 함 (한쪽이 멱등하게 기존 결과를 돌려받음)
            assertThat(resultA.getId()).isEqualTo(resultB.getId());

            // DB에는 이 idempotencyKey로 Payment가 정확히 1건만 존재
            List<Payment> savedPayments = paymentRepository.findAll().stream()
                    .filter(p -> p.getIdempotencyKey().equals(idempotencyKey))
                    .toList();
            assertThat(savedPayments).hasSize(1);

            // 주문은 COMPLETED로 정확히 한 번만 전이됨 (중복 완료 처리로 이력이 2건 쌓이지 않음)
            Order reloaded = orderRepository.findById(order.getId()).orElseThrow();
            assertThat(reloaded.getStatus()).isEqualTo(OrderStatus.COMPLETED);

            long completedTransitions = orderStatusHistoryRepository.findByOrderOrderByChangedAtDesc(reloaded)
                    .stream()
                    .filter(h -> h.getToStatus() == OrderStatus.COMPLETED)
                    .count();
            assertThat(completedTransitions).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    /**
     * 두 스레드가 거의 같은 시점에 approve()에 진입하도록 맞춰주는 헬퍼
     *
     * readyLatch.countDown()으로 "나 준비됐다"고 알리고, startLatch.await()로 상대방도
     * 준비될 때까지 기다렸다가 동시에 approve()를 호출한다.
     */
    private Payment callApproveAtSameTime(Long orderId, String idempotencyKey, String username,
                                           CountDownLatch readyLatch, CountDownLatch startLatch) throws InterruptedException {
        readyLatch.countDown();
        startLatch.await(5, TimeUnit.SECONDS);
        return paymentService.approve(orderId, idempotencyKey, username);
    }
}
