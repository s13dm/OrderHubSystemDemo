package demo.order_hub_system.order.controller;

import demo.order_hub_system.order.service.OrderExpiryService;
import demo.order_hub_system.payment.service.PaymentFixture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.sql.Timestamp;
import java.time.LocalDateTime;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * order-expiry-20261226: 변경자가 없는(시스템) 이력이 있어도 상세 화면과 API가 깨지지 않는지 검증
 */
@SpringBootTest
class OrderExpiryHistoryViewTest extends PaymentFixture {

    @Autowired
    private WebApplicationContext webApplicationContext;
    @Autowired
    private OrderExpiryService orderExpiryService;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("만료 취소된 주문의 상세 화면은 시스템 처리로 표시하고, API의 changedBy는 null이다")
    void systemHistoryIsRendered() throws Exception {
        jdbcTemplate.update("UPDATE orders SET created_at = ? WHERE id = ?",
                Timestamp.valueOf(LocalDateTime.now().minusHours(2)), orderId);
        orderExpiryService.expireOrdersCreatedBefore(LocalDateTime.now().minusMinutes(30));
        MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();

        mockMvc.perform(get("/orders/{id}", orderId).with(user(username)))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(content().string(containsString("시스템 (결제 기한 만료)")));
        mockMvc.perform(get("/api/orders/{id}", orderId).with(user(username)))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$.statusHistory[0].changedBy").value(nullValue()));
    }
}
