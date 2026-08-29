package demo.order_hub_system.order.controller;

import demo.order_hub_system.order.dto.OrderCreateRequest;
import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.order.service.OrderService;
import demo.order_hub_system.product.service.ProductService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

/**
 * 주문(Order) 관련 HTTP 요청을 처리하는 컨트롤러
 *
 * URL 구조:
 *   GET  /orders          → 주문 목록
 *   GET  /orders/new      → 주문 등록 폼
 *   POST /orders          → 주문 생성 처리
 *   GET  /orders/{id}     → 주문 상세
 *   POST /orders/{id}/status → 상태 변경 (관리자)
 *   POST /orders/{id}/cancel → 주문 취소
 *
 * PRG 패턴 (Post-Redirect-Get):
 *   POST 처리 후 redirect: 를 반환하여 새로고침 시 중복 제출 방지
 *   RedirectAttributes.addFlashAttribute() 로 리다이렉트 후에도 메시지 전달
 */
@Controller
@RequestMapping("/orders")  // 이 컨트롤러의 모든 URL은 /orders 로 시작
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;
    private final ProductService productService; // 주문 등록 폼의 상품 선택 목록 제공용

    /**
     * 주문 목록 페이지 (GET /orders)
     *
     * @AuthenticationPrincipal : 현재 로그인된 사용자 정보 자동 주입
     *   - Security 세션에서 가져오므로 DB 조회 없음
     */
    @GetMapping
    public String list(@AuthenticationPrincipal UserDetails userDetails, Model model) {
        // ADMIN이면 전체, USER면 본인 주문만 조회 (서비스에서 권한 분기)
        List<Order> orders = orderService.getOrdersForUser(userDetails.getUsername());
        model.addAttribute("orders", orders);
        model.addAttribute("statuses", OrderStatus.values()); // 상태 필터용 (현재 미사용)
        return "order/list"; // templates/order/list.html
    }

    /**
     * 주문 등록 폼 페이지 (GET /orders/new)
     *
     * 빈 DTO 객체를 model에 담아 전달:
     *   Thymeleaf th:object 사용을 위해 필수
     */
    @GetMapping("/new")
    public String createForm(Model model) {
        model.addAttribute("orderCreateRequest", new OrderCreateRequest());
        model.addAttribute("products", productService.findAll()); // 상품 선택 select box용
        return "order/create"; // templates/order/create.html
    }

    /**
     * 주문 생성 처리 (POST /orders)
     *
     * 처리 흐름:
     *   1. @Valid 로 Bean Validation 실행
     *   2. 오류 있으면 폼 페이지 재렌더링 (입력값 유지)
     *   3. 오류 없으면 주문 생성 후 목록 페이지로 리다이렉트
     */
    @PostMapping
    public String create(@Valid @ModelAttribute OrderCreateRequest orderCreateRequest,
                         BindingResult bindingResult,
                         @AuthenticationPrincipal UserDetails userDetails,
                         RedirectAttributes redirectAttributes,
                         Model model) {
        // 검증 실패든 아래의 재고 부족 예외든, 폼을 다시 그리려면 select box용 상품 목록이 다시 필요함
        if (bindingResult.hasErrors()) {
            model.addAttribute("products", productService.findAll());
            return "order/create"; // 검증 실패 → 폼 페이지 재렌더링
        }
        try {
            orderService.create(orderCreateRequest, userDetails.getUsername());
        } catch (IllegalStateException e) {
            // 재고 부족 등 - Product.decreaseStock()에서 발생
            model.addAttribute("errorMsg", e.getMessage());
            model.addAttribute("products", productService.findAll());
            return "order/create";
        }

        // Flash Attribute: 리다이렉트 후 한번만 사용되는 임시 메시지
        redirectAttributes.addFlashAttribute("successMsg", "주문이 등록되었습니다");
        return "redirect:/orders"; // PRG 패턴 - 목록 페이지로 리다이렉트
    }

    /**
     * 주문 상세 페이지 (GET /orders/{id})
     *
     * @PathVariable : URL 경로의 {id} 부분을 파라미터로 추출
     *   예) /orders/5 → id = 5
     *
     * 타인의 주문 접근 시 서비스에서 AccessDeniedException 발생
     * → Spring Security가 403 Forbidden 페이지로 처리
     */
    @GetMapping("/{id}")
    public String detail(@PathVariable Long id,
                         @AuthenticationPrincipal UserDetails userDetails,
                         Model model) {
        Order order = orderService.getOrder(id, userDetails.getUsername());
        model.addAttribute("order", order);
        model.addAttribute("statuses", OrderStatus.values()); // 상태 변경 select box용
        model.addAttribute("statusHistory", orderService.getStatusHistory(id, userDetails.getUsername())); // 상태 변경 이력 타임라인
        return "order/detail"; // templates/order/detail.html
    }

    /**
     * 주문 상태 변경 (POST /orders/{id}/status) - 관리자 전용
     *
     * @RequestParam OrderStatus status : 폼 select에서 선택한 상태값
     *   → Spring이 문자열("PENDING" 등)을 OrderStatus enum으로 자동 변환
     *
     * try-catch로 예외를 잡아 에러 메시지로 표시 (403 페이지 대신 UX 개선)
     */
    @PostMapping("/{id}/status")
    public String updateStatus(@PathVariable Long id,
                               @RequestParam OrderStatus status,
                               @AuthenticationPrincipal UserDetails userDetails,
                               RedirectAttributes redirectAttributes) {
        try {
            orderService.updateStatus(id, status, userDetails.getUsername());
            redirectAttributes.addFlashAttribute("successMsg", "상태가 변경되었습니다");
        } catch (AccessDeniedException e) {
            redirectAttributes.addFlashAttribute("errorMsg", e.getMessage());
        }
        return "redirect:/orders/" + id; // 상세 페이지로 리다이렉트
    }

    /**
     * 주문 취소 (POST /orders/{id}/cancel)
     *
     * 완료된 주문 취소 시도 등 예외를 에러 메시지로 표시
     */
    @PostMapping("/{id}/cancel")
    public String cancel(@PathVariable Long id,
                         @AuthenticationPrincipal UserDetails userDetails,
                         RedirectAttributes redirectAttributes) {
        try {
            orderService.cancel(id, userDetails.getUsername());
            redirectAttributes.addFlashAttribute("successMsg", "주문이 취소되었습니다");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMsg", e.getMessage());
        }
        return "redirect:/orders/" + id;
    }
}
