package demo.order_hub_system.payment.gateway;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * payment-gateway-failure-20261227: 가짜 PG. payment.gateway.mode로 장애를 재현한다.
 * 받은 요청은 메모리에만 있어 앱을 재시작하면 사라진다(조회 결과 NOT_FOUND).
 */
@Component
public class SimulatedPaymentGateway implements PaymentGateway {

    public enum Mode {
        APPROVE,                 // 정상 승인 (기본)
        DECLINE,                 // 거절
        TIMEOUT_AFTER_APPROVAL,  // PG는 승인했는데 응답이 오지 않음
        TIMEOUT_BEFORE_REQUEST   // 요청이 PG에 닿지 않음
    }

    private final Map<String, Result> received = new ConcurrentHashMap<>();
    private final Mode mode;

    public SimulatedPaymentGateway(@Value("${payment.gateway.mode:approve}") Mode mode) {
        this.mode = mode;
    }

    @Override
    public Result charge(String paymentKey, BigDecimal amount) {
        if (mode == Mode.TIMEOUT_BEFORE_REQUEST) {
            throw new IllegalStateException("PG 응답 시간 초과(시뮬레이션)");
        }
        Result result = received.computeIfAbsent(paymentKey,
                key -> mode == Mode.DECLINE ? Result.DECLINED : Result.APPROVED);
        if (mode == Mode.TIMEOUT_AFTER_APPROVAL) {
            throw new IllegalStateException("PG 응답 시간 초과(시뮬레이션)");
        }
        return result;
    }

    @Override
    public Result find(String paymentKey) {
        return received.getOrDefault(paymentKey, Result.NOT_FOUND);
    }
}
