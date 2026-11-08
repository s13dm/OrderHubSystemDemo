package demo.order_hub_system.product.dto;

import demo.order_hub_system.product.entity.Product;

import java.math.BigDecimal;

/**
 * API 응답용 상품 정보 — { "id", "name", "price", "stockQuantity" }
 *
 * Product 엔티티를 그대로 JSON으로 반환하지 않는 이유:
 *   엔티티에는 version(낙관적 락용 내부 값), createdAt/updatedAt 같은 API 사용자가 알 필요 없는 필드가 있고,
 *   엔티티 구조가 바뀔 때마다 API 응답이 함께 바뀌어 API 클라이언트가 깨질 수 있다.
 *   응답에 보낼 필드만 담은 전용 DTO를 두면 "무엇을 노출하는가"가 코드에 명시된다.
 *   (Order처럼 LAZY 연관관계가 있는 엔티티는 직렬화 오류까지 생기므로 DTO 분리가 더 중요해진다)
 *   (명세: result/api-spec.md 6장 ProductResponse / 개념: study/study_20260927_2.md "DTO 분리")
 *
 * price가 BigDecimal인 이유: 금액은 부동소수점 오차가 없는 BigDecimal로 다룬다 (study_1.md "BigDecimal을 쓰는 이유").
 * JSON에서는 number로 내려가며, 금액 계산은 서버가 하고 클라이언트는 표시만 한다.
 */
public record ProductResponse(Long id, String name, BigDecimal price, Integer stockQuantity) {

    public static ProductResponse from(Product product) {
        return new ProductResponse(product.getId(), product.getName(), product.getPrice(), product.getStockQuantity());
    }
}
