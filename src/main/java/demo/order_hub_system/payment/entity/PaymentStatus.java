package demo.order_hub_system.payment.entity;

/**
 * payment-gateway-failure-20261227: 외부 PG를 거치면 "성공/실패" 말고 "아직 모름"이 생겨서 상태를 둔다.
 * PENDING 결제는 돈이 빠졌을 수 있으므로 주문을 취소·만료시키지 않는다.
 */
public enum PaymentStatus {
    PENDING,   // PG에 요청했지만 결과를 모름
    APPROVED,
    FAILED     // 거절됐거나 PG에 요청이 닿지 않음. 새 키로 다시 결제할 수 있다
}
