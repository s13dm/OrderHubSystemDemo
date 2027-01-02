package demo.order_hub_system.order.service;

import demo.order_hub_system.common.metrics.BusinessMetrics;
import demo.order_hub_system.common.exception.ResourceNotFoundException;
import demo.order_hub_system.order.dto.OrderCreateRequest;
import demo.order_hub_system.order.dto.OrderDetail;
import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.order.entity.OrderStatusHistory;
import demo.order_hub_system.order.repository.OrderRepository;
import demo.order_hub_system.order.repository.OrderStatusHistoryRepository;
import demo.order_hub_system.product.entity.Product;
import demo.order_hub_system.product.service.ProductService;
import demo.order_hub_system.user.entity.User;
import demo.order_hub_system.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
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
    private final ProductService productService; // 재고 차감/복구 연동
    private final BusinessMetrics businessMetrics; // observability-metrics-20261226: 업무 지표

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
        if (isAdmin(user)) {
            return orderRepository.findAllByOrderByCreatedAtDesc();
        }
        return orderRepository.findByUserOrderByCreatedAtDesc(user);
    }

    /**
     * 주문 목록 검색 (권한에 따라 범위 다름 + 상품명/주문일 기간/상태 필터)
     *
     * 수정 전 문제: 주문 목록 화면(/orders)이 getOrdersForUser()로 전체 목록만 보여줬다.
     *   주문이 쌓일수록 원하는 주문을 찾으려면 브라우저 Ctrl+F에 의존해야 했다.
     * 수정 내용: 상품명(부분 일치) + 주문일 기간(시작일~종료일) + 상태로 좁혀볼 수 있게
     *   검색 메서드를 추가했다. 세 조건은 서로 독립적이라 일부만 넣거나 전부 넣거나
     *   전부 비워서(= getOrdersForUser()와 동일한 결과) 호출할 수 있다.
     *
     * LocalDate → LocalDateTime 변환:
     *   화면의 날짜 입력(<input type="date">)은 "일" 단위(LocalDate)지만 Order.createdAt은
     *   시각까지 포함한 LocalDateTime이다. "종료일 하루 전체"를 포함하려면 그날 00:00:00이 아니라
     *   23:59:59.999...까지 잡아야 하므로 LocalTime.MAX를 붙인다.
     *
     * @param productName 상품명 검색어 (부분 일치, null/빈 문자열이면 조건 미적용)
     * @param startDate   주문일 검색 시작일 (null이면 하한 없음)
     * @param endDate     주문일 검색 종료일 (null이면 상한 없음, 해당 날짜 23:59:59까지 포함)
     * @param status      주문 상태 (null이면 전체 상태)
     * (참고: study/study_order-list-search-by-name-and-date-range.md)
     */
    public List<Order> searchOrdersForUser(String username, String productName,
                                            LocalDate startDate, LocalDate endDate, OrderStatus status) {
        User user = findUser(username);
        String keyword = (productName == null || productName.isBlank()) ? null : productName.trim();
        LocalDateTime startDateTime = startDate != null ? startDate.atStartOfDay() : null;
        LocalDateTime endDateTime = endDate != null ? endDate.atTime(LocalTime.MAX) : null;

        if (isAdmin(user)) {
            return orderRepository.search(keyword, startDateTime, endDateTime, status);
        }
        return orderRepository.searchByUser(user, keyword, startDateTime, endDateTime, status);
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
        Order order = findOrder(id);
        validateOrderAccess(order, user);
        return order;
    }

    @Transactional(readOnly = true)
    public OrderDetail getOrderDetail(Long id, String username) {
        Order order = getOrder(id, username);
        List<OrderStatusHistory> statusHistory =
                orderStatusHistoryRepository.findByOrderOrderByChangedAtDesc(order);
        return new OrderDetail(order, statusHistory);
    }

    /**
     * 새 주문 생성
     *
     * @Transactional : DB 저장 + 재고 차감을 하나의 트랜잭션으로 묶음
     *   - 재고 부족(IllegalStateException) 시 주문 저장까지 함께 롤백됨
     *
     * 처리 순서:
     *   1. 상품 조회
     *   2. 재고 차감 (ProductService, 부족하면 여기서 예외 발생 → 이후 코드 실행 안 됨)
     *   3. 주문 엔티티 저장 (상품명/가격은 주문 시점 스냅샷으로 복사)
     *   4. 상태 변경 이력 기록
     *
     * [보안] 가격은 반드시 product.getPrice()에서 가져온다 (요청 DTO에서 받지 않음):
     *   과거에는 OrderCreateRequest.price(클라이언트 입력값)를 그대로 저장했는데,
     *   이러면 브라우저 폼 대신 curl 등으로 임의의 price를 보내 실제 단가와 무관하게
     *   원하는 금액으로 주문을 생성할 수 있었다(가격 조작 취약점).
     *   "얼마인지"는 서버가 가진 Product가 유일한 신뢰 원천(source of truth)이어야
     *   하므로, 사용자 입력은 "무엇을 얼마나"(productId, quantity)까지만 받고
     *   가격 자체는 항상 서버에서 다시 조회해 사용한다.
     *   (자세한 내용: study/study_4.md "가격 조작(Price Tampering) 취약점" 참고)
     *
     * @return 저장된 Order 엔티티 (id가 채워진 상태)
     */
    @Transactional
    public Order create(OrderCreateRequest req, String username) {
        User user = findUser(username);
        Product product = productService.getProduct(req.getProductId());

        // 재고 차감 먼저 시도 - 재고가 부족하면 IllegalStateException이 발생하고
        // @Transactional에 의해 여기까지의 변경사항(재고 차감 포함)이 모두 롤백됨
        productService.decreaseStock(product.getId(), req.getQuantity());

        // Builder 패턴으로 Order 엔티티 생성
        // status는 @PrePersist에서 PENDING으로 자동 설정되지만 명시적으로도 지정
        Order order = Order.builder()
                .user(user)
                .product(product)
                .productName(product.getName()) // 주문 시점 상품명 스냅샷
                .quantity(req.getQuantity())
                .price(product.getPrice()) // 주문 시점 상품 단가 스냅샷 (클라이언트 입력 아님)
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
     * 수정 전 문제: cancel()은 COMPLETED 주문의 취소를 막지만(상태 머신의 종료 상태 보호),
     *   관리자용 임의 상태 변경인 이 메서드에는 같은 제약이 없었다. 그래서 관리자가
     *   COMPLETED 주문을 PROCESSING으로, CANCELLED 주문을 COMPLETED로 되돌리는 등
     *   "끝난 주문"을 다시 살릴 수 있었다. 완료/취소는 배송·재고·정산이 끝났다는 뜻이라
     *   되돌리면 이미 쌓인 이력·재고 변동과 어긋난다.
     * 수정 내용: 변경 전 상태가 종료 상태(COMPLETED, CANCELLED)이면서 실제로 다른 상태로
     *   바꾸려는 경우에만 거부한다. 같은 상태를 다시 선택하는 것(no-op)은 그대로 허용한다
     *   (아래에서 previousStatus != status일 때만 이력을 기록하는 것과 같은 이유).
     *   (참고: result/HANDOVER.md 9장 "주문 상태 머신과 허용 상태 전이 명시")
     *
     * @throws AccessDeniedException 관리자가 아닌 경우
     * @throws IllegalStateException 이미 종료(COMPLETED/CANCELLED)된 주문을 다른 상태로 바꾸려는 경우
     */
    @Transactional
    public void updateStatus(Long id, OrderStatus status, String username) {
        User user = findUser(username);
        if (!isAdmin(user)) {
            throw new AccessDeniedException("관리자만 상태를 변경할 수 있습니다");
        }
        Order order = findOrderForUpdate(id);

        OrderStatus previousStatus = order.getStatus();

        // 전이표(OrderStatus)에 없는 변경이면 거부 — 종료 상태 변경뿐 아니라 PROCESSING → PENDING 같은 되돌리기도 막는다
        // (브랜치: order-status-state-machine-20261219, 수정 전엔 종료 상태만 검사)
        validateTransition(previousStatus, status);
        if (previousStatus != status) {
            rejectIfPaymentPending(id);
        }

        // setter 호출만 해도 트랜잭션 종료 시 자동으로 UPDATE 실행 (변경 감지)
        order.setStatus(status);

        // 실제로 상태가 바뀐 경우에만 이력 기록 (동일 상태를 다시 선택한 경우는 기록하지 않음)
        if (previousStatus != status) {
            recordStatusHistory(order, previousStatus, status, user);

            // 관리자가 상태를 CANCELLED로 변경한 경우에도 취소와 동일하게 재고를 복구
            if (status == OrderStatus.CANCELLED) {
                productService.increaseStock(order.getProduct().getId(), order.getQuantity());
            }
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
        Order order = findOrderForUpdate(id);
        validateOrderAccess(order, user);

        if (order.getStatus() == OrderStatus.CANCELLED) {
            throw new IllegalStateException("이미 취소된 주문입니다");
        }
        // 완료된 주문은 취소 불가
        if (order.getStatus() == OrderStatus.COMPLETED) {
            throw new IllegalStateException("완료된 주문은 취소할 수 없습니다");
        }

        OrderStatus previousStatus = order.getStatus();
        validateTransition(previousStatus, OrderStatus.CANCELLED); // 위 개별 메시지 이후, 전이표를 최종 기준으로 한 번 더 확인
        rejectIfPaymentPending(id);
        order.setStatus(OrderStatus.CANCELLED); // 변경 감지로 UPDATE 자동 실행
        recordStatusHistory(order, previousStatus, OrderStatus.CANCELLED, user);

        // 취소된 주문의 수량만큼 재고 복구
        productService.increaseStock(order.getProduct().getId(), order.getQuantity());
    }

    /**
     * 결제 기한이 지난 주문 한 건을 시스템 권한으로 취소한다.
     * order-expiry-20261226: 행을 잠근 뒤 상태를 다시 확인하므로, 그 사이 결제·취소됐거나
     * 다른 서버가 먼저 처리한 주문은 건너뛴다.
     *
     * @return 이 호출이 취소했으면 true
     */
    @Transactional
    public boolean expire(Long id, LocalDateTime cutoff) {
        Order order = findOrderForUpdate(id);
        if (order.getStatus() != OrderStatus.PENDING || !order.getCreatedAt().isBefore(cutoff)) {
            return false;
        }
        // payment-gateway-failure-20261227: 후보를 고른 뒤에 결제가 시작됐을 수 있다
        if (hasPendingPayment(id)) {
            return false;
        }
        order.setStatus(OrderStatus.CANCELLED);
        recordStatusHistory(order, OrderStatus.PENDING, OrderStatus.CANCELLED, null);
        productService.increaseStock(order.getProduct().getId(), order.getQuantity());
        businessMetrics.orderExpired();
        return true;
    }

    /**
     * 결제 승인 후 주문을 완료 처리 (PaymentService가 호출)
     *
     * 상태 전이 자체는 OrderService가 책임진다 - "주문 상태를 누가 어떻게 바꿀 수 있는가"라는
     * 규칙이 updateStatus()/cancel()처럼 이 클래스 한 곳에 모여 있어야, 나중에 전이 규칙이
     * 바뀌어도(예: 허용 상태 전이 명시 - 백엔드 로드맵 2번) 고칠 곳이 한 곳으로 유지된다.
     * PaymentService는 "결제가 승인됐다"는 사실만 전달하고, 그걸로 주문을 어떻게 바꿀지는
     * 여기서 결정한다 (의존 방향: payment → order, 반대가 아님).
     *
     * 이미 COMPLETED인 주문이면 아무것도 하지 않고 조용히 리턴한다:
     *   PaymentService.approve()가 같은 idempotencyKey로 재시도된 요청에 대해 기존 Payment를
     *   그대로 반환할 때는 이 메서드를 다시 호출하지 않지만, 혹시라도 재진입하더라도
     *   상태 변경 이력에 "COMPLETED → COMPLETED" 같은 의미 없는 기록이 중복으로 쌓이지 않게
     *   방어적으로 멱등하게 만들어 둔다.
     *
     * @param order 결제가 승인된 주문
     * @param actor 결제를 승인한 사용자 (상태 변경 이력에 "누가"로 기록됨)
     */
    @Transactional
    public void completeAfterPayment(Order order, User actor) {
        if (order.getStatus() == OrderStatus.COMPLETED) {
            return;
        }
        // 수정 전엔 취소된 주문도 COMPLETED로 바꿀 수 있었다. 안쪽 트랜잭션에서 새로 읽은 주문이
        // 그 사이 취소됐을 수 있으므로(결제와 취소의 경합) 여기서 전이표로 막는다 (브랜치: order-status-state-machine-20261219)
        if (order.getStatus() == OrderStatus.CANCELLED) {
            throw new IllegalStateException("이미 취소된 주문입니다");
        }
        OrderStatus previousStatus = order.getStatus();
        validateTransition(previousStatus, OrderStatus.COMPLETED);
        order.setStatus(OrderStatus.COMPLETED); // 변경 감지로 UPDATE 자동 실행
        recordStatusHistory(order, previousStatus, OrderStatus.COMPLETED, actor);
    }

    /**
     * 상태 변경 이력 저장 헬퍼
     *
     * create/updateStatus/cancel 3곳에서 공통으로 사용
     *
     * @param order      대상 주문
     * @param fromStatus 변경 전 상태 (최초 생성 시에는 null)
     * @param toStatus   변경 후 상태
     * @param changedBy  이 변경을 수행한 사용자 (시스템 처리면 null)
     */
    private void recordStatusHistory(Order order, OrderStatus fromStatus, OrderStatus toStatus, User changedBy) {
        OrderStatusHistory history = OrderStatusHistory.builder()
                .order(order)
                .fromStatus(fromStatus)
                .toStatus(toStatus)
                .changedBy(changedBy)
                .build();
        orderStatusHistoryRepository.save(history);
        businessMetrics.orderStatusChanged(fromStatus, toStatus); // observability-metrics-20261226: 이력이 남는 곳 = 상태가 바뀌는 곳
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
        if (isAdmin(user)) {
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
                .orElseThrow(() -> new ResourceNotFoundException("사용자를 찾을 수 없습니다"));
    }

    private Order findOrder(Long id) {
        return orderRepository.findById(id)
                // 수정 전: IllegalArgumentException → API에서 400과 구분되지 않음. 수정 후: ResourceNotFoundException → 404
                // (IllegalArgumentException의 하위 타입이라 기존 catch/테스트는 그대로 동작) (참고: study/study_20260927_2.md "에러 응답을 어떻게 설계할까")
                .orElseThrow(() -> new ResourceNotFoundException("주문을 찾을 수 없습니다"));
    }

    // payment-concurrency-hardening-20261226: 상태를 바꿀 때는 행을 잠그고 읽는다 (결제와의 경합 방지)
    private Order findOrderForUpdate(Long id) {
        return orderRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("주문을 찾을 수 없습니다"));
    }

    // payment-gateway-failure-20261227: 돈이 빠졌을 수 있는 주문은 결과가 확정될 때까지 건드리지 않는다
    private void rejectIfPaymentPending(Long orderId) {
        if (hasPendingPayment(orderId)) {
            throw new IllegalStateException("결제 결과를 확인 중인 주문은 상태를 변경할 수 없습니다");
        }
    }

    private boolean hasPendingPayment(Long orderId) {
        return !orderRepository.findPendingPaymentsForUpdate(orderId).isEmpty();
    }

    private void validateOrderAccess(Order order, User user) {
        if (!isAdmin(user) && !order.getUser().getId().equals(user.getId())) {
            throw new AccessDeniedException("접근 권한이 없습니다");
        }
    }

    private boolean isAdmin(User user) {
        return user.getRole() == User.Role.ADMIN;
    }

    /**
     * 상태 전이 검사 — 허용 여부는 OrderStatus의 전이표가 결정하고, 여기서는 예외 메시지만 만든다.
     * 종료 상태에서 나가려는 경우와 "되돌리기"를 메시지로 구분해 관리자가 이유를 알 수 있게 한다.
     * (브랜치: order-status-state-machine-20261219 — 기존 isTerminal() 헬퍼를 전이표로 일반화)
     */
    private void validateTransition(OrderStatus from, OrderStatus to) {
        if (from.canTransitionTo(to)) {
            return;
        }
        if (from.isTerminal()) {
            throw new IllegalStateException("완료 또는 취소된 주문은 상태를 변경할 수 없습니다");
        }
        throw new IllegalStateException(from.getLabel() + " 상태에서 " + to.getLabel() + " 상태로 변경할 수 없습니다");
    }
}
