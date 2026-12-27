package demo.order_hub_system.payment.service;

import demo.order_hub_system.order.entity.OrderStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;

/**
 * payment-gateway-failure-20261227: PG 응답이 없을 때 화면이 "확인 중"을 알리고
 * 결제·취소 버튼을 숨기는지 검증 (설정으로 장애를 켠 실제 화면 요청)
 */
@SpringBootTest(properties = "payment.gateway.mode=timeout-before-request")
class PaymentPendingViewTest extends PaymentFixture {

    @Autowired
    private WebApplicationContext context;

    @Test
    @DisplayName("타임아웃 뒤 상세 화면은 확인 중 안내를 보이고 결제·취소 버튼이 없다")
    void detailPage_showsPendingAndHidesActions() throws Exception {
        MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var customer = user(username).roles("USER");

        mockMvc.perform(post("/orders/" + orderId + "/payments").with(customer).with(csrf())
                        .param("idempotencyKey", UUID.randomUUID().toString()))
                .andExpect(flash().attribute("successMsg", "결제 결과를 확인 중입니다. 잠시 후 새로고침해 주세요"));

        String page = mockMvc.perform(get("/orders/" + orderId).with(customer))
                .andReturn().getResponse().getContentAsString();

        assertThat(page).contains("확정될 때까지 주문을 변경할 수 없습니다")
                .doesNotContain("결제 승인 요청", "주문 취소</button>");
        assertThat(status(orderId)).isEqualTo(OrderStatus.PENDING);
    }
}
