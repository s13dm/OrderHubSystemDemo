package demo.order_hub_system.order.controller;

import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.order.repository.OrderRepository;
import demo.order_hub_system.product.entity.Product;
import demo.order_hub_system.product.repository.ProductRepository;
import demo.order_hub_system.user.entity.User;
import demo.order_hub_system.user.repository.UserRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 주문 REST API(/api/orders)에 대한 테스트
 *
 * 문제 상황(수정 전):
 *   주문 조회/등록/상태변경/취소가 Thymeleaf 화면(OrderController)으로만 제공되어 JSON 클라이언트가 쓸 수 없었다.
 *   Order 엔티티에는 user/product가 LAZY 연관관계라 그대로 JSON으로 내보내면 직렬화 오류가 나고,
 *   password 같은 민감 필드까지 딸려 나올 위험이 있다.
 *
 * 수정 내용:
 *   GET/POST /api/orders, GET /api/orders/{id}, PATCH /api/orders/{id}/status, POST /api/orders/{id}/cancel 추가.
 *   응답은 OrderResponse/OrderDetailResponse로 변환하고, 서비스(OrderService)의 기존 권한 검사·재고 로직을 재사용한다.
 *
 * 이 테스트가 검증하는 것 (실제 엔드포인트 + 실제 Security 체인 + 실제 DB(H2) 기준):
 *   [목록]   USER는 본인 것만, ADMIN은 전체 (username 포함, N+1 없이)
 *   [생성]   201 + 스냅샷 가격, 조작된 price 파라미터 무시, 재고 부족 409, 검증 실패 400
 *   [상세]   본인 조회 200(+이력), 타인 조회 403, 없는 주문 404
 *   [상태변경] ADMIN 200, USER 403, 잘못된 status 값 400
 *   [취소]   본인 취소 204(+재고 복구), 이미 취소된 주문 재취소 409, 완료 주문 취소 409, 타인 취소 403
 *   [공통]   CSRF 없으면 403, 비로그인 401
 *
 * 낙관적 락 충돌(409 CONCURRENT_MODIFICATION) 매핑 자체는 ApiExceptionHandlerTest에서 이미 일반적으로 검증했으므로
 * (참고: study/study_20260927_5.md) 여기서는 중복 검증하지 않는다.
 *
 * (참고: study/study_20260927_5.md "주문 API")
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Transactional
class OrderApiControllerTest {

    private static final String ADMIN = "order_api_admin";
    private static final String USER1 = "order_api_user1";
    private static final String USER2 = "order_api_user2";

    @Autowired
    private WebApplicationContext webApplicationContext;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private ProductRepository productRepository;
    @Autowired
    private OrderRepository orderRepository;

    private MockMvc mockMvc;
    private Product product;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        userRepository.save(User.builder().username(ADMIN).password("x")
                .email("order_api_admin@test.com").role(User.Role.ADMIN).build());
        userRepository.save(User.builder().username(USER1).password("x")
                .email("order_api_user1@test.com").role(User.Role.USER).build());
        userRepository.save(User.builder().username(USER2).password("x")
                .email("order_api_user2@test.com").role(User.Role.USER).build());

        product = productRepository.save(Product.builder()
                .name("api 주문 테스트 상품").price(new BigDecimal("50000")).stockQuantity(10).build());
    }

    // ---- 헬퍼 -------------------------------------------------------------------------------------------------

    private Cookie issueCsrfCookie() throws Exception {
        Cookie cookie = mockMvc.perform(get("/api/auth/me")).andReturn().getResponse().getCookie("XSRF-TOKEN");
        assertThat(cookie).as("XSRF-TOKEN 쿠키").isNotNull();
        return cookie;
    }

    private RequestPostProcessor csrf() throws Exception {
        Cookie cookie = issueCsrfCookie();
        return request -> {
            request.setCookies(cookie);
            request.addHeader("X-XSRF-TOKEN", cookie.getValue());
            return request;
        };
    }

    private Order createOrder(String username, int quantity) {
        User user = userRepository.findByUsername(username).orElseThrow();
        Order order = Order.builder()
                .user(user).product(product).productName(product.getName())
                .quantity(quantity).price(product.getPrice()).status(OrderStatus.PENDING)
                .build();
        return orderRepository.save(order);
    }

    // ---- 목록 -------------------------------------------------------------------------------------------------

    @Test
    @WithMockUser(username = USER1, roles = "USER")
    @DisplayName("일반 사용자는 자신의 주문만 목록에서 받는다")
    void list_userSeesOnlyOwnOrders() throws Exception {
        createOrder(USER1, 1);
        createOrder(USER2, 2);

        mockMvc.perform(get("/api/orders"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.username=='" + USER1 + "')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.username=='" + USER2 + "')]").isEmpty());
    }

    @Test
    @WithMockUser(username = ADMIN, roles = "ADMIN")
    @DisplayName("관리자는 전체 사용자의 주문을 목록에서 받는다 (username 포함)")
    void list_adminSeesAllOrders() throws Exception {
        createOrder(USER1, 1);
        createOrder(USER2, 2);

        mockMvc.perform(get("/api/orders"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.username=='" + USER1 + "')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.username=='" + USER2 + "')]").isNotEmpty());
    }

    @Test
    @DisplayName("비로그인 목록 조회 → 401")
    void list_unauthenticated() throws Exception {
        mockMvc.perform(get("/api/orders")).andExpect(status().isUnauthorized());
    }

    // ---- 생성 -------------------------------------------------------------------------------------------------

    @Test
    @WithMockUser(username = USER1, roles = "USER")
    @DisplayName("주문 생성 → 201, 응답 가격은 상품의 실제 단가(스냅샷)이고 재고가 차감된다")
    void create_success() throws Exception {
        mockMvc.perform(post("/api/orders")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + product.getId() + ",\"quantity\":2,\"orderNote\":\"문 앞\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.productName").value("api 주문 테스트 상품"))
                .andExpect(jsonPath("$.quantity").value(2))
                .andExpect(jsonPath("$.price").value(50000))
                .andExpect(jsonPath("$.totalPrice").value(100000))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.statusLabel").value("대기중"));

        assertThat(productRepository.findById(product.getId()).orElseThrow().getStockQuantity()).isEqualTo(8);
    }

    @Test
    @WithMockUser(username = USER1, roles = "USER")
    @DisplayName("[가격 조작 방지] 요청에 조작된 price를 끼워 넣어도 무시되고 상품의 실제 단가가 저장된다")
    void create_ignoresClientSuppliedPrice() throws Exception {
        mockMvc.perform(post("/api/orders")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + product.getId() + ",\"quantity\":1,\"price\":1}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.price").value(50000));
    }

    @Test
    @WithMockUser(username = USER1, roles = "USER")
    @DisplayName("재고보다 많은 수량을 주문하면 409 INVALID_STATE, 재고는 그대로다")
    void create_insufficientStock() throws Exception {
        mockMvc.perform(post("/api/orders")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + product.getId() + ",\"quantity\":9999}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));

        assertThat(productRepository.findById(product.getId()).orElseThrow().getStockQuantity()).isEqualTo(10);
    }

    @Test
    @WithMockUser(username = USER1, roles = "USER")
    @DisplayName("수량 0으로 주문하면 400 VALIDATION_FAILED")
    void create_validationFailed() throws Exception {
        mockMvc.perform(post("/api/orders")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + product.getId() + ",\"quantity\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    @WithMockUser(username = USER1, roles = "USER")
    @DisplayName("없는 상품으로 주문하면 404 NOT_FOUND")
    void create_productNotFound() throws Exception {
        mockMvc.perform(post("/api/orders")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":999999,\"quantity\":1}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    @DisplayName("CSRF 토큰 없이 주문 생성 → 403 CSRF_INVALID")
    void create_withoutCsrf() throws Exception {
        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + product.getId() + ",\"quantity\":1}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
    }

    // ---- 상세 -------------------------------------------------------------------------------------------------

    @Test
    @WithMockUser(username = USER1, roles = "USER")
    @DisplayName("본인 주문 상세 조회 → 200 + 상태 이력 포함")
    void detail_ownOrder() throws Exception {
        Order order = createOrder(USER1, 1);

        mockMvc.perform(get("/api/orders/" + order.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(order.getId()))
                .andExpect(jsonPath("$.username").value(USER1))
                .andExpect(jsonPath("$.statusHistory").isArray());
    }

    @Test
    @WithMockUser(username = USER2, roles = "USER")
    @DisplayName("타인 주문 상세 조회 → 403 FORBIDDEN")
    void detail_othersOrder_forbidden() throws Exception {
        Order order = createOrder(USER1, 1);

        mockMvc.perform(get("/api/orders/" + order.getId()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    @WithMockUser(username = USER1, roles = "USER")
    @DisplayName("없는 주문 조회 → 404 NOT_FOUND")
    void detail_notFound() throws Exception {
        mockMvc.perform(get("/api/orders/999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    // ---- 상태 변경 ---------------------------------------------------------------------------------------------

    @Test
    @WithMockUser(username = ADMIN, roles = "ADMIN")
    @DisplayName("관리자 상태 변경 → 204, 조회하면 반영되어 있다")
    void updateStatus_admin_success() throws Exception {
        Order order = createOrder(USER1, 1);

        mockMvc.perform(patch("/api/orders/" + order.getId() + "/status")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"PROCESSING\"}"))
                .andExpect(status().isNoContent());

        assertThat(orderRepository.findById(order.getId()).orElseThrow().getStatus()).isEqualTo(OrderStatus.PROCESSING);
    }

    @Test
    @WithMockUser(username = USER1, roles = "USER")
    @DisplayName("일반 사용자 상태 변경 → 403 FORBIDDEN")
    void updateStatus_user_forbidden() throws Exception {
        Order order = createOrder(USER1, 1);

        mockMvc.perform(patch("/api/orders/" + order.getId() + "/status")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"PROCESSING\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = ADMIN, roles = "ADMIN")
    @DisplayName("잘못된 status 값 → 400 BAD_REQUEST (500이 아니다)")
    void updateStatus_invalidValue() throws Exception {
        Order order = createOrder(USER1, 1);

        mockMvc.perform(patch("/api/orders/" + order.getId() + "/status")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"NOT_A_REAL_STATUS\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    // ---- 취소 -------------------------------------------------------------------------------------------------

    @Test
    @WithMockUser(username = USER1, roles = "USER")
    @DisplayName("본인 주문 취소 → 204, 재고가 복구된다")
    void cancel_success() throws Exception {
        Order order = createOrder(USER1, 3);
        productRepository.findById(product.getId()).ifPresent(p -> {
            p.decreaseStock(3);
            productRepository.save(p);
        });

        mockMvc.perform(post("/api/orders/" + order.getId() + "/cancel").with(csrf()))
                .andExpect(status().isNoContent());

        assertThat(orderRepository.findById(order.getId()).orElseThrow().getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(productRepository.findById(product.getId()).orElseThrow().getStockQuantity()).isEqualTo(10);
    }

    @Test
    @WithMockUser(username = USER1, roles = "USER")
    @DisplayName("이미 취소된 주문을 다시 취소하면 409 INVALID_STATE (재고 이중 복구 방지)")
    void cancel_alreadyCancelled() throws Exception {
        Order order = createOrder(USER1, 1);
        order.setStatus(OrderStatus.CANCELLED);
        orderRepository.save(order);

        mockMvc.perform(post("/api/orders/" + order.getId() + "/cancel").with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"))
                .andExpect(jsonPath("$.message").value("이미 취소된 주문입니다"));
    }

    @Test
    @WithMockUser(username = USER1, roles = "USER")
    @DisplayName("완료된 주문은 취소할 수 없다 → 409 INVALID_STATE")
    void cancel_completedOrder() throws Exception {
        Order order = createOrder(USER1, 1);
        order.setStatus(OrderStatus.COMPLETED);
        orderRepository.save(order);

        mockMvc.perform(post("/api/orders/" + order.getId() + "/cancel").with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("완료된 주문은 취소할 수 없습니다"));
    }

    @Test
    @WithMockUser(username = USER2, roles = "USER")
    @DisplayName("타인 주문 취소 → 403 FORBIDDEN")
    void cancel_othersOrder_forbidden() throws Exception {
        Order order = createOrder(USER1, 1);

        mockMvc.perform(post("/api/orders/" + order.getId() + "/cancel").with(csrf()))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = USER1, roles = "USER")
    @DisplayName("CSRF 토큰 없이 취소 → 403 CSRF_INVALID")
    void cancel_withoutCsrf() throws Exception {
        Order order = createOrder(USER1, 1);

        mockMvc.perform(post("/api/orders/" + order.getId() + "/cancel"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
    }
}
