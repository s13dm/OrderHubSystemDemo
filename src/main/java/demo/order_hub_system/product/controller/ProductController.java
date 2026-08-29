package demo.order_hub_system.product.controller;

import demo.order_hub_system.product.dto.ProductCreateRequest;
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

/**
 * 상품(재고) 관련 HTTP 요청을 처리하는 컨트롤러
 *
 * URL 구조:
 *   GET  /products      → 상품 목록 (재고 현황)
 *   GET  /products/new  → 상품 등록 폼 (관리자)
 *   POST /products      → 상품 등록 처리 (관리자 전용, 서비스에서 권한 검사)
 */
@Controller
@RequestMapping("/products")
@RequiredArgsConstructor
public class ProductController {

    private final ProductService productService;

    /**
     * 상품 목록 페이지 (GET /products) - 로그인한 모든 사용자가 재고 현황 열람 가능
     */
    @GetMapping
    public String list(Model model) {
        model.addAttribute("products", productService.findAll());
        return "product/list"; // templates/product/list.html
    }

    /**
     * 상품 등록 폼 페이지 (GET /products/new)
     */
    @GetMapping("/new")
    public String createForm(Model model) {
        model.addAttribute("productCreateRequest", new ProductCreateRequest());
        return "product/create"; // templates/product/create.html
    }

    /**
     * 상품 등록 처리 (POST /products) - 관리자 전용
     *
     * 관리자가 아니거나 상품명이 중복이면 폼 페이지에 에러 메시지를 표시 (403 페이지 대신 UX 개선)
     */
    @PostMapping
    public String create(@Valid @ModelAttribute ProductCreateRequest productCreateRequest,
                         BindingResult bindingResult,
                         @AuthenticationPrincipal UserDetails userDetails,
                         RedirectAttributes redirectAttributes,
                         Model model) {
        if (bindingResult.hasErrors()) {
            return "product/create"; // 검증 실패 → 폼 페이지 재렌더링
        }
        try {
            productService.create(productCreateRequest, userDetails.getUsername());
            redirectAttributes.addFlashAttribute("successMsg", "상품이 등록되었습니다");
            return "redirect:/products"; // PRG 패턴
        } catch (AccessDeniedException | IllegalArgumentException e) {
            model.addAttribute("errorMsg", e.getMessage());
            return "product/create";
        }
    }
}
