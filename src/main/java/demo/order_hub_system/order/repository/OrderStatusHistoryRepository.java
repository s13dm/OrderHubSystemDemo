package demo.order_hub_system.order.repository;

import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.order.entity.OrderStatusHistory;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/**
 * 주문 상태 변경 이력 DB 접근을 담당하는 Repository 인터페이스
 */
public interface OrderStatusHistoryRepository extends JpaRepository<OrderStatusHistory, Long> {

    /**
     * 특정 주문의 상태 변경 이력을 최신순으로 조회 (상세 페이지 타임라인용)
     * SQL: SELECT * FROM order_status_history WHERE order_id = ? ORDER BY changed_at DESC
     *
     * N+1 문제와 해결 (@EntityGraph):
     *   - order/detail.html에서 이 목록을 th:each로 돌면서 매 항목마다 h.changedBy.username을 찍음
     *   - changedBy는 @ManyToOne(fetch = LAZY)라서, 원래대로면
     *     "이력 목록 조회(1번)" + "이력에 등장하는 서로 다른 사용자 수만큼(N번)" 쿼리가 추가로 나감 (N+1)
     *   - @EntityGraph(attributePaths = "changedBy")를 붙이면, Spring Data JPA가
     *     이 메서드 호출 시 changedBy까지 한 번의 JOIN으로 즉시 함께 가져오도록 쿼리를 바꿔줌
     *     (엔티티 자체의 fetch = LAZY 설정은 그대로 유지한 채, 이 메서드 호출 "이번 한 번만" EAGER처럼 동작)
     *
     * 검증: OrderStatusHistoryNPlusOneTest 참고
     * (참고: study/study_2.md의 "N+1 문제와 해결 전략" 섹션)
     */
    @EntityGraph(attributePaths = "changedBy")
    List<OrderStatusHistory> findByOrderOrderByChangedAtDesc(Order order);

    /**
     * 위와 완전히 동일한 결과를 JPQL의 JOIN FETCH로 구현한 버전 (비교 학습용)
     *
     * @EntityGraph vs JOIN FETCH:
     *   - @EntityGraph: 메서드 이름 기반 쿼리(Query Method)에도 어노테이션 하나로 적용 가능, 코드가 짧음
     *   - JOIN FETCH: JPQL을 직접 쓰므로 무엇을 함께 가져오는지 쿼리 자체에서 명시적으로 드러남,
     *                 정렬/조건이 복잡해질수록 명확성이 유리해짐
     *   - 실행되는 SQL은 사실상 동일 (둘 다 changedBy를 JOIN해서 한 번에 가져옴)
     *
     * SQL: SELECT h.*, u.* FROM order_status_history h
     *      JOIN users u ON h.changed_by = u.id
     *      WHERE h.order_id = ? ORDER BY h.changed_at DESC
     */
    // order-expiry-20261226: 시스템 이력(changedBy 없음)이 빠지지 않도록 LEFT JOIN
    @Query("SELECT h FROM OrderStatusHistory h LEFT JOIN FETCH h.changedBy WHERE h.order = :order ORDER BY h.changedAt DESC")
    List<OrderStatusHistory> findByOrderWithChangedByOrderByChangedAtDesc(@Param("order") Order order);
}
