package demo.order_hub_system.order.dto;

import jakarta.validation.constraints.*;
import lombok.Data;
import java.math.BigDecimal;

@Data
public class OrderCreateRequest {

    @NotBlank(message = "상품명을 입력해주세요")
    @Size(max = 200, message = "상품명은 200자 이하여야 합니다")
    private String productName;

    @NotNull(message = "수량을 입력해주세요")
    @Min(value = 1, message = "수량은 1 이상이어야 합니다")
    private Integer quantity;

    @NotNull(message = "가격을 입력해주세요")
    @DecimalMin(value = "0.01", message = "가격은 0보다 커야 합니다")
    private BigDecimal price;

    @Size(max = 500, message = "비고는 500자 이하여야 합니다")
    private String orderNote;
}
