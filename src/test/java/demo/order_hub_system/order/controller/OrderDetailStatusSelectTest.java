package demo.order_hub_system.order.controller;

import demo.order_hub_system.order.dto.OrderDetail;
import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.order.service.OrderService;
import demo.order_hub_system.payment.service.PaymentService;
import demo.order_hub_system.user.entity.User;
import demo.order_hub_system.user.entity.User.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 주문 상세 화면(관리자)의 "상태 변경" select가 종료 상태(COMPLETED/CANCELLED)에서도
 * 그대로 렌더링되는 문제를 검증한다. (브랜치: ui-order-status-select-20261219)
 *
 * 수정 전 문제: OrderStatus.selectableStatuses()는 종료 상태에서 자기 자신 하나만 반환하는데,
 *   detail.html의 상태 변경 <form>은 주문 상태와 무관하게 항상 렌더링됐다. 그 결과 완료/취소된
 *   주문에서도 선택지가 하나뿐인 select + "상태 변경" 버튼이 그대로 보여, 눌러도 아무 의미 없는
 *   no-op 요청만 가능한데 관리자 입장에서는 뭔가 바꿀 수 있는 것처럼 보였다.
 * 수정 후: order.status.terminal이면 폼 대신 안내 문구(note-box)만 보여준다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
class OrderDetailStatusSelectTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @MockitoBean
    private OrderService orderService;

    @MockitoBean
    private PaymentService paymentService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    private Order orderWithStatus(OrderStatus status) {
        User user = User.builder().id(1L).username("user1").role(Role.USER).build();
        return Order.builder()
                .id(5L)
                .user(user)
                .productName("키보드")
                .quantity(1)
                .price(BigDecimal.valueOf(50_000))
                .status(status)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
    }

    private void mockOrder(OrderStatus status) {
        Order order = orderWithStatus(status);
        when(orderService.getOrderDetail(5L, "admin"))
                .thenReturn(new OrderDetail(order, List.of()));
        when(paymentService.findApprovedPayment(any())).thenReturn(Optional.empty());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    @DisplayName("PENDING 주문은 상태 변경 select와 버튼이 그대로 렌더링된다")
    void pendingOrder_showsStatusSelectForm() throws Exception {
        mockOrder(OrderStatus.PENDING);

        mockMvc.perform(get("/orders/5"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"status\"")))
                .andExpect(content().string(not(containsString("더 이상 상태를 변경할 수 없습니다"))));
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    @DisplayName("COMPLETED 주문은 상태 변경 select가 사라지고 안내 문구만 보인다")
    void completedOrder_hidesStatusSelectForm() throws Exception {
        mockOrder(OrderStatus.COMPLETED);

        mockMvc.perform(get("/orders/5"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("name=\"status\""))))
                .andExpect(content().string(containsString("더 이상 상태를 변경할 수 없습니다")));
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    @DisplayName("CANCELLED 주문도 상태 변경 select가 사라지고 안내 문구만 보인다")
    void cancelledOrder_hidesStatusSelectForm() throws Exception {
        mockOrder(OrderStatus.CANCELLED);

        mockMvc.perform(get("/orders/5"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("name=\"status\""))))
                .andExpect(content().string(containsString("더 이상 상태를 변경할 수 없습니다")));
    }
}
