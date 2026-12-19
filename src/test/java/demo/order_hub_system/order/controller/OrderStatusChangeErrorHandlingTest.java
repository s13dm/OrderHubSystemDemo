package demo.order_hub_system.order.controller;

import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.order.service.OrderService;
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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 화면의 "상태 변경"(POST /orders/{id}/status)이 전이표 위반을 어떻게 보여주는지 검증한다.
 * (브랜치: order-status-state-machine-20261219)
 *
 * 수정 전 문제: 서비스는 허용되지 않은 전이에 IllegalStateException을 던지는데, 화면 컨트롤러는
 *   AccessDeniedException·낙관적 락 예외만 catch했다. 그래서 화면에서 완료 주문의 상태를
 *   바꾸면 안내 없이 500 에러가 났다(select가 모든 상태를 보여 주므로 관리자가 쉽게 만들 수 있는 상황).
 * 수정 후: 다른 화면 액션(결제·취소)처럼 상세 페이지로 리다이렉트하며 errorMsg Flash로 사유를 보여 준다.
 *
 * 서비스를 @MockitoBean으로 대체한 이유는 OrderOptimisticLockHandlingTest와 같다
 * (여기서는 "예외가 났을 때 컨트롤러의 반응"만 결정적으로 검증).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
class OrderStatusChangeErrorHandlingTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @MockitoBean
    private OrderService orderService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    @DisplayName("허용되지 않은 전이면 500이 아니라 상세 페이지로 리다이렉트하며 사유를 Flash로 전달한다")
    void updateStatus_invalidTransition_redirectsWithMessage() throws Exception {
        doThrow(new IllegalStateException("완료 또는 취소된 주문은 상태를 변경할 수 없습니다"))
                .when(orderService).updateStatus(anyLong(), any(OrderStatus.class), eq("admin"));

        mockMvc.perform(post("/orders/5/status")
                        .with(csrf())
                        .param("status", "PENDING"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/orders/5"))
                .andExpect(flash().attribute("errorMsg", "완료 또는 취소된 주문은 상태를 변경할 수 없습니다"));
    }
}
