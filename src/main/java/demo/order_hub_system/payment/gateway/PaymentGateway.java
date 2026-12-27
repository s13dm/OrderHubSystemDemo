package demo.order_hub_system.payment.gateway;

import java.math.BigDecimal;

/**
 * payment-gateway-failure-20261227: 외부 결제사(PG) 경계. 네트워크 호출이므로 DB 트랜잭션 밖에서 부른다.
 * 예외가 나면 "실패"가 아니라 "결과를 모름"이다 (PG는 승인했는데 응답만 잃었을 수 있다).
 */
public interface PaymentGateway {

    enum Result { APPROVED, DECLINED, NOT_FOUND }

    /** @param paymentKey PG에도 넘기는 멱등성 키 */
    Result charge(String paymentKey, BigDecimal amount);

    /** 결과를 모르는 요청을 나중에 확인한다. PG가 받은 적이 없으면 NOT_FOUND */
    Result find(String paymentKey);
}
