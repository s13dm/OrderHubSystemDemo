package demo.order_hub_system.order.dto;

import demo.order_hub_system.order.entity.OrderStatusHistory;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * API 응답용 주문 상세 정보 — OrderResponse의 모든 필드 + 상태 변경 이력 (명세: result/api-spec.md 6장 OrderDetailResponse)
 *
 * OrderService.getOrderDetail()이 반환하는 OrderDetail(order, statusHistory) record를 그대로 감싸는 대신
 * 별도 응답 DTO를 두는 이유: OrderDetail은 엔티티(Order, OrderStatusHistory)를 담고 있어 API 응답으로 직접
 * 쓰면 다시 LAZY/내부 필드 문제가 생긴다. from(OrderDetail)에서 각각을 응답 전용 타입으로 변환한다.
 *
 * OrderResponse의 필드를 그대로 나열한 이유(상속/합성 대신):
 *   record는 상속이 안 되고, 필드를 감싸면(OrderResponse order) JSON이 중첩되어 클라이언트가 두 응답 형태
 *   (OrderResponse, OrderDetailResponse)를 다르게 다뤄야 한다. 평평한 구조를 유지해 목록/상세 응답의
 *   모양을 통일했다 (명세에도 "OrderResponse의 모든 필드 + statusHistory"로 정의되어 있다).
 */
public record OrderDetailResponse(
        Long id,
        String username,
        Long productId,
        String productName,
        Integer quantity,
        BigDecimal price,
        BigDecimal totalPrice,
        String status,
        String statusLabel,
        String orderNote,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        List<StatusHistoryEntry> statusHistory) {

    /** fromStatus가 null이면 "최초 생성"(주문 생성도 이력의 첫 기록으로 남긴다 - study_1.md §13-1) */
    public record StatusHistoryEntry(
            String fromStatus, String fromStatusLabel,
            String toStatus, String toStatusLabel,
            String changedBy, LocalDateTime changedAt) {
    }

    public static OrderDetailResponse from(demo.order_hub_system.order.dto.OrderDetail detail) {
        OrderResponse base = OrderResponse.from(detail.order());
        List<StatusHistoryEntry> history = detail.statusHistory().stream()
                .map(OrderDetailResponse::toEntry)
                .toList();
        return new OrderDetailResponse(
                base.id(), base.username(), base.productId(), base.productName(),
                base.quantity(), base.price(), base.totalPrice(), base.status(), base.statusLabel(),
                base.orderNote(), base.createdAt(), base.updatedAt(), history);
    }

    private static StatusHistoryEntry toEntry(OrderStatusHistory h) {
        return new StatusHistoryEntry(
                h.getFromStatus() == null ? null : h.getFromStatus().name(),
                h.getFromStatus() == null ? null : h.getFromStatus().getLabel(),
                h.getToStatus().name(),
                h.getToStatus().getLabel(),
                h.getChangedBy() == null ? null : h.getChangedBy().getUsername(), // order-expiry-20261226: 시스템 처리는 null
                h.getChangedAt());
    }
}
