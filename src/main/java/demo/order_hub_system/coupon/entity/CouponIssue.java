package demo.order_hub_system.coupon.entity;

import demo.order_hub_system.user.entity.User;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * coupon-lock-contention-20261229: 쿠폰 발급 기록. (쿠폰, 사용자) 유니크 제약으로 1인 1매를 DB가 보장한다.
 */
@Entity
@Table(name = "coupon_issues",
        uniqueConstraints = @UniqueConstraint(name = "uk_coupon_issues_coupon_user", columnNames = {"coupon_id", "user_id"}))
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class CouponIssue {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "coupon_id", nullable = false)
    private Coupon coupon;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false)
    private LocalDateTime issuedAt;
}
