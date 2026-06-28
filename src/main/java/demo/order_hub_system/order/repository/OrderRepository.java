package demo.order_hub_system.order.repository;

import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.user.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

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
     * 특정 사용자의 주문 목록을 최신순으로 조회
     * SQL: SELECT * FROM orders WHERE user_id = ? ORDER BY created_at DESC
     */
    List<Order> findByUserOrderByCreatedAtDesc(User user);

    /**
     * 모든 주문 목록을 최신순으로 조회 (관리자용)
     * SQL: SELECT * FROM orders ORDER BY created_at DESC
     */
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
}
