package demo.order_hub_system.order.repository;

import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.product.entity.Product;
import demo.order_hub_system.product.repository.ProductRepository;
import demo.order_hub_system.user.entity.User;
import demo.order_hub_system.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 주문 목록 API(GET /api/orders)가 쓰는 findAllByOrderByCreatedAtDesc()의 N+1 문제에 대한 회귀 테스트
 *
 * 문제 상황(수정 전, 만약 @EntityGraph 없이 구현했다면):
 *   OrderResponse.from(order)는 order.getUser().getUsername()에 접근한다. user는 LAZY 연관관계라
 *   Order 목록을 조회한 뒤 각 주문마다 User를 조회하는 쿼리가 추가로 나간다 → 주문이 N건이면 총 1(목록) + N(사용자) 쿼리.
 *   product는 다르다: order.getProduct().getId()만 쓰는데, FK로 채워진 프록시의 식별자는 초기화 없이도
 *   알 수 있어 추가 쿼리가 나가지 않는다(같은 이유로 이 테스트는 user만 검증한다).
 *
 * 수정 내용:
 *   OrderRepository.findAllByOrderByCreatedAtDesc()에 @EntityGraph(attributePaths = "user")를 붙여
 *   주문과 사용자를 한 번의 쿼리(JOIN)로 가져온다.
 *
 * 이 테스트가 검증하는 것:
 *   서로 다른 사용자 3명이 주문을 하나씩 낸 상황에서, 목록 조회 쿼리 수가 사용자 수와 무관하게 일정한지
 *   (기존 OrderStatusHistoryNPlusOneTest와 같은 방식 - Hibernate Statistics로 쿼리 수를 코드로 센다)
 *
 * (참고: study/study_20260927_5.md "N+1 주의", study/study_1.md §16, study/study_2.md N+1 전략 비교)
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Transactional
class OrderListNPlusOneTest {

    @PersistenceContext
    private EntityManager em;

    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private ProductRepository productRepository;

    private Statistics statistics;

    @BeforeEach
    void setUp() {
        SessionFactory sessionFactory = em.getEntityManagerFactory().unwrap(SessionFactory.class);
        statistics = sessionFactory.getStatistics();
        statistics.setStatisticsEnabled(true);

        // given: 서로 다른 사용자 3명이 주문을 하나씩 낸 상황 (관리자가 전체 목록을 볼 때를 재현)
        Product product = productRepository.save(Product.builder()
                .name("N+1 목록 테스트 상품").price(new BigDecimal("1000")).stockQuantity(100).build());

        for (int i = 1; i <= 3; i++) {
            User customer = userRepository.save(User.builder()
                    .username("nplus1_list_user" + i).password("x")
                    .email("nplus1_list_user" + i + "@test.com").role(User.Role.USER).build());
            orderRepository.save(Order.builder()
                    .user(customer).product(product).productName(product.getName())
                    .quantity(1).price(product.getPrice()).status(OrderStatus.PENDING).build());
        }

        em.flush();
        em.clear(); // 영속성 컨텍스트를 비워야 위에서 저장한 User가 캐시로 재사용되지 않고 실제로 다시 조회된다
        statistics.clear(); // 지금까지의 준비 과정에서 쌓인 쿼리 카운트를 리셋
    }

    @Test
    @DisplayName("서로 다른 사용자 3명의 주문을 조회해도, 사용자 조회 쿼리가 추가로 나가지 않는다 (fetch join)")
    void findAll_doesNotTriggerNPlusOneForUser() {
        // when: 목록 조회 + 응답 변환이 하는 것과 동일하게 각 주문의 username에 접근
        java.util.List<Order> orders = orderRepository.findAllByOrderByCreatedAtDesc();
        orders.forEach(order -> order.getUser().getUsername());

        long queryCount = statistics.getPrepareStatementCount();

        // then: @EntityGraph(attributePaths = "user")로 JOIN FETCH되어 쿼리 1건으로 끝난다.
        // fetch join이 없다면 1(목록) + 3(사용자 수만큼) = 4건이 나가야 정상이다 (아래 참고 확인 완료).
        assertThat(queryCount).as("총 쿼리 수").isEqualTo(1);
    }
}
