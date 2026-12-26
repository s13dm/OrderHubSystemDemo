package demo.order_hub_system.payment.service;

import demo.order_hub_system.order.dto.OrderCreateRequest;
import demo.order_hub_system.order.service.OrderService;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * observability-metrics-20261226: 업무 지표가 "실제로 일어난 일"만 세는지 검증
 *   - 주문 생성/상태 변경은 커밋된 뒤에만 센다 (롤백된 일은 세지 않는다)
 *   - 결제는 승인/재생/거부를 구분해서 센다
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class BusinessMetricsRecordingTest extends PaymentFixture {

    @Autowired
    private OrderService orderService;
    @Autowired
    private PaymentService paymentService;
    @Autowired
    private MeterRegistry registry;
    @Autowired
    private TransactionTemplate transactionTemplate;

    private double count(String name, String... tags) {
        Counter counter = registry.find(name).tags(tags).counter();
        return counter == null ? 0 : counter.count();
    }

    private OrderCreateRequest request() {
        OrderCreateRequest request = new OrderCreateRequest();
        request.setProductId(productId);
        request.setQuantity(1);
        return request;
    }

    @Test
    @DisplayName("커밋된 주문만 센다")
    void placedOrder_isCountedOnlyAfterCommit() {
        double before = count("orders.placed");

        transactionTemplate.executeWithoutResult(tx -> {
            orderService.create(request(), username);
            tx.setRollbackOnly();
        });
        assertThat(count("orders.placed")).as("롤백된 주문은 세지 않는다").isEqualTo(before);

        orderIds.add(orderService.create(request(), username).getId());
        assertThat(count("orders.placed")).isEqualTo(before + 1);
    }

    @Test
    @DisplayName("상태 변경은 from/to 태그로 센다")
    void statusChange_isCountedWithTags() {
        double before = count("orders.status.changes", "from", "PENDING", "to", "CANCELLED");

        orderService.cancel(orderId, username);

        assertThat(count("orders.status.changes", "from", "PENDING", "to", "CANCELLED")).isEqualTo(before + 1);
    }

    @Test
    @DisplayName("결제 요청은 approved / replayed / rejected 로 나눠 센다")
    void paymentOutcomes_areCountedSeparately() {
        double approved = count("payments.requests", "outcome", "approved");
        double replayed = count("payments.requests", "outcome", "replayed");
        double rejected = count("payments.requests", "outcome", "rejected");
        String key = UUID.randomUUID().toString();

        paymentService.approve(orderId, key, username);
        paymentService.approve(orderId, key, username);
        assertThatThrownBy(() -> paymentService.approve(orderId, UUID.randomUUID().toString(), username))
                .isInstanceOf(IllegalStateException.class);

        assertThat(count("payments.requests", "outcome", "approved")).isEqualTo(approved + 1);
        assertThat(count("payments.requests", "outcome", "replayed")).isEqualTo(replayed + 1);
        assertThat(count("payments.requests", "outcome", "rejected")).isEqualTo(rejected + 1);
    }
}
