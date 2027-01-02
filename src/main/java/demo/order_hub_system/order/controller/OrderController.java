package demo.order_hub_system.order.controller;

import demo.order_hub_system.common.metrics.BusinessMetrics;
import demo.order_hub_system.order.dto.OrderCreateRequest;
import demo.order_hub_system.order.dto.OrderDetail;
import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.order.service.OrderService;
import demo.order_hub_system.payment.service.PaymentService;
import demo.order_hub_system.product.service.ProductService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.util.UUID;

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
 *
 * 낙관적 락 충돌 처리 (ObjectOptimisticLockingFailureException):
 *   수정 전 문제: Product의 @Version 충돌 예외를 catch하지 않아, 동시 주문/취소 시
 *     충돌한 쪽 사용자가 이유를 알 수 없는 500 에러 페이지를 보았다. (재고는 롤백으로 안전)
 *   수정 내용: 재고를 건드리는 3개 엔드포인트(생성/상태 변경/취소)에서 이 예외를 catch해
 *     "다시 시도해 주세요" 안내를 보여준다.
 *   자동 재시도를 하지 않은 이유: 사용자가 바뀐 재고 상태를 보고 다시 판단하는 편이 자연스럽고,
 *     재시도는 트랜잭션 경계/멱등성까지 고려해야 하는 별도 주제이기 때문이다.
 *   (참고: study/study_20260927.md "낙관적 락 충돌, 어떻게 처리할까")
 */
@Controller
@RequestMapping("/orders")  // 이 컨트롤러의 모든 URL은 /orders 로 시작
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;
    private final ProductService productService; // 주문 등록 폼의 상품 선택 목록 제공용
    private final PaymentService paymentService; // 결제 승인/조회용
    private final BusinessMetrics businessMetrics;

    // 낙관적 락 충돌 시 사용자에게 보여줄 메시지 - 3개 엔드포인트가 같은 문구를 쓰도록 상수로 통일
    private static final String OPTIMISTIC_LOCK_MSG = "다른 사용자가 동시에 처리했습니다. 다시 시도해 주세요";

    /**
     * 주문 목록 페이지 (GET /orders) — 상품명/주문일 기간/상태 검색 지원
     *
     * @AuthenticationPrincipal : 현재 로그인된 사용자 정보 자동 주입
     *   - Security 세션에서 가져오므로 DB 조회 없음
     *
     * 검색 파라미터는 전부 required=false: 처음 목록 진입 시(파라미터 없음)에는
     * 기존처럼 전체 목록이 보이고, 검색어를 넣었을 때만 좁혀진다.
     *
     * status를 OrderStatus가 아니라 String으로 받는 이유:
     *   "전체" 옵션(value="")을 고르면 status=(빈 문자열)로 제출된다. @RequestParam OrderStatus로
     *   바로 받으면 Spring이 Enum.valueOf(OrderStatus.class, "")를 시도하다 예외가 나 바인딩이
     *   실패한다(파라미터가 아예 없을 때의 null과 "빈 문자열"은 Spring 입장에서 다르게 취급됨).
     *   그래서 String으로 받아 직접 변환한다 - productName의 빈 문자열 처리와 같은 패턴.
     *
     * startDate가 endDate보다 늦은 경우:
     *   DB에 날짜 조건으로 그대로 넘기면 "시작 > 끝"이라 결과가 항상 0건이 되어
     *   사용자는 왜 아무것도 안 나오는지 알 수 없다. 대신 여기서 미리 걸러서
     *   안내 메시지를 보여주고 날짜 조건 없이(상품명/상태만) 검색한다.
     *   (참고: study/study_order-list-search-by-name-and-date-range.md)
     */
    @GetMapping
    public String list(@AuthenticationPrincipal UserDetails userDetails,
                        @RequestParam(required = false) String productName,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
                        @RequestParam(required = false) String status,
                        Model model) {
        LocalDate effectiveStartDate = startDate;
        LocalDate effectiveEndDate = endDate;
        if (startDate != null && endDate != null && startDate.isAfter(endDate)) {
            model.addAttribute("errorMsg", "시작일은 종료일보다 늦을 수 없습니다. 날짜 조건 없이 검색했습니다");
            effectiveStartDate = null;
            effectiveEndDate = null;
        }
        OrderStatus statusFilter = (status == null || status.isBlank()) ? null : OrderStatus.valueOf(status);

        model.addAttribute("orders",
                orderService.searchOrdersForUser(userDetails.getUsername(), productName, effectiveStartDate, effectiveEndDate, statusFilter));
        // 검색 폼에 입력값을 그대로 유지하기 위해 원래 입력값(보정 전)을 돌려준다
        model.addAttribute("productName", productName);
        model.addAttribute("startDate", startDate);
        model.addAttribute("endDate", endDate);
        model.addAttribute("status", statusFilter);
        model.addAttribute("statuses", OrderStatus.values()); // 상태 필터 select box용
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
        } catch (ObjectOptimisticLockingFailureException e) {
            businessMetrics.optimisticLockConflict(); // observability-metrics-20261226
            // 같은 상품을 동시에 주문해 재고 갱신이 충돌한 경우 - 트랜잭션은 이미 롤백되어 재고/주문 모두 그대로.
            // 재고 부족과 같은 방식으로 폼을 다시 그려, 사용자가 최신 재고를 보고 다시 제출하게 한다.
            model.addAttribute("errorMsg", OPTIMISTIC_LOCK_MSG);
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
        OrderDetail orderDetail = orderService.getOrderDetail(id, userDetails.getUsername());
        var order = orderDetail.order();
        model.addAttribute("order", order);
        model.addAttribute("statuses", order.getStatus().selectableStatuses()); // 상태 변경 select box용 — 전이표상 갈 수 있는 상태만 (브랜치: order-status-state-machine-20261219)
        model.addAttribute("statusHistory", orderDetail.statusHistory());

        // 결제 정보가 있으면 화면에 보여주고, 없고 아직 결제 가능한 상태(취소/완료 전)면
        // "결제" 액션 카드와 함께 이번 페이지 렌더링에서만 쓸 멱등성 키를 새로 발급한다.
        // 페이지를 새로 열 때마다 키가 바뀌지만, 같은 페이지에서 폼을 두 번 제출(더블클릭 등)하면
        // 같은 숨은 필드 값이 그대로 다시 전송되므로 멱등성이 지켜진다.
        var payment = paymentService.findActivePayment(order).orElse(null);
        model.addAttribute("payment", payment);
        if (payment == null && !order.getStatus().isTerminal()) {
            model.addAttribute("idempotencyKey", UUID.randomUUID().toString());
        }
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
        } catch (AccessDeniedException | IllegalStateException e) {
            // IllegalStateException: 전이표에 없는 변경 — 수정 전엔 catch가 없어 500이었음 (브랜치: order-status-state-machine-20261219)
            redirectAttributes.addFlashAttribute("errorMsg", e.getMessage());
        } catch (ObjectOptimisticLockingFailureException e) {
            businessMetrics.optimisticLockConflict(); // observability-metrics-20261226
            // 취소 상태로 바꾸면 재고가 복구되므로 여기서도 Product 충돌이 날 수 있다
            redirectAttributes.addFlashAttribute("errorMsg", OPTIMISTIC_LOCK_MSG);
        }
        return "redirect:/orders/" + id; // 상세 페이지로 리다이렉트
    }

    /**
     * 결제 승인 요청 (POST /orders/{id}/payments)
     *
     * idempotencyKey는 상세 페이지(detail())가 렌더링 시점에 발급해 숨은 필드로 내려준 값을
     * 그대로 되돌려받는다. 사용자가 같은 페이지에서 버튼을 두 번 누르거나 네트워크 문제로
     * 폼이 재전송돼도 같은 키가 전달되므로, PaymentService가 두 번째 요청을 "재시도"로 보고
     * 기존 결제 결과를 그대로 돌려준다(새 결제가 중복 생성되지 않음).
     *
     * Order에는 Product처럼 @Version이 없으므로(재고만 낙관적 락 대상) 여기서는
     * ObjectOptimisticLockingFailureException을 catch할 필요가 없다.
     * (참고: study/study_payment-approval-idempotency.md)
     */
    @PostMapping("/{id}/payments")
    public String approvePayment(@PathVariable Long id,
                                  @RequestParam String idempotencyKey,
                                  @AuthenticationPrincipal UserDetails userDetails,
                                  RedirectAttributes redirectAttributes) {
        try {
            // payment-gateway-failure-20261227: 예외가 없어도 승인이 아닐 수 있다
            switch (paymentService.approve(id, idempotencyKey, userDetails.getUsername()).getStatus()) {
                case APPROVED -> redirectAttributes.addFlashAttribute("successMsg", "결제가 승인되었습니다");
                case FAILED -> redirectAttributes.addFlashAttribute("errorMsg", "결제가 거절되었습니다. 다시 시도해 주세요");
                case PENDING -> redirectAttributes.addFlashAttribute("successMsg",
                        "결제 결과를 확인 중입니다. 잠시 후 새로고침해 주세요");
            }
        } catch (AccessDeniedException | IllegalStateException e) {
            redirectAttributes.addFlashAttribute("errorMsg", e.getMessage());
        }
        return "redirect:/orders/" + id;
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
        } catch (AccessDeniedException | IllegalStateException e) {
            redirectAttributes.addFlashAttribute("errorMsg", e.getMessage());
        } catch (ObjectOptimisticLockingFailureException e) {
            businessMetrics.optimisticLockConflict(); // observability-metrics-20261226
            // 취소 시 재고 복구(increaseStock)가 다른 주문과 동시에 일어나 충돌한 경우
            redirectAttributes.addFlashAttribute("errorMsg", OPTIMISTIC_LOCK_MSG);
        }
        return "redirect:/orders/" + id;
    }
}
