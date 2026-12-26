package demo.order_hub_system.order.service;

import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.payment.service.PaymentFixture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;

import java.sql.Timestamp;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * order-expiry-20261226: 설정을 켜면 주기 작업이 실제로 돌아 기한 지난 주문을 취소하는지 검증
 * 같은 H2를 쓰는 다른 테스트에 작업이 남지 않도록 끝나면 컨텍스트를 버린다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "order.expiry.enabled=true",
        "order.expiry.ttl=1h",
        "order.expiry.check-interval=100ms"
})
@DirtiesContext
class OrderExpirySchedulerTest extends PaymentFixture {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("주기 작업이 TTL이 지난 주문을 취소한다")
    void scheduledRunExpiresOrder() throws Exception {
        jdbcTemplate.update("UPDATE orders SET created_at = ? WHERE id = ?",
                Timestamp.valueOf(LocalDateTime.now().minusHours(2)), orderId);

        long deadline = System.currentTimeMillis() + 5_000;
        while (status(orderId) != OrderStatus.CANCELLED && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }

        assertThat(status(orderId)).isEqualTo(OrderStatus.CANCELLED);
    }
}
