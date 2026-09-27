package demo.order_hub_system.order.dto;

import demo.order_hub_system.order.entity.Order;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * API 응답용 주문 정보 — 목록/생성 응답에 공통으로 쓴다 (명세: result/api-spec.md 6장 OrderResponse)
 *
 * Order 엔티티를 그대로 반환하지 않는 이유:
 *   Order.user/product는 LAZY 연관관계라 트랜잭션 밖에서 접근하면 LazyInitializationException이 나고,
 *   User 전체를 직렬화하면 password 해시까지 노출된다. 서비스의 트랜잭션 안에서 필요한 값만 꺼내 담는다.
 *   (개념: study/study_20260927_2.md "DTO 분리")
 *
 * productName/price는 "주문 시점 스냅샷"이다: Order 엔티티 필드에 이미 복사되어 저장되어 있으므로
 * (재고 관리 도입 시 결정, study_2.md 스냅샷 패턴) product를 다시 조회하지 않고 그대로 옮겨 담으면 된다.
 * → product는 order.getProduct().getId()만 쓰는데, FK로 채워진 프록시의 id 조회는 추가 쿼리를 만들지 않는다
 *   (Hibernate는 지연 로딩 프록시의 식별자를 초기화 없이도 알고 있다).
 *
 * user는 다르다: username은 FK 컬럼이 아니라 User 엔티티의 일반 컬럼이라 실제 로딩이 필요하다.
 * 목록처럼 여러 Order를 한 번에 변환할 때 이 접근이 주문마다 쿼리를 만들면 N+1이 되므로,
 * 이 DTO를 쓰는 조회 메서드는 반드시 user를 fetch join(@EntityGraph)해 둔다
 * (OrderRepository, 참고: study/study_20260927_5.md "N+1 주의").
 */
public record OrderResponse(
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
        LocalDateTime updatedAt) {

    public static OrderResponse from(Order order) {
        return new OrderResponse(
                order.getId(),
                order.getUser().getUsername(),
                order.getProduct().getId(),
                order.getProductName(),
                order.getQuantity(),
                order.getPrice(),
                order.getTotalPrice(),
                order.getStatus().name(),
                order.getStatus().getLabel(),
                order.getOrderNote(),
                order.getCreatedAt(),
                order.getUpdatedAt());
    }
}
