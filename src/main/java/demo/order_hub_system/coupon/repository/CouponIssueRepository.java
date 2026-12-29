package demo.order_hub_system.coupon.repository;

import demo.order_hub_system.coupon.entity.CouponIssue;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CouponIssueRepository extends JpaRepository<CouponIssue, Long> {

    /** coupon-lock-contention-20261229: (coupon_id, user_id) 유니크 인덱스를 타는 중복 검사 — 쿼리 범위를 줄인 수정판 */
    boolean existsByCouponIdAndUserId(Long couponId, Long userId);

    /**
     * coupon-lock-contention-20261229: 장애 재현용 느린 중복 검사.
     * 컬럼에 연산(+ 0)을 걸면 인덱스를 쓰지 못해 테이블 전체를 훑는다 (실무에서 흔한 "인덱스가 있는데도 느린" 원인).
     * 이 쿼리를 FOR UPDATE 락을 쥔 채 실행하는 것이 장애의 핵심이다. 운영 코드에서는 쓰지 않는다.
     */
    @Query(value = "SELECT COUNT(*) FROM coupon_issues WHERE (coupon_id + 0) = :couponId AND (user_id + 0) = :userId",
            nativeQuery = true)
    long countByFullScan(@Param("couponId") Long couponId, @Param("userId") Long userId);
}
