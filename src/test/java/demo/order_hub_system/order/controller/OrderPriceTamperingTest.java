package demo.order_hub_system.order.controller;

import demo.order_hub_system.order.entity.Order;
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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 가격 조작(Price Tampering) 취약점에 대한 회귀 테스트
 *
 * 문제 상황(수정 전):
 *   OrderCreateRequest에 price 필드가 있었고, order/create.html의 "단가" 입력창은
 *   사용자가 자유롭게 값을 바꿀 수 있는 일반 <input>이었다. OrderService.create()는
 *   이 값(req.getPrice())을 검증 없이 그대로 Order.price에 저장했다.
 *   → 브라우저 개발자도구나 curl로 price 파라미터를 조작하면, 실제 상품 단가와 무관하게
 *     원하는 금액(예: 1원)으로 주문을 생성할 수 있었다.
 *
 * 수정 내용:
 *   1. OrderCreateRequest에서 price 필드 자체를 제거 (DTO에 없으니 바인딩될 수 없음)
 *   2. OrderService.create()가 항상 product.getPrice()(서버가 조회한 실제 단가)를 사용
 *
 * 이 테스트가 검증하는 것:
 *   실제 HTTP 요청 레벨에서, 공격자가 폼에 없는 price 파라미터를 강제로 끼워 보내도
 *   (DTO에 매칭되는 필드가 없어 무시되고) 저장된 주문 가격은 상품의 실제 단가와 같아야 한다.
 *
 * TDD로 보면: 수정 전 코드였다면 이 테스트는 FAIL(1원이 저장됨)했을 것이고,
 * 수정 후에는 PASS(상품 실제 단가인 50000원이 저장됨)한다.
 *
 * (자세한 배경: study/study_4.md "가격 조작(Price Tampering) 취약점" 참고)
 *
 * @AutoConfigureMockMvc 대신 WebApplicationContext + MockMvcBuilders를 직접 쓰는 이유:
 *   이 프로젝트가 쓰는 Spring Boot 버전에서는 spring-boot-test-autoconfigure 모듈이
 *   의존성 그래프에 없어 @AutoConfigureMockMvc를 쓸 수 없다(ProductOptimisticLockTest의
 *   @DataJpaTest 관련 설명과 같은 이유). 대신 MockMvcBuilders.webAppContextSetup()으로
 *   MockMvc를 직접 만들고, Spring Security 필터 체인을 적용하려면
 *   .apply(springSecurity())를 명시적으로 추가해야 한다(안 하면 인증/CSRF가 전혀 동작하지 않음).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Transactional
class OrderPriceTamperingTest {

    private static final String USERNAME = "price_tamper_tester";

    @Autowired
    private WebApplicationContext webApplicationContext;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private ProductRepository productRepository;
    @Autowired
    private OrderRepository orderRepository;

    private MockMvc mockMvc;
    private User user;
    private Product product;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        // 저장된 User를 필드로 보관 → 검증 단계에서 "이 테스트 사용자의 주문"만 조회하기 위함
        user = userRepository.save(User.builder()
                .username(USERNAME).password("x").email("price_tamper_tester@test.com")
                .role(User.Role.USER).build());

        // 실제 단가는 50,000원인 상품 - 공격자는 이보다 훨씬 낮은 가격을 주문에 끼워 넣어본다
        product = productRepository.save(Product.builder()
                .name("가격조작 테스트 상품").price(new BigDecimal("50000")).stockQuantity(10).build());
    }

    @Test
    @WithMockUser(username = USERNAME, roles = "USER")
    @DisplayName("주문 생성 요청에 조작된 price 파라미터를 실어 보내도, 저장되는 가격은 상품의 실제 단가여야 한다")
    void create_ignoresClientSuppliedPrice_andUsesProductPrice() throws Exception {
        // when: 공격자가 브라우저 폼 대신 실제 HTTP 요청을 직접 조작해서,
        //       상품 실제 단가(50000원)가 아닌 1원짜리 price 파라미터를 함께 전송
        mockMvc.perform(post("/orders")
                        .with(csrf())
                        .param("productId", String.valueOf(product.getId()))
                        .param("quantity", "2")
                        .param("price", "1")) // 공격 시도: 조작된 가격
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/orders"));

        // then: 저장된 주문의 가격은 조작값(1원)이 아니라 상품의 실제 단가(50000원)여야 한다
        // 수정 전: orderRepository.findAll() + hasSize(1)로 전체 주문 수를 검증했다.
        //   → DataInitializer 등이 초기 주문 데이터를 만들면 hasSize(1)이 깨진다
        //     (가격 로직과 무관한 이유로 테스트가 실패하는 취약한 테스트).
        // 수정 후: 이 테스트가 만든 사용자의 주문만 조회한다. 다른 데이터가 늘어나도 영향받지 않고,
        //   "내 요청으로 주문이 정확히 1건 생겼는가"라는 원래 의도만 검증한다.
        List<Order> orders = orderRepository.findByUserOrderByCreatedAtDesc(user);
        assertThat(orders).hasSize(1);

        Order saved = orders.get(0);
        assertThat(saved.getPrice()).isEqualByComparingTo(new BigDecimal("50000"));
        assertThat(saved.getTotalPrice()).isEqualByComparingTo(new BigDecimal("100000")); // 50000원 x 2개
    }
}
