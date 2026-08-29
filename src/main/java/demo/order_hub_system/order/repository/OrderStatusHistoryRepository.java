package demo.order_hub_system.order.repository;

import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.order.entity.OrderStatusHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/**
 * 주문 상태 변경 이력 DB 접근을 담당하는 Repository 인터페이스
 */
public interface OrderStatusHistoryRepository extends JpaRepository<OrderStatusHistory, Long> {

    /**
     * 특정 주문의 상태 변경 이력을 최신순으로 조회 (상세 페이지 타임라인용)
     * SQL: SELECT * FROM order_status_history WHERE order_id = ? ORDER BY changed_at DESC
     */
    List<OrderStatusHistory> findByOrderOrderByChangedAtDesc(Order order);
}
