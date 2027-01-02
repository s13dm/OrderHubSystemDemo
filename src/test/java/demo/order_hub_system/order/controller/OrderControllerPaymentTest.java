package demo.order_hub_system.order.controller;

import demo.order_hub_system.payment.entity.Payment;
import demo.order_hub_system.payment.entity.PaymentStatus;
import demo.order_hub_system.payment.service.PaymentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 결제 승인 엔드포인트(POST /orders/{id}/payments)에 대한 컨트롤러 레벨 회귀 테스트
 * (OrderOptimisticLockHandlingTest와 동일한 스타일 - PaymentService를 @MockitoBean으로 대체해
 *  "서비스가 특정 결과/예외를 줬을 때 컨트롤러가 어떻게 반응하는가"만 결정적으로 검증한다)
 *
 * 실제 멱등성 동시성 보장 자체는 PaymentIdempotencyConcurrencyTest가 검증하므로,
 * 여기서는 성공/권한없음/상태충돌 세 가지 분기에서 리다이렉트 + Flash 메시지가
 * 올바르게 전달되는지만 확인한다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
class OrderControllerPaymentTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @MockitoBean
    private PaymentService paymentService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    @WithMockUser(username = "user1", roles = "USER")
    @DisplayName("결제 승인이 성공하면 상세 페이지로 리다이렉트하며 성공 Flash 메시지를 전달한다")
    void approvePayment_success_redirectsWithSuccessMessage() throws Exception {
        when(paymentService.approve(5L, "same-key", "user1"))
                .thenReturn(Payment.builder().id(1L).build());

        mockMvc.perform(post("/orders/5/payments")
                        .with(csrf())
                        .param("idempotencyKey", "same-key"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/orders/5"))
                .andExpect(flash().attribute("successMsg", "결제가 승인되었습니다"));
    }

    @Test
    @WithMockUser(username = "user1", roles = "USER")
    @DisplayName("이미 결제된 주문이면 500이 아니라 상세 페이지로 리다이렉트하며 에러 Flash 메시지를 전달한다")
    void approvePayment_illegalState_redirectsWithErrorMessage() throws Exception {
        doThrow(new IllegalStateException("이미 결제된 주문입니다"))
                .when(paymentService).approve(anyLong(), anyString(), eq("user1"));

        mockMvc.perform(post("/orders/5/payments")
                        .with(csrf())
                        .param("idempotencyKey", "another-key"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/orders/5"))
                .andExpect(flash().attribute("errorMsg", "이미 결제된 주문입니다"));
    }

    @Test
    @WithMockUser(username = "stranger", roles = "USER")
    @DisplayName("타인의 주문에 결제를 시도하면 403이 아니라 상세 페이지로 리다이렉트하며 에러 Flash 메시지를 전달한다")
    void approvePayment_accessDenied_redirectsWithErrorMessage() throws Exception {
        doThrow(new AccessDeniedException("접근 권한이 없습니다"))
                .when(paymentService).approve(anyLong(), anyString(), eq("stranger"));

        mockMvc.perform(post("/orders/5/payments")
                        .with(csrf())
                        .param("idempotencyKey", "some-key"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/orders/5"))
                .andExpect(flash().attribute("errorMsg", "접근 권한이 없습니다"));
    }

    // payment-gateway-failure-20261227: 예외 없이 돌아와도 승인이 아니면 성공으로 안내하지 않는다
    @Test
    @WithMockUser(username = "user1", roles = "USER")
    @DisplayName("PG가 거절하면 에러 Flash 메시지를 전달한다")
    void approvePayment_declined_redirectsWithErrorMessage() throws Exception {
        when(paymentService.approve(5L, "declined-key", "user1"))
                .thenReturn(Payment.builder().id(2L).status(PaymentStatus.FAILED).build());

        mockMvc.perform(post("/orders/5/payments")
                        .with(csrf())
                        .param("idempotencyKey", "declined-key"))
                .andExpect(redirectedUrl("/orders/5"))
                .andExpect(flash().attribute("errorMsg", "결제가 거절되었습니다. 다시 시도해 주세요"));
    }
}
