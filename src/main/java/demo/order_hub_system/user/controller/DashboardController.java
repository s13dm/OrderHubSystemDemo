package demo.order_hub_system.user.controller;

import demo.order_hub_system.order.service.OrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * 대시보드 페이지를 처리하는 컨트롤러
 *
 * 로그인 후 첫 화면으로, 현재 사용자의 주문 통계를 표시
 * SecurityConfig 에서 로그인 성공 시 /dashboard 로 리다이렉트 설정되어 있음
 */
@Controller
@RequiredArgsConstructor
public class DashboardController {

    private final OrderService orderService;

    /**
     * 대시보드 페이지 반환 (GET /dashboard)
     *
     * @AuthenticationPrincipal UserDetails userDetails
     *   - Spring Security의 SecurityContextHolder에서 현재 로그인된 사용자 정보를 꺼내옴
     *   - 세션에 저장된 인증 정보이므로 DB 조회 없이 빠르게 접근 가능
     *   - UserDetails는 loadUserByUsername()에서 반환한 객체 그대로
     *
     * 관리자와 일반 유저에 따라 다른 통계 표시:
     *   - ADMIN: 전체 주문 통계 (모든 사용자의 주문)
     *   - USER : 본인 주문 통계만
     */
    @GetMapping("/dashboard")
    public String dashboard(@AuthenticationPrincipal UserDetails userDetails, Model model) {
        String username = userDetails.getUsername();

        model.addAttribute("username", username);

        // 현재 사용자의 주문 통계 (ADMIN이면 전체, USER면 본인 것만)
        model.addAttribute("stats", orderService.getStats(username));

        // ROLE_ADMIN 여부 확인 - 템플릿에서 관리자 전용 UI 표시에 사용
        // getAuthorities()는 "ROLE_USER", "ROLE_ADMIN" 등의 권한 목록을 반환
        boolean isAdmin = userDetails.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
        model.addAttribute("isAdmin", isAdmin);

        return "dashboard"; // templates/dashboard.html 렌더링
    }
}
