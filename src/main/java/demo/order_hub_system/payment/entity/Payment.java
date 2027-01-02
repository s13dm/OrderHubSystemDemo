package demo.order_hub_system.payment.entity;

import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.user.entity.User;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 결제 승인 결과를 담는 JPA 엔티티 클래스
 *
 * DB 테이블명: payments
 *
 * payment-gateway-failure-20261227: PG 거절·타임아웃을 다루게 되면서 row가 있다고 승인된 것은 아니다.
 *   승인 여부는 status로 판단한다. (study/study_payment-gateway-unknown-result.md)
 * (참고: study/study_payment-approval-idempotency.md)
 *
 * 의존 방향: payment → order, payment → user (단방향)
 *   Order/User는 Payment의 존재를 모른다 - 기존 order → product, order → user와 동일한 원칙.
 *   "주문당 결제가 있는지"를 알아야 하는 쪽(화면/서비스)이 PaymentRepository로 조회하면 되고,
 *   Order 엔티티에 역방향 연관관계를 추가할 필요가 없다.
 */
@Entity
@Table(name = "payments")
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * 결제 대상 주문
     *
     * "주문 1건당 승인된 결제는 최대 1건"이라는 업무 규칙을 DB 제약으로 강제한다.
     *   서비스 로직(PaymentService)에서도 이미 결제된 주문인지 먼저 확인하지만,
     *   애플리케이션 체크만으로는 동시에 두 요청이 같은 주문을 결제하려 할 때
     *   확인(SELECT)과 저장(INSERT) 사이의 틈(TOCTOU)에서 둘 다 통과할 수 있다.
     *   unique 제약이 있으면 두 번째 INSERT는 DB가 반드시 막아준다.
     *   (Product.@Version이 재고 레이스 컨디션을 DB 수준에서 막는 것과 같은 발상)
     */
    // payment-gateway-failure-20261227: 실패 이력이 남으므로 1:N. "실패가 아닌 결제는 1건"은 V3의 unique가 지킨다
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;

    /**
     * 같은 요청이 중복으로 들어와도(네트워크 재시도, 더블클릭) 한 번만 처리되게 하는 멱등성 키
     *
     * unique = true : 같은 키로 두 번 INSERT를 시도하면 DB가 두 번째를 거부한다.
     *   PaymentService가 "먼저 조회해서 없으면 생성"하는 애플리케이션 체크를 하지만,
     *   동시에 들어온 두 요청이 모두 조회 시점에는 "없음"을 보고 둘 다 INSERT를 시도할 수 있으므로
     *   (order_id 제약과 동일한 이유의 TOCTOU), 최종 방어는 이 unique 제약이 맡는다.
     */
    @Column(name = "idempotency_key", nullable = false, unique = true, length = 100)
    private String idempotencyKey;

    /**
     * 결제 승인 금액 - 주문 시점 가격이 아니라 "결제 승인 시점"의 주문 합계(order.getTotalPrice())를
     * 그대로 복사해 저장한다. Order.price가 주문 시점 상품 단가 스냅샷인 것과 같은 이유
     * (이후 주문/상품 데이터가 바뀌어도 "그때 실제로 승인된 금액"이 보존되어야 함).
     */
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    /**
     * 결제를 승인한 사용자 (본인 또는 ADMIN) - 감사 목적
     * OrderStatusHistory.changedBy와 동일한 패턴
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "approved_by", nullable = false)
    private User approvedBy;

    // payment-gateway-failure-20261227: 승인된 결제에만 값이 있다
    private LocalDateTime approvedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private PaymentStatus status = PaymentStatus.APPROVED;

    @Column(updatable = false)
    private LocalDateTime createdAt;

    /**
     * 이 결제가 해당 주문의 것인지 (bind-idempotency-key-to-order-20261109)
     * 멱등성 키가 "처음 쓴 주문"에만 유효하도록 재사용 요청을 검사하는 데 쓴다.
     * order.getId()는 지연 로딩 프록시여도 쿼리 없이 id를 돌려준다.
     */
    public boolean isForOrder(Long orderId) {
        return order != null && order.getId().equals(orderId);
    }

    // payment-gateway-failure-20261227: PENDING에서만 결과를 확정한다
    public void approve() {
        status = PaymentStatus.APPROVED;
        approvedAt = LocalDateTime.now();
    }

    public void fail() {
        status = PaymentStatus.FAILED;
    }

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        if (approvedAt == null && status == PaymentStatus.APPROVED) {
            approvedAt = createdAt;
        }
    }
}
