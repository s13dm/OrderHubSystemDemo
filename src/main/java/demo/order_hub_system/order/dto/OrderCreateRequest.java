package demo.order_hub_system.order.dto;

import jakarta.validation.constraints.*;
import lombok.Data;

/**
 * 주문 생성 요청 데이터를 담는 DTO
 *
 * 폼에서 입력된 데이터를 Controller가 받아서 Service에 전달할 때 사용
 * Bean Validation 어노테이션으로 입력값의 유효성을 자동 검사
 *
 * [보안] price 필드를 두지 않는 이유 (가격 조작/Parameter Tampering 방지):
 *   과거에는 이 DTO에 price 필드가 있었고, 폼에서 입력받은 값을 그대로
 *   Order.price에 저장했다. 그러면 사용자가 브라우저 개발자도구나 curl로
 *   HTML을 무시하고 임의의 price 값을 보낼 수 있어, 실제 상품 단가와
 *   무관하게 원하는 가격으로 주문을 생성할 수 있었다(가격 조작 취약점).
 *
 *   "가격"은 서버가 가진 Product 엔티티만이 신뢰할 수 있는 원천(source of truth)이어야
 *   한다. 그래서 가격 관련 입력 자체를 DTO에서 제거했고, OrderService.create()가
 *   항상 productService.getProduct(productId).getPrice()를 사용하도록 강제한다.
 *   → 클라이언트가 무엇을 보내든 주문 가격은 서버가 정한 값으로만 계산된다.
 *   (자세한 내용: study/study_4.md "가격 조작(Price Tampering) 취약점" 참고)
 */
@Data
public class OrderCreateRequest {

    /**
     * 주문할 상품의 id (등록된 상품 중에서 선택)
     * 재고 관리 도입 이후 상품명을 직접 입력하지 않고, 실재하는 Product를 선택하도록 변경
     */
    @NotNull(message = "상품을 선택해주세요")
    private Long productId;

    /**
     * Integer 타입이므로 null 체크는 @NotNull 사용 (@NotBlank는 문자열 전용)
     * @Min(1) : 최솟값 1 이상 (0 또는 음수 수량 방지)
     */
    @NotNull(message = "수량을 입력해주세요")
    @Min(value = 1, message = "수량은 1 이상이어야 합니다")
    private Integer quantity;

    // 비고는 선택 입력이므로 @NotBlank 없음
    // 단, 입력한 경우 최대 길이 제한
    @Size(max = 500, message = "비고는 500자 이하여야 합니다")
    private String orderNote;
}
