package demo.order_hub_system.order.repository;

import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.order.entity.OrderStatusHistory;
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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * order/detail.html의 상태 변경 이력 타임라인에서 발생하는 N+1 문제를 증명하고,
 * @EntityGraph / JOIN FETCH로 해결됐음을 검증하는 테스트
 *
 * 문제 상황:
 *   detail.html이 statusHistory를 th:each로 돌면서 매번 h.changedBy.username을 찍는데,
 *   OrderStatusHistory.changedBy가 @ManyToOne(fetch = LAZY)라서
 *   "이력 목록 조회(1번)" + "이력에 등장하는 서로 다른 사용자 수만큼(N번)"의 추가 쿼리가 나감
 *
 * 증명 방법:
 *   Hibernate의 Statistics API로 실제 실행된 쿼리(prepared statement) 개수를 코드로 셈
 *   (콘솔 SQL 로그를 눈으로 세는 대신, 어서션으로 자동 검증)
 *
 * TDD로 작성한 순서 (Red -> Green):
 *   1. RED   : 이 테스트를 findByOrderOrderByChangedAtDesc()에 @EntityGraph가 없는 상태로 먼저 작성
 *              -> 서로 다른 사용자 2명이 이력을 남긴 경우, 쿼리가 1 + 2 = 3번 나가서
 *                 "추가 쿼리 없이 1번에 끝나야 한다"는 기대(assertThat(...).isEqualTo(1))가 실패
 *   2. GREEN : OrderStatusHistoryRepository.findByOrderOrderByChangedAtDesc()에
 *              @EntityGraph(attributePaths = "changedBy")를 추가 -> 쿼리 1번으로 줄어들어 통과
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Transactional
class OrderStatusHistoryNPlusOneTest {

    @PersistenceContext
    private EntityManager em;

    @Autowired
    private OrderStatusHistoryRepository historyRepository;
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private ProductRepository productRepository;

    private Statistics statistics;
    private Order order;

    @BeforeEach
    void setUp() {
        // Hibernate 통계 초기화 - 매 테스트마다 쿼리 카운터를 0부터 다시 셈
        SessionFactory sessionFactory = em.getEntityManagerFactory().unwrap(SessionFactory.class);
        statistics = sessionFactory.getStatistics();
        statistics.setStatisticsEnabled(true);

        // given: 서로 다른 사용자 2명(고객, 관리자)이 같은 주문에 이력을 3건 남긴 상황을 만듦
        User customer = userRepository.save(User.builder()
                .username("n1_customer").password("x").email("n1_customer@test.com")
                .role(User.Role.USER).build());
        User admin = userRepository.save(User.builder()
                .username("n1_admin").password("x").email("n1_admin@test.com")
                .role(User.Role.ADMIN).build());
        Product product = productRepository.save(Product.builder()
                .name("N+1 테스트 상품").price(new BigDecimal("1000")).stockQuantity(100).build());

        order = orderRepository.save(Order.builder()
                .user(customer).product(product).productName(product.getName())
                .quantity(1).price(new BigDecimal("1000")).status(OrderStatus.PENDING).build());

        // 이력 3건, 등장 인물은 2명(customer 1번 + admin 2번) - 등장 "인물 수"가 N+1의 N에 해당
        historyRepository.save(OrderStatusHistory.builder()
                .order(order).fromStatus(null).toStatus(OrderStatus.PENDING).changedBy(customer).build());
        historyRepository.save(OrderStatusHistory.builder()
                .order(order).fromStatus(OrderStatus.PENDING).toStatus(OrderStatus.PROCESSING).changedBy(admin).build());
        historyRepository.save(OrderStatusHistory.builder()
                .order(order).fromStatus(OrderStatus.PROCESSING).toStatus(OrderStatus.COMPLETED).changedBy(admin).build());

        em.flush();
        em.clear(); // 영속성 컨텍스트를 비워서, 이후 조회가 1차 캐시 없이 진짜 DB를 다시 타게 함
    }

    @Test
    @DisplayName("이력 목록을 조회해 changedBy.username까지 전부 읽어도 쿼리는 1번만 나가야 한다 (N+1 없음)")
    void findByOrder_withEntityGraph_doesNotCauseNPlusOne() {
        statistics.clear(); // setUp()의 데이터 세팅 쿼리는 카운트에서 제외

        // when: detail.html이 하는 것과 동일한 동작 - 목록 조회 후 각 항목의 changedBy.username에 접근
        List<OrderStatusHistory> histories = historyRepository.findByOrderOrderByChangedAtDesc(order);
        for (OrderStatusHistory h : histories) {
            h.getChangedBy().getUsername(); // LAZY 필드 강제 초기화(접근) - 화면 렌더링을 흉내냄
        }

        long queryCount = statistics.getPrepareStatementCount();

        // then: @EntityGraph 덕분에 이력 목록 + changedBy가 JOIN으로 한 번에 옴 -> 쿼리 1번
        //       (만약 @EntityGraph를 지우면 1(목록) + 2(customer, admin 각각) = 3이 나와서 이 assert가 실패함)
        assertThat(histories).hasSize(3);
        assertThat(queryCount).isEqualTo(1);
    }

    @Test
    @DisplayName("JOIN FETCH로 직접 작성한 JPQL 버전도 동일하게 쿼리 1번으로 끝난다 (@EntityGraph와 결과 비교)")
    void findByOrderWithChangedBy_joinFetch_doesNotCauseNPlusOne() {
        statistics.clear();

        List<OrderStatusHistory> histories =
                historyRepository.findByOrderWithChangedByOrderByChangedAtDesc(order);
        for (OrderStatusHistory h : histories) {
            h.getChangedBy().getUsername();
        }

        long queryCount = statistics.getPrepareStatementCount();

        assertThat(histories).hasSize(3);
        assertThat(queryCount).isEqualTo(1);
    }
}
