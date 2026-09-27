package demo.order_hub_system.order.controller;

import demo.order_hub_system.order.dto.OrderCreateRequest;
import demo.order_hub_system.order.dto.OrderDetailResponse;
import demo.order_hub_system.order.dto.OrderResponse;
import demo.order_hub_system.order.dto.OrderStatusChangeRequest;
import demo.order_hub_system.order.service.OrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 주문 REST API 컨트롤러 (React 프론트용, /api/orders)
 *
 * 기존 OrderController(@Controller, /orders)는 Thymeleaf 화면용이라 프론트 분리가 끝날 때까지 그대로 두고,
 * JSON을 반환하는 컨트롤러를 별도 클래스로 둔다. 서비스(OrderService)는 화면과 API가 함께 쓴다 —
 * 권한 검사(본인/ADMIN), 재고 차감/복구, 중복 취소 방지 같은 규칙이 한 곳에만 있어야 두 진입점이 어긋나지 않는다.
 *
 * 엔드포인트 (명세: result/api-spec.md 5-3):
 *   GET   /api/orders               목록 (ADMIN 전체 / USER 본인)
 *   POST  /api/orders               생성 (201)
 *   GET   /api/orders/{id}          상세 + 상태 이력
 *   PATCH /api/orders/{id}/status   상태 변경 (ADMIN 전용, 204)
 *   POST  /api/orders/{id}/cancel   취소 (204)
 *
 * 컨트롤러에 예외 처리 코드가 없는 이유: 권한 없음(403)/찾을 수 없음(404)/재고 부족·중복 취소(409)/
 * 검증 실패·잘못된 status 값(400)은 모두 서비스나 역직렬화가 던진 예외를 ApiExceptionHandler가 한곳에서 변환한다.
 * 낙관적 락 충돌(409 CONCURRENT_MODIFICATION) 매핑도 같은 방식으로 이미 적용되어 있다(1단계에서 구현).
 */
@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderApiController {

    private final OrderService orderService;

    /** 주문 목록 (ADMIN은 전체, USER는 본인 것만 - 서비스에서 분기) */
    @GetMapping
    public List<OrderResponse> list(@AuthenticationPrincipal UserDetails userDetails) {
        return orderService.getOrdersForUser(userDetails.getUsername()).stream()
                .map(OrderResponse::from)
                .toList();
    }

    /**
     * 주문 생성 → 201 + OrderResponse
     *
     * 요청 DTO(OrderCreateRequest)에는 productId/quantity/orderNote만 있고 price 필드가 없어서,
     * 조작된 price를 JSON에 끼워 보내도 바인딩되지 않는다. 서비스가 항상 product.getPrice()로 저장한다
     * (가격 조작 취약점 수정, study/study_4.md).
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public OrderResponse create(@Valid @RequestBody OrderCreateRequest request,
                                @AuthenticationPrincipal UserDetails userDetails) {
        return OrderResponse.from(orderService.create(request, userDetails.getUsername()));
    }

    /** 주문 상세 + 상태 이력 (본인 또는 ADMIN만 - 서비스에서 검사) */
    @GetMapping("/{id}")
    public OrderDetailResponse detail(@PathVariable Long id, @AuthenticationPrincipal UserDetails userDetails) {
        return OrderDetailResponse.from(orderService.getOrderDetail(id, userDetails.getUsername()));
    }

    /**
     * 주문 상태 변경 (ADMIN 전용) → 204
     *
     * PATCH를 쓰는 이유: 리소스(주문)의 필드 하나(status)를 바꾸는 부분 수정이기 때문이다.
     * (재고 복구 같은 부수 효과가 있는 "취소"는 POST로 구분한다 - study/study_20260927_2.md §2-2)
     */
    @PatchMapping("/{id}/status")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void updateStatus(@PathVariable Long id, @Valid @RequestBody OrderStatusChangeRequest request,
                             @AuthenticationPrincipal UserDetails userDetails) {
        orderService.updateStatus(id, request.getStatus(), userDetails.getUsername());
    }

    /** 주문 취소 (본인 또는 ADMIN) → 204. 이미 취소/완료된 주문은 서비스가 409로 거절한다 */
    @PostMapping("/{id}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(@PathVariable Long id, @AuthenticationPrincipal UserDetails userDetails) {
        orderService.cancel(id, userDetails.getUsername());
    }
}
