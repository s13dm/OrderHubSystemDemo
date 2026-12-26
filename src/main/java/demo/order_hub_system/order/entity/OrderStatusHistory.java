package demo.order_hub_system.order.entity;

import demo.order_hub_system.user.entity.User;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

/**
 * 주문 상태 변경 이력(감사 로그)을 기록하는 JPA 엔티티
 *
 * DB 테이블명: order_status_history
 *
 * 목적:
 *   - 주문 하나에 대해 "언제, 누가, 어떤 상태에서 어떤 상태로" 변경했는지 시간순으로 남김
 *   - 주문 생성(PENDING 진입), 관리자의 상태 변경, 취소 3가지 시점에 기록됨
 *
 * 연관관계:
 *   - Order와 N:1 (한 주문에 여러 개의 이력이 쌓임)
 *   - User(changedBy)와 N:1 (누가 변경했는지)
 */
@Entity
@Table(name = "order_status_history")
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class OrderStatusHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * 이 이력이 속한 주문
     * fetch = LAZY : 이력 목록만 조회할 때 Order까지 즉시 JOIN하지 않음
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;

    /**
     * 변경 전 상태
     * 최초 주문 생성(이력의 첫 기록) 시에는 이전 상태가 없으므로 null 허용
     */
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private OrderStatus fromStatus;

    /**
     * 변경 후 상태 (필수)
     */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderStatus toStatus;

    /**
     * 이 변경을 수행한 사용자
     *   - 주문 생성 시: 주문한 본인
     *   - 상태 변경 시: 관리자 (OrderService에서 ADMIN만 허용)
     *   - 취소 시: 본인 또는 관리자
     *   - 결제 기한 만료 취소 시: null = 시스템 (order-expiry-20261226)
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "changed_by")
    private User changedBy;

    @Column(nullable = false, updatable = false)
    private LocalDateTime changedAt;

    @PrePersist
    protected void onCreate() {
        changedAt = LocalDateTime.now();
    }
}
