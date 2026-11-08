package demo.order_hub_system.user.controller;

import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.order.repository.OrderRepository;
import demo.order_hub_system.product.entity.Product;
import demo.order_hub_system.product.repository.ProductRepository;
import demo.order_hub_system.user.entity.User;
import demo.order_hub_system.user.repository.UserRepository;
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

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 대시보드 REST API(GET /api/dashboard)에 대한 테스트
 *
 * 문제 상황(수정 전):
 *   주문 통계가 Thymeleaf 화면(DashboardController)으로만 제공되어 JSON 클라이언트가 쓸 수 없었다.
 *
 * 수정 내용:
 *   GET /api/dashboard 추가. 통계 계산은 기존 OrderService.getStats()를 그대로 재사용하고
 *   (화면과 API가 같은 규칙을 공유 - 관리자 전용 기능이 아니라 "보여주는 범위"만 role에 따라 달라짐),
 *   username/role/stats를 DashboardResponse로 묶어 반환한다.
 *
 * 이 테스트가 검증하는 것 (실제 엔드포인트 + 실제 Security 체인 + 실제 DB(H2) 기준):
 *   ADMIN은 전체 주문 통계, USER는 본인 주문 통계만 받는다. 응답의 username/role이 올바르다.
 *   관리자 전용 기능이 아니므로 403 케이스는 없다(로그인만 하면 누구나 자신의 통계를 본다) — 비로그인만 401.
 *
 * (참고: study/study_20260927_6.md "대시보드 API")
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Transactional
class DashboardApiControllerTest {

    private static final String ADMIN = "dash_api_admin";
    private static final String USER1 = "dash_api_user1";
    private static final String USER2 = "dash_api_user2";

    @Autowired
    private WebApplicationContext webApplicationContext;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private ProductRepository productRepository;
    @Autowired
    private OrderRepository orderRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        userRepository.save(User.builder().username(ADMIN).password("x")
                .email("dash_api_admin@test.com").role(User.Role.ADMIN).build());
        userRepository.save(User.builder().username(USER1).password("x")
                .email("dash_api_user1@test.com").role(User.Role.USER).build());
        userRepository.save(User.builder().username(USER2).password("x")
                .email("dash_api_user2@test.com").role(User.Role.USER).build());

        Product product = productRepository.save(Product.builder()
                .name("api 대시보드 테스트 상품").price(new BigDecimal("1000")).stockQuantity(100).build());

        // USER1: PENDING 2건, USER2: PENDING 1건 → USER1 통계는 2, ADMIN 통계는 3
        saveOrder(USER1, product, OrderStatus.PENDING);
        saveOrder(USER1, product, OrderStatus.PENDING);
        saveOrder(USER2, product, OrderStatus.PENDING);
    }

    private void saveOrder(String username, Product product, OrderStatus status) {
        User user = userRepository.findByUsername(username).orElseThrow();
        orderRepository.save(Order.builder()
                .user(user).product(product).productName(product.getName())
                .quantity(1).price(product.getPrice()).status(status).build());
    }

    @Test
    @WithMockUser(username = USER1, roles = "USER")
    @DisplayName("일반 사용자는 본인 주문 통계만 받는다")
    void dashboard_user_seesOwnStatsOnly() throws Exception {
        mockMvc.perform(get("/api/dashboard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(USER1))
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.stats.total").value(2))
                .andExpect(jsonPath("$.stats.pending").value(2));
    }

    @Test
    @WithMockUser(username = ADMIN, roles = "ADMIN")
    @DisplayName("관리자는 전체 사용자의 주문 통계를 받는다")
    void dashboard_admin_seesAllStats() throws Exception {
        mockMvc.perform(get("/api/dashboard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(ADMIN))
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andExpect(jsonPath("$.stats.total").value(3))
                .andExpect(jsonPath("$.stats.pending").value(3));
    }

    @Test
    @DisplayName("비로그인 조회 → 401 UNAUTHENTICATED")
    void dashboard_unauthenticated() throws Exception {
        mockMvc.perform(get("/api/dashboard"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }
}
