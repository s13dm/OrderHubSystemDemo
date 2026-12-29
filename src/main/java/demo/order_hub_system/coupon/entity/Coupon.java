package demo.order_hub_system.coupon.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * coupon-lock-contention-20261229: 선착순 쿠폰. 락 장기 점유 재현/개선 과제용 (process/process_coupon-lock-contention-improvement.md)
 * issuedCount는 total을 넘으면 안 된다 — 이 규칙의 최종 방어는 조건부 UPDATE(CouponRepository)다.
 */
@Entity
@Table(name = "coupons")
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class Coupon {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 100)
    private String name;

    @Column(nullable = false)
    private Integer totalQuantity;

    @Column(nullable = false)
    @Builder.Default
    private Integer issuedCount = 0;

    @Column(updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
    }

    public boolean hasRemaining() {
        return issuedCount < totalQuantity;
    }
}
