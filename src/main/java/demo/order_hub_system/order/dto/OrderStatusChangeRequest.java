package demo.order_hub_system.order.dto;

import demo.order_hub_system.order.entity.OrderStatus;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 주문 상태 변경 API(PATCH /api/orders/{id}/status) 요청 본문 — { "status": "PROCESSING" }
 *
 * 존재하지 않는 상태 문자열(예: "FOO")을 보내면 어떻게 되는가:
 *   OrderStatus로의 역직렬화 자체가 실패해 HttpMessageNotReadableException이 발생하고,
 *   ApiExceptionHandler가 이를 400 BAD_REQUEST로 변환한다 (500이 되지 않는다). 별도 검증 코드가 필요 없다.
 */
@Data
public class OrderStatusChangeRequest {

    @NotNull(message = "변경할 상태를 선택해주세요")
    private OrderStatus status;
}
