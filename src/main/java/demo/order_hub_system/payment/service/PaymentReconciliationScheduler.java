package demo.order_hub_system.payment.service;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * payment-gateway-failure-20261227: 결과 확인 작업을 주기 실행한다.
 * 만료 작업과 달리 기존 데이터를 버리지 않고 상태를 확정할 뿐이라 기본으로 켠다.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "payment.reconcile.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class PaymentReconciliationScheduler {

    private final PaymentReconciliationService reconciliationService;

    @Value("${payment.reconcile.older-than:1m}")
    private Duration olderThan;

    @Scheduled(initialDelayString = "${payment.reconcile.check-interval:30s}",
            fixedDelayString = "${payment.reconcile.check-interval:30s}")
    public void reconcile() {
        reconciliationService.reconcile(LocalDateTime.now().minus(olderThan));
    }
}
