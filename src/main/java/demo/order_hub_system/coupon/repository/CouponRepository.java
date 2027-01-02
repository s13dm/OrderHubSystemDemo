package demo.order_hub_system.coupon.repository;

import demo.order_hub_system.coupon.entity.Coupon;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface CouponRepository extends JpaRepository<Coupon, Long> {

    /** coupon-lock-contention-20261229: SELECT ... FOR UPDATE. 트랜잭션이 끝날 때까지 다른 발급 요청이 이 행에서 대기한다 (비교용 방식) */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Coupon c WHERE c.id = :id")
    Optional<Coupon> findByIdForUpdate(@Param("id") Long id);

    /**
     * coupon-lock-contention-20261229: "남았는지 확인 + 1 증가"를 한 문장으로 합친 조건부 UPDATE.
     * 반환값 1 = 발급 성공, 0 = 소진(또는 없는 쿠폰). 읽고-검사하고-쓰는 틈이 없어 초과 발급이 불가능하다.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Coupon c SET c.issuedCount = c.issuedCount + 1 WHERE c.id = :id AND c.issuedCount < c.totalQuantity")
    int increaseIssuedIfRemaining(@Param("id") Long id);
}
