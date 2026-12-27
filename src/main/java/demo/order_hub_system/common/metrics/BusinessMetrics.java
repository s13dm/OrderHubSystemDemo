package demo.order_hub_system.common.metrics;

import demo.order_hub_system.order.entity.OrderStatus;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * observability-metrics-20261226: 업무 지표를 한곳에서 정의한다 (개념: study/study_observability-metrics.md).
 *
 * 태그에는 값의 종류가 정해진 것(상태, 결과)만 넣는다. 주문 id·사용자명 같은 값을 넣으면
 * 시계열이 끝없이 늘어난다(high cardinality).
 * 이름 끝에 ".created"/".total"을 쓰지 않는다 — Prometheus 예약 접미사라 이름이 바뀐다.
 */
@Component
@RequiredArgsConstructor
public class BusinessMetrics {

    private final MeterRegistry registry;

    /** 상태 이력이 남는 모든 경로에서 호출. from이 없으면 새 주문 */
    public void orderStatusChanged(OrderStatus from, OrderStatus to) {
        afterCommit(() -> {
            if (from == null) {
                registry.counter("orders.placed").increment();
            } else {
                registry.counter("orders.status.changes", "from", from.name(), "to", to.name()).increment();
            }
        });
    }

    // order-expiry-20261226: 사용자 취소와 구분해 만료로 취소된 건수를 센다
    public void orderExpired() {
        afterCommit(() -> registry.counter("orders.expired").increment());
    }

    public void paymentApproved() {
        afterCommit(() -> payment("approved"));
    }

    /** 같은 키의 재요청에 기존 결제를 돌려준 경우 */
    public void paymentReplayed() {
        payment("replayed");
    }

    public void paymentRejected() {
        payment("rejected");
    }

    // payment-gateway-failure-20261227: PG 거절 / 결과를 모름
    public void paymentDeclined() {
        afterCommit(() -> payment("declined"));
    }

    public void paymentUnknown() {
        payment("unknown");
    }

    public void optimisticLockConflict() {
        registry.counter("orders.lock.conflicts").increment();
    }

    private void payment(String outcome) {
        registry.counter("payments.requests", "outcome", outcome).increment();
    }

    // 롤백된 일이 지표에 남지 않도록, 트랜잭션 안이면 커밋 뒤에 센다
    private void afterCommit(Runnable increment) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            increment.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                increment.run();
            }
        });
    }
}
