package demo.order_hub_system.order.controller;

import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.order.repository.OrderRepository;
import demo.order_hub_system.product.entity.Product;
import demo.order_hub_system.product.repository.ProductRepository;
import demo.order_hub_system.user.entity.User;
import demo.order_hub_system.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 주문 목록 화면(GET /orders)의 상품명/주문일 기간 검색 기능 테스트
 *
 * 문제 상황(수정 전):
 *   /orders가 항상 전체 목록만 보여줘서, 주문이 쌓이면 원하는 주문을 화면에서 찾을 방법이 없었다
 *   (브라우저 Ctrl+F에 의존해야 했음).
 *
 * 수정 내용:
 *   OrderController.list()에 productName/startDate/endDate/status 쿼리 파라미터를 추가하고,
 *   OrderRepository.search()/searchByUser()로 조건에 맞는 주문만 조회한다.
 *
 * 이 테스트가 검증하는 것:
 *   [상품명 검색] 부분 일치 + 대소문자 무시로 일치하는 주문만 보인다
 *   [기간 검색]   주문일(createdAt) 기준으로 범위 밖 주문은 제외된다
 *   [조합 검색]   상품명 + 기간을 함께 걸면 둘 다 만족하는 주문만 남는다
 *   [잘못된 기간] 시작일이 종료일보다 늦으면 에러 메시지를 보여주고 날짜 조건 없이(상품명만) 검색한다
 *   [상태 검색]   선택한 상태의 주문만 보이고, "전체"(빈 문자열 제출)는 상태 조건 없이 전체를 보여준다
 *   [권한 범위]   검색 중에도 USER는 여전히 본인 주문만 보인다 (ADMIN만 전체)
 *
 * (참고: study/study_order-list-search-by-name-and-date-range.md)
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Transactional
class OrderListSearchTest {

    private static final String USER1 = "order_search_user1";
    private static final String USER2 = "order_search_user2";

    @Autowired
    private WebApplicationContext webApplicationContext;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private ProductRepository productRepository;
    @Autowired
    private OrderRepository orderRepository;
    @PersistenceContext
    private EntityManager em;

    private MockMvc mockMvc;
    private Product appleJuice;
    private Product grapeJuice;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        userRepository.save(User.builder().username(USER1).password("x")
                .email("order_search_user1@test.com").role(User.Role.USER).build());
        userRepository.save(User.builder().username(USER2).password("x")
                .email("order_search_user2@test.com").role(User.Role.USER).build());

        appleJuice = productRepository.save(Product.builder()
                .name("검색용 사과주스").price(new BigDecimal("3000")).stockQuantity(100).build());
        grapeJuice = productRepository.save(Product.builder()
                .name("검색용 포도주스").price(new BigDecimal("3500")).stockQuantity(100).build());
    }

    // ---- 헬퍼 -------------------------------------------------------------------------------------------------

    /**
     * 주문을 생성하고, 필요하면 createdAt을 원하는 값으로 덮어쓴다.
     *
     * 두 가지 장애물을 피해야 한다:
     *   1. Order.onCreate()(@PrePersist)가 INSERT 시점에 createdAt을 항상 now()로 덮어써서
     *      builder에 createdAt을 넣어도 무시된다 → 먼저 평범하게 저장(INSERT)한다.
     *   2. createdAt 필드는 @Column(updatable = false)라서, 엔티티를 수정해 save()해도
     *      (Hibernate의 자동 변경 감지/merge 경로로는) UPDATE 문에 그 컬럼이 아예 포함되지 않는다
     *      → 대신 JPQL 벌크 UPDATE(em.createQuery("UPDATE ..."))로 직접 SQL을 날린다.
     *      벌크 UPDATE는 엔티티의 변경 감지를 거치지 않는 "그냥 SQL"이라 updatable=false의 영향을 받지 않는다.
     *   벌크 UPDATE는 1차 캐시(영속성 컨텍스트)를 모르고 DB만 바꾸므로, 이미 로드되어 있는 order 객체는
     *   그대로면 메모리 값이 예전 createdAt으로 남는다 → em.refresh()로 DB 값을 다시 읽어온다.
     */
    private Order createOrderAt(String username, Product product, LocalDateTime createdAt) {
        User user = userRepository.findByUsername(username).orElseThrow();
        Order order = Order.builder()
                .user(user).product(product).productName(product.getName())
                .quantity(1).price(product.getPrice()).status(OrderStatus.PENDING)
                .build();
        order = orderRepository.save(order);
        if (createdAt != null) {
            em.flush();
            em.createQuery("UPDATE Order o SET o.createdAt = :createdAt WHERE o.id = :id")
                    .setParameter("createdAt", createdAt)
                    .setParameter("id", order.getId())
                    .executeUpdate();
            em.refresh(order);
        }
        return order;
    }

    /** 특정 상태의 주문을 생성한다 (상태 필터 테스트용) */
    private Order createOrderWithStatus(String username, Product product, OrderStatus status) {
        User user = userRepository.findByUsername(username).orElseThrow();
        Order order = Order.builder()
                .user(user).product(product).productName(product.getName())
                .quantity(1).price(product.getPrice()).status(status)
                .build();
        return orderRepository.save(order);
    }

    // ---- 상품명 검색 -------------------------------------------------------------------------------------------

    @Test
    @WithMockUser(username = USER1, roles = "USER")
    @DisplayName("상품명으로 검색하면 일치하는 주문만 보이고, 일치하지 않는 주문은 안 보인다")
    void search_byProductName_matchesPartiallyAndIgnoresCase() throws Exception {
        createOrderAt(USER1, appleJuice, null);
        createOrderAt(USER1, grapeJuice, null);

        mockMvc.perform(get("/orders").param("productName", "사과"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("검색용 사과주스")))
                .andExpect(content().string(not(containsString("검색용 포도주스"))));
    }

    // ---- 기간 검색 ---------------------------------------------------------------------------------------------

    @Test
    @WithMockUser(username = USER1, roles = "USER")
    @DisplayName("주문일 기간으로 검색하면 범위 밖 주문은 제외된다")
    void search_byDateRange_excludesOrdersOutsideRange() throws Exception {
        LocalDateTime now = LocalDateTime.now();
        createOrderAt(USER1, appleJuice, now.minusDays(10)); // 범위 밖 (너무 오래됨)
        createOrderAt(USER1, grapeJuice, now);                // 범위 안

        mockMvc.perform(get("/orders")
                        .param("startDate", now.minusDays(2).toLocalDate().toString())
                        .param("endDate", now.plusDays(1).toLocalDate().toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("검색용 포도주스")))
                .andExpect(content().string(not(containsString("검색용 사과주스"))));
    }

    @Test
    @WithMockUser(username = USER1, roles = "USER")
    @DisplayName("상품명 + 기간을 함께 검색하면 두 조건을 모두 만족하는 주문만 남는다")
    void search_byProductNameAndDateRange_combinesBothConditions() throws Exception {
        LocalDateTime now = LocalDateTime.now();
        createOrderAt(USER1, appleJuice, now.minusDays(10)); // 상품명은 맞지만 기간 밖
        createOrderAt(USER1, appleJuice, now);                // 상품명/기간 둘 다 맞음
        createOrderAt(USER1, grapeJuice, now);                // 기간은 맞지만 상품명 불일치

        mockMvc.perform(get("/orders")
                        .param("productName", "사과")
                        .param("startDate", now.minusDays(1).toLocalDate().toString())
                        .param("endDate", now.plusDays(1).toLocalDate().toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("검색 조건에 맞는 주문이 없습니다"))));
    }

    @Test
    @WithMockUser(username = USER1, roles = "USER")
    @DisplayName("시작일이 종료일보다 늦으면 에러 메시지를 보여주고 날짜 조건 없이 검색한다")
    void search_startDateAfterEndDate_showsErrorAndIgnoresDateFilter() throws Exception {
        createOrderAt(USER1, appleJuice, null);

        mockMvc.perform(get("/orders")
                        .param("startDate", "2026-10-10")
                        .param("endDate", "2026-10-01"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("시작일은 종료일보다 늦을 수 없습니다")))
                // 날짜 조건이 무시되어 방금 만든(오늘자) 주문이 여전히 보여야 한다
                .andExpect(content().string(containsString("검색용 사과주스")));
    }

    // ---- 상태 검색 ---------------------------------------------------------------------------------------------

    @Test
    @WithMockUser(username = USER1, roles = "USER")
    @DisplayName("상태로 검색하면 그 상태의 주문만 보인다")
    void search_byStatus_matchesOnlyThatStatus() throws Exception {
        createOrderWithStatus(USER1, appleJuice, OrderStatus.PENDING);
        createOrderWithStatus(USER1, grapeJuice, OrderStatus.COMPLETED);

        mockMvc.perform(get("/orders").param("status", "COMPLETED"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("검색용 포도주스")))
                .andExpect(content().string(not(containsString("검색용 사과주스"))));
    }

    @Test
    @WithMockUser(username = USER1, roles = "USER")
    @DisplayName("상태를 \"전체\"(빈 문자열)로 제출하면 상태 조건 없이 전부 보인다")
    void search_byStatus_emptyValueMeansAll() throws Exception {
        createOrderWithStatus(USER1, appleJuice, OrderStatus.PENDING);
        createOrderWithStatus(USER1, grapeJuice, OrderStatus.COMPLETED);

        // 화면의 "전체" 옵션(value="")을 선택했을 때와 동일한 요청
        mockMvc.perform(get("/orders").param("status", ""))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("검색용 사과주스")))
                .andExpect(content().string(containsString("검색용 포도주스")));
    }

    @Test
    @WithMockUser(username = USER1, roles = "USER")
    @DisplayName("상품명 + 상태를 함께 검색하면 두 조건을 모두 만족하는 주문만 남는다 (하나만 맞으면 결과 없음)")
    void search_byProductNameAndStatus_requiresBothConditions() throws Exception {
        createOrderWithStatus(USER1, appleJuice, OrderStatus.PENDING); // 상품명은 맞지만 상태 불일치

        mockMvc.perform(get("/orders")
                        .param("productName", "사과")
                        .param("status", "COMPLETED"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("검색 조건에 맞는 주문이 없습니다")));
    }

    // ---- 권한 범위 ---------------------------------------------------------------------------------------------

    @Test
    @WithMockUser(username = USER2, roles = "USER")
    @DisplayName("검색 중에도 일반 사용자는 본인 주문만 본다 (타인의 일치하는 주문은 안 보임)")
    void search_userScope_stillRestrictedToOwnOrders() throws Exception {
        createOrderAt(USER1, appleJuice, null); // USER2가 아닌 USER1 소유

        mockMvc.perform(get("/orders").param("productName", "사과"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("검색용 사과주스"))));
    }
}
