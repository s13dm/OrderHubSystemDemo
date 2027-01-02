package demo.order_hub_system.payment.gateway;

import demo.order_hub_system.payment.gateway.PaymentGateway.Result;
import demo.order_hub_system.payment.gateway.SimulatedPaymentGateway.Mode;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * payment-gateway-failure-20261227: 가짜 PG가 네 가지 상황을 그대로 재현하는지,
 * 설정 문자열(payment.gateway.mode)이 모드로 바뀌는지 검증
 */
class SimulatedPaymentGatewayTest {

    private final BigDecimal amount = BigDecimal.TEN;

    @Test
    void approveAndDecline_areRemembered() {
        var approving = new SimulatedPaymentGateway(Mode.APPROVE);
        assertThat(approving.charge("a", amount)).isEqualTo(Result.APPROVED);
        assertThat(approving.find("a")).isEqualTo(Result.APPROVED);

        var declining = new SimulatedPaymentGateway(Mode.DECLINE);
        assertThat(declining.charge("b", amount)).isEqualTo(Result.DECLINED);
        assertThat(declining.find("b")).isEqualTo(Result.DECLINED);
    }

    @Test
    void timeoutAfterApproval_throwsButGatewayHasApproved() {
        var gateway = new SimulatedPaymentGateway(Mode.TIMEOUT_AFTER_APPROVAL);
        assertThatThrownBy(() -> gateway.charge("c", amount)).isInstanceOf(IllegalStateException.class);
        assertThat(gateway.find("c")).isEqualTo(Result.APPROVED);
    }

    @Test
    void timeoutBeforeRequest_throwsAndGatewayNeverSawIt() {
        var gateway = new SimulatedPaymentGateway(Mode.TIMEOUT_BEFORE_REQUEST);
        assertThatThrownBy(() -> gateway.charge("d", amount)).isInstanceOf(IllegalStateException.class);
        assertThat(gateway.find("d")).isEqualTo(Result.NOT_FOUND);
    }

    @Test
    void modeProperty_acceptsKebabCase() {
        new ApplicationContextRunner()
                .withInitializer(context -> context.getBeanFactory().setConversionService(
                        org.springframework.boot.convert.ApplicationConversionService.getSharedInstance()))
                .withBean(SimulatedPaymentGateway.class)
                .withPropertyValues("payment.gateway.mode=timeout-after-approval")
                .run(context -> assertThatThrownBy(
                        () -> context.getBean(PaymentGateway.class).charge("e", amount))
                        .isInstanceOf(IllegalStateException.class));
    }
}
