package demo.order_hub_system.order.service;

import demo.order_hub_system.order.dto.OrderCreateRequest;
import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.order.entity.OrderStatusHistory;
import demo.order_hub_system.order.repository.OrderRepository;
import demo.order_hub_system.order.repository.OrderStatusHistoryRepository;
import demo.order_hub_system.user.entity.User;
import demo.order_hub_system.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/**
 * 주문 관련 비즈니스 로직을 담당하는 서비스 클래스
 *
 * 핵심 역할:
 *   1. 권한 분기 - ADMIN은 전체 주문 접근, USER는 본인 주문만
 *   2. 주문 생성/조회/상태변경/취소 비즈니스 로직
 *   3. 대시보드용 통계 데이터 집계
 */
@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orderRepository;
    private final UserRepository userRepository; // username → User 엔티티 변환에 필요
    private final OrderStatusHistoryRepository orderStatusHistoryRepository; // 상태 변경 이력 기록용

    /**
     * 주문 목록 조회 (권한에 따라 범위 다름)
     *
     * ADMIN → 전체 주문 (모든 사용자 주문)
     * USER  → 본인 주문만
     *
     * @param username 현재 로그인한 사용자명 (SecurityContext에서 추출)
     */
    public List<Order> getOrdersForUser(String username) {
        User user = findUser(username);
        if (user.getRole() == User.Role.ADMIN) {
            return orderRepository.findAllByOrderByCreatedAtDesc();
        }
        return orderRepository.findByUserOrderByCreatedAtDesc(user);
    }

    /**
     * 주문 단건 조회 + 권한 검사
     *
     * 일반 유저가 타인의 주문 ID를 URL로 직접 접근하는 것을 방지
     * ADMIN은 모든 주문 조회 가능
     *
     * @throws AccessDeniedException 타인의 주문에 접근 시도 시
     */
    public Order getOrder(Long id, String username) {
        User user = findUser(username);
        Order order = orderRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("주문을 찾을 수 없습니다"));

        // ADMIN이 아니면서 자신의 주문이 아닌 경우 접근 거부
        if (user.getRole() != User.Role.ADMIN && !order.getUser().getId().equals(user.getId())) {
            throw new AccessDeniedException("접근 권한이 없습니다");
        }
        return order;
    }

    /**
     * 새 주문 생성
     *
     * @Transactional : DB 저장을 트랜잭션으로 묶음
     *   - orderRepository.save() 실행 중 예외 발생 시 롤백
     *
     * @return 저장된 Order 엔티티 (id가 채워진 상태)
     */
    @Transactional
    public Order create(OrderCreateRequest req, String username) {
        User user = findUser(username);

        // Builder 패턴으로 Order 엔티티 생성
        // status는 @PrePersist에서 PENDING으로 자동 설정되지만 명시적으로도 지정
        Order order = Order.builder()
                .user(user)
                .productName(req.getProductName())
                .quantity(req.getQuantity())
                .price(req.getPrice())
                .orderNote(req.getOrderNote())
                .status(OrderStatus.PENDING)
                .build();

        Order saved = orderRepository.save(order); // INSERT 실행, id 자동 채워짐

        // 주문 생성도 "상태 변경 이력"의 첫 기록으로 남김 (이전 상태 없음 → fromStatus null)
        recordStatusHistory(saved, null, OrderStatus.PENDING, user);

        return saved;
    }

    /**
     * 주문 상태 변경 (관리자 전용)
     *
     * @Transactional 없이도 동작하는 이유:
     *   - JPA의 변경 감지(Dirty Checking) 기능
     *   - 트랜잭션 범위 내에서 엔티티의 필드가 변경되면 commit 시 자동으로 UPDATE 쿼리 실행
     *   → 실제로는 @Transactional 을 붙여야 변경 감지가 작동함
     *
     * @throws AccessDeniedException 관리자가 아닌 경우
     */
    @Transactional
    public void updateStatus(Long id, OrderStatus status, String username) {
        User user = findUser(username);
        if (user.getRole() != User.Role.ADMIN) {
            throw new AccessDeniedException("관리자만 상태를 변경할 수 있습니다");
        }
        Order order = orderRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("주문을 찾을 수 없습니다"));

        OrderStatus previousStatus = order.getStatus();

        // setter 호출만 해도 트랜잭션 종료 시 자동으로 UPDATE 실행 (변경 감지)
        order.setStatus(status);

        // 실제로 상태가 바뀐 경우에만 이력 기록 (동일 상태를 다시 선택한 경우는 기록하지 않음)
        if (previousStatus != status) {
            recordStatusHistory(order, previousStatus, status, user);
        }
    }

    /**
     * 주문 취소
     *
     * 취소 가능 조건:
     *   - 본인 주문이거나 ADMIN
     *   - COMPLETED 상태가 아닐 것
     *
     * @throws AccessDeniedException 타인의 주문 취소 시도 시
     * @throws IllegalStateException COMPLETED 주문 취소 시도 시
     */
    @Transactional
    public void cancel(Long id, String username) {
        User user = findUser(username);
        Order order = orderRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("주문을 찾을 수 없습니다"));

        // 권한 검사: ADMIN이 아니면서 본인 주문이 아닌 경우
        if (user.getRole() != User.Role.ADMIN && !order.getUser().getId().equals(user.getId())) {
            throw new AccessDeniedException("접근 권한이 없습니다");
        }
        // 완료된 주문은 취소 불가
        if (order.getStatus() == OrderStatus.COMPLETED) {
            throw new IllegalStateException("완료된 주문은 취소할 수 없습니다");
        }

        OrderStatus previousStatus = order.getStatus();
        order.setStatus(OrderStatus.CANCELLED); // 변경 감지로 UPDATE 자동 실행
        recordStatusHistory(order, previousStatus, OrderStatus.CANCELLED, user);
    }

    /**
     * 주문 상태 변경 이력 조회 (권한 검사 포함)
     *
     * getOrder()를 재사용하여 "본인 주문이거나 ADMIN"인지 먼저 검증한 뒤 이력을 조회
     * 주문 상세 페이지에서 변경 타임라인(누가/언제/어떤 상태로)을 보여줄 때 사용
     */
    public List<OrderStatusHistory> getStatusHistory(Long id, String username) {
        Order order = getOrder(id, username); // 내부에서 권한 검사까지 수행됨
        return orderStatusHistoryRepository.findByOrderOrderByChangedAtDesc(order);
    }

    /**
     * 상태 변경 이력 저장 헬퍼
     *
     * create/updateStatus/cancel 3곳에서 공통으로 사용
     *
     * @param order      대상 주문
     * @param fromStatus 변경 전 상태 (최초 생성 시에는 null)
     * @param toStatus   변경 후 상태
     * @param changedBy  이 변경을 수행한 사용자
     */
    private void recordStatusHistory(Order order, OrderStatus fromStatus, OrderStatus toStatus, User changedBy) {
        OrderStatusHistory history = OrderStatusHistory.builder()
                .order(order)
                .fromStatus(fromStatus)
                .toStatus(toStatus)
                .changedBy(changedBy)
                .build();
        orderStatusHistoryRepository.save(history);
    }

    /**
     * 대시보드용 주문 통계 집계
     *
     * Map<String, Long> 반환:
     *   - key: "total", "pending", "processing", "completed", "cancelled"
     *   - value: 각 상태별 주문 수
     *
     * Map.of() : Java 9+ 불변 맵 생성 (최대 10개 항목)
     */
    public Map<String, Long> getStats(String username) {
        User user = findUser(username);

        // 관리자: 전체 주문 통계
        if (user.getRole() == User.Role.ADMIN) {
            return Map.of(
                "total",      orderRepository.count(),                                  // JpaRepository 기본 메서드
                "pending",    orderRepository.countByStatus(OrderStatus.PENDING),
                "processing", orderRepository.countByStatus(OrderStatus.PROCESSING),
                "completed",  orderRepository.countByStatus(OrderStatus.COMPLETED),
                "cancelled",  orderRepository.countByStatus(OrderStatus.CANCELLED)
            );
        }

        // 일반 유저: 본인 주문 통계만
        return Map.of(
            "total",      orderRepository.countByUser(user),
            "pending",    orderRepository.countByUserAndStatus(user, OrderStatus.PENDING),
            "processing", orderRepository.countByUserAndStatus(user, OrderStatus.PROCESSING),
            "completed",  orderRepository.countByUserAndStatus(user, OrderStatus.COMPLETED),
            "cancelled",  orderRepository.countByUserAndStatus(user, OrderStatus.CANCELLED)
        );
    }

    /**
     * username으로 User 엔티티를 조회하는 내부 헬퍼 메서드
     * 여러 메서드에서 반복 사용되므로 private으로 추출
     *
     * SecurityContext의 username은 실제 DB에 있는 값이므로
     * 정상적인 경우라면 예외가 발생하지 않음
     */
    private User findUser(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new IllegalArgumentException("사용자를 찾을 수 없습니다"));
    }
}
