package demo.order_hub_system.product.dto;

import jakarta.validation.constraints.*;
import lombok.Data;
import java.math.BigDecimal;

/**
 * 상품 등록 요청 데이터를 담는 DTO
 */
@Data
public class ProductCreateRequest {

    @NotBlank(message = "상품명을 입력해주세요")
    @Size(max = 200, message = "상품명은 200자 이하여야 합니다")
    private String name;

    @NotNull(message = "가격을 입력해주세요")
    @DecimalMin(value = "0.01", message = "가격은 0보다 커야 합니다")
    private BigDecimal price;

    /**
     * 초기 재고 수량 - 0개(품절 상태로 등록)도 허용
     */
    @NotNull(message = "재고 수량을 입력해주세요")
    @Min(value = 0, message = "재고는 0 이상이어야 합니다")
    private Integer stockQuantity;
}
