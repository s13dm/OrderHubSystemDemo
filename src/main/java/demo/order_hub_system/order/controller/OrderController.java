package demo.order_hub_system.order.controller;

import demo.order_hub_system.order.dto.OrderCreateRequest;
import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.order.service.OrderService;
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

@Controller
@RequestMapping("/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;

    @GetMapping
    public String list(@AuthenticationPrincipal UserDetails userDetails, Model model) {
        List<Order> orders = orderService.getOrdersForUser(userDetails.getUsername());
        model.addAttribute("orders", orders);
        model.addAttribute("statuses", OrderStatus.values());
        return "order/list";
    }

    @GetMapping("/new")
    public String createForm(Model model) {
        model.addAttribute("orderCreateRequest", new OrderCreateRequest());
        return "order/create";
    }

    @PostMapping
    public String create(@Valid @ModelAttribute OrderCreateRequest orderCreateRequest,
                         BindingResult bindingResult,
                         @AuthenticationPrincipal UserDetails userDetails,
                         RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            return "order/create";
        }
        orderService.create(orderCreateRequest, userDetails.getUsername());
        redirectAttributes.addFlashAttribute("successMsg", "주문이 등록되었습니다");
        return "redirect:/orders";
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable Long id,
                         @AuthenticationPrincipal UserDetails userDetails,
                         Model model) {
        Order order = orderService.getOrder(id, userDetails.getUsername());
        model.addAttribute("order", order);
        model.addAttribute("statuses", OrderStatus.values());
        return "order/detail";
    }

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
        return "redirect:/orders/" + id;
    }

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
