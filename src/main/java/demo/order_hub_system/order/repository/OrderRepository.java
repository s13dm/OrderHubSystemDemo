package demo.order_hub_system.order.repository;

import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.payment.entity.Payment;
import demo.order_hub_system.user.entity.User;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;

/**
 * 주문 DB 접근을 담당하는 Repository 인터페이스
 *
 * JpaRepository<Order, Long>:
 *   - Order 엔티티에 대한 기본 CRUD 자동 제공
 *   - Long은 기본키(id)의 타입
 *
 * Spring Data JPA 쿼리 메서드 네이밍 규칙 예시:
 *   findBy{필드}                    → WHERE 필드 = ?
 *   findBy{필드}OrderBy{필드2}Desc  → WHERE 필드 = ? ORDER BY 필드2 DESC
 *   countBy{필드}                   → SELECT COUNT(*) WHERE 필드 = ?
 *   countBy{필드1}And{필드2}        → SELECT COUNT(*) WHERE 필드1 = ? AND 필드2 = ?
 */
public interface OrderRepository extends JpaRepository<Order, Long> {

    /**
     * 주문 행을 잠그고 조회한다 (SELECT ... FOR UPDATE).
     * payment-concurrency-hardening-20261226: 상태를 바꾸는 경로(결제/취소/관리자 변경)가 같은 주문에서 줄을 서게 해,
     * 둘 다 옛 상태를 읽고 덮어쓰는 것을 막는다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = :id")
    Optional<Order> findByIdForUpdate(@Param("id") Long id);

    // payment-gateway-failure-20261227: 결과를 모르는 결제. 잠금 조회로 읽어야 한다 -
    //   MySQL(REPEATABLE READ)의 일반 SELECT는 트랜잭션 초반 스냅샷이라 방금 커밋된 PENDING을 놓칠 수 있다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.order.id = :orderId " +
            "and p.status = demo.order_hub_system.payment.entity.PaymentStatus.PENDING")
    List<Payment> findPendingPaymentsForUpdate(@Param("orderId") Long orderId);

    // order-expiry-20261226: 만료 후보. 결제가 있는데 대기중인 옛 불일치 데이터는 취소하면 안 되므로 뺀다
    @Query("select o.id from Order o where o.status = :status and o.createdAt < :cutoff " +
            "and not exists (select p.id from Payment p where p.order = o " +
            // payment-gateway-failure-20261227: 실패한 결제는 돈이 빠지지 않았으므로 만료를 막지 않는다
            "and p.status <> demo.order_hub_system.payment.entity.PaymentStatus.FAILED) order by o.createdAt")
    List<Long> findUnpaidIdsCreatedBefore(@Param("status") OrderStatus status,
                                          @Param("cutoff") LocalDateTime cutoff, Limit limit);

    /**
     * 특정 사용자의 주문 목록을 최신순으로 조회
     * SQL: SELECT * FROM orders WHERE user_id = ? ORDER BY created_at DESC
     *
     * @EntityGraph(attributePaths = "user") 를 붙인 이유:
     *   API 응답(OrderResponse)이 order.getUser().getUsername()에 접근한다. user는 LAZY라
     *   붙이지 않으면 주문마다 User를 조회하는 쿼리가 추가로 나가는 N+1이 된다. 화면(Thymeleaf)은
     *   지금 username을 쓰지 않지만, 같은 데이터를 한 번에 가져오는 것이라 화면 동작에는 영향이 없다.
     *   (참고: study/study_20260927_5.md "N+1 주의", study/study_1.md §16)
     */
    @EntityGraph(attributePaths = "user")
    List<Order> findByUserOrderByCreatedAtDesc(User user);

    /**
     * 모든 주문 목록을 최신순으로 조회 (관리자용)
     * SQL: SELECT * FROM orders ORDER BY created_at DESC
     *
     * @EntityGraph 사유는 위 findByUserOrderByCreatedAtDesc와 동일. 관리자 전체 목록은 여러 사용자의
     * 주문이 섞여 있어 fetch join 없이는 N+1이 사용자 수만큼 그대로 드러난다.
     */
    @EntityGraph(attributePaths = "user")
    List<Order> findAllByOrderByCreatedAtDesc();

    /**
     * 특정 사용자의 총 주문 수 카운트
     * SQL: SELECT COUNT(*) FROM orders WHERE user_id = ?
     */
    long countByUser(User user);

    /**
     * 특정 사용자의 특정 상태 주문 수 카운트 (대시보드 통계용)
     * SQL: SELECT COUNT(*) FROM orders WHERE user_id = ? AND status = ?
     */
    long countByUserAndStatus(User user, OrderStatus status);

    /**
     * 전체 주문 중 특정 상태 주문 수 카운트 (관리자 대시보드용)
     * SQL: SELECT COUNT(*) FROM orders WHERE status = ?
     */
    long countByStatus(OrderStatus status);

    /**
     * 주문 목록 검색 (관리자용 - 전체 사용자 대상)
     *
     * 왜 쿼리 메서드 이름 대신 @Query를 쓰는가:
     *   상품명/시작일/종료일/상태 4개 조건이 전부 "있으면 필터링, 없으면 무시"하는 선택적(optional) 조건이다.
     *   파생 쿼리 메서드(findByXxxAndYyy...)로는 "조건이 없을 수도 있다"를 표현할 수 없어서,
     *   파라미터가 null이면 그 조건을 건너뛰는 CASE 형태의 JPQL을 직접 작성했다.
     *   (만약 조건 조합이 더 늘어나면 Spring Data Specification으로 옮기는 게 낫다 — 지금은 조건이 2~3개라 과함)
     *
     * CONCAT('%', :productName, '%') : JPQL은 `LIKE %:param%` 문법을 지원하지 않아 CONCAT으로 와일드카드를 직접 조립.
     * LOWER(...) : 영문 상품명이 섞여 있을 경우 대소문자 구분 없이 검색되게 함.
     * status는 LIKE가 아니라 등호(=) 비교 - enum은 부분 일치 개념이 없는 정확한 값이기 때문.
     *
     * @EntityGraph 사유는 findAllByOrderByCreatedAtDesc와 동일 (user LAZY 연관관계 N+1 방지)
     */
    @EntityGraph(attributePaths = "user")
    @Query("SELECT o FROM Order o WHERE " +
            "(:productName IS NULL OR LOWER(o.productName) LIKE LOWER(CONCAT('%', :productName, '%'))) AND " +
            "(:startDateTime IS NULL OR o.createdAt >= :startDateTime) AND " +
            "(:endDateTime IS NULL OR o.createdAt <= :endDateTime) AND " +
            "(:status IS NULL OR o.status = :status) " +
            "ORDER BY o.createdAt DESC")
    List<Order> search(@Param("productName") String productName,
                        @Param("startDateTime") LocalDateTime startDateTime,
                        @Param("endDateTime") LocalDateTime endDateTime,
                        @Param("status") OrderStatus status);

    /**
     * 주문 목록 검색 (일반 사용자용 - 본인 주문만 대상)
     * 조건 처리 방식은 search()와 동일, user 조건만 추가됨
     */
    @EntityGraph(attributePaths = "user")
    @Query("SELECT o FROM Order o WHERE o.user = :user AND " +
            "(:productName IS NULL OR LOWER(o.productName) LIKE LOWER(CONCAT('%', :productName, '%'))) AND " +
            "(:startDateTime IS NULL OR o.createdAt >= :startDateTime) AND " +
            "(:endDateTime IS NULL OR o.createdAt <= :endDateTime) AND " +
            "(:status IS NULL OR o.status = :status) " +
            "ORDER BY o.createdAt DESC")
    List<Order> searchByUser(@Param("user") User user,
                              @Param("productName") String productName,
                              @Param("startDateTime") LocalDateTime startDateTime,
                              @Param("endDateTime") LocalDateTime endDateTime,
                              @Param("status") OrderStatus status);
}
