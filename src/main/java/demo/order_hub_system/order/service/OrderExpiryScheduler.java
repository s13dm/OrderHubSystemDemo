package demo.order_hub_system.order.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * order-expiry-20261226: 주문 만료 작업의 주기 실행. order.expiry.enabled=true일 때만 만들어진다.
 * 여러 서버가 동시에 돌려도 OrderService.expire가 행 잠금 + 상태 재확인을 하므로 한 번만 처리된다.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "order.expiry.enabled", havingValue = "true")
public class OrderExpiryScheduler {

    private final OrderExpiryService orderExpiryService;
    private final Duration ttl;

    public OrderExpiryScheduler(OrderExpiryService orderExpiryService,
                                @Value("${order.expiry.ttl:30m}") Duration ttl) {
        this.orderExpiryService = orderExpiryService;
        this.ttl = ttl;
    }

    @Scheduled(fixedDelayString = "${order.expiry.check-interval:1m}")
    public void expireUnpaidOrders() {
        orderExpiryService.expireOrdersCreatedBefore(LocalDateTime.now().minus(ttl));
    }
}
