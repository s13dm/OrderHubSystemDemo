package demo.order_hub_system.order.dto;

import jakarta.validation.constraints.*;
import lombok.Data;
import java.math.BigDecimal;

/**
 * 주문 생성 요청 데이터를 담는 DTO
 *
 * 폼에서 입력된 데이터를 Controller가 받아서 Service에 전달할 때 사용
 * Bean Validation 어노테이션으로 입력값의 유효성을 자동 검사
 */
@Data
public class OrderCreateRequest {

    /**
     * @NotBlank : null, "", "  " 모두 거부
     * @Size(max) : 최대 길이 제한
     */
    @NotBlank(message = "상품명을 입력해주세요")
    @Size(max = 200, message = "상품명은 200자 이하여야 합니다")
    private String productName;

    /**
     * Integer 타입이므로 null 체크는 @NotNull 사용 (@NotBlank는 문자열 전용)
     * @Min(1) : 최솟값 1 이상 (0 또는 음수 수량 방지)
     */
    @NotNull(message = "수량을 입력해주세요")
    @Min(value = 1, message = "수량은 1 이상이어야 합니다")
    private Integer quantity;

    /**
     * @DecimalMin : BigDecimal/double에 대한 최솟값 검사
     *   "0.01" : 0원 이상, 즉 실제 금액이 있어야 함
     */
    @NotNull(message = "가격을 입력해주세요")
    @DecimalMin(value = "0.01", message = "가격은 0보다 커야 합니다")
    private BigDecimal price;

    // 비고는 선택 입력이므로 @NotBlank 없음
    // 단, 입력한 경우 최대 길이 제한
    @Size(max = 500, message = "비고는 500자 이하여야 합니다")
    private String orderNote;
}
