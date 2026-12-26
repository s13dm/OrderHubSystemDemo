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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;

/**
 * payment-concurrency-hardening-20261226: 결제 요청 1건이 DB 커넥션을 1개만 쓰는지 검증
 *
 * 문제: approve()의 바깥 트랜잭션이 커넥션을 잡은 채, 저장용 REQUIRES_NEW 트랜잭션이 커넥션을 하나 더 요청했다.
 *   풀 크기만큼 결제가 동시에 들어오면 모두가 두 번째 커넥션을 기다리며 멈춘다(교착).
 * 검증 방법: 풀을 1개로 줄이면, 커넥션 2개가 필요한 코드는 동시 요청 없이도 반드시 실패한다.
 *   화면 요청(MockMvc)으로 확인한다 — open-in-view까지 켜진 실제 조건이어야 한다.
 */
@SpringBootTest(properties = {
        "spring.datasource.hikari.maximum-pool-size=1",
        "spring.datasource.hikari.connection-timeout=2000",
        // Flyway는 기동할 때 커넥션을 2개 쓰므로 앱 풀과 분리한다
        "spring.flyway.url=jdbc:h2:mem:testdb;DB_CLOSE_DELAY=-1;MODE=MySQL",
        "spring.flyway.user=sa"
})
class PaymentConnectionPoolTest extends PaymentFixture {

    @Autowired
    private WebApplicationContext context;

    @Test
    @DisplayName("커넥션 풀이 1개여도 화면 결제 요청이 성공한다")
    void approve_needsOnlyOneConnection() throws Exception {
        MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();

        mockMvc.perform(post("/orders/" + orderId + "/payments")
                        .with(user(username).roles("USER")).with(csrf())
                        .param("idempotencyKey", UUID.randomUUID().toString()))
                .andExpect(flash().attribute("successMsg", "결제가 승인되었습니다"));

        assertThat(status(orderId)).isEqualTo(OrderStatus.COMPLETED);
        assertThat(hasPayment(orderId)).isTrue();
    }
}
