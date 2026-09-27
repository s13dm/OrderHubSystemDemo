package demo.order_hub_system.user.controller;

import demo.order_hub_system.order.service.OrderService;
import demo.order_hub_system.user.dto.DashboardResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 대시보드 REST API 컨트롤러 (React 프론트용, /api/dashboard)
 *
 * 기존 DashboardController(@Controller, /dashboard)는 Thymeleaf 화면용이라 프론트 분리가 끝날 때까지 그대로 두고,
 * JSON을 반환하는 컨트롤러를 별도 클래스로 둔다. 통계 계산(OrderService.getStats())은 화면과 API가 함께 쓴다 —
 * "ADMIN이면 전체, USER면 본인 것만"이라는 규칙이 한 곳에만 있어야 두 진입점의 숫자가 어긋나지 않는다.
 *
 * 다른 API(상품 등록, 주문 상태 변경)와 달리 이 엔드포인트에는 403이 없다: 관리자 전용 "기능"이 아니라
 * 누구나 로그인만 하면 자신의 통계를 볼 수 있고, role에 따라 "보여주는 범위"만 달라지기 때문이다.
 * (명세: result/api-spec.md 5-4)
 */
@RestController
@RequestMapping("/api/dashboard")
@RequiredArgsConstructor
public class DashboardApiController {

    private final OrderService orderService;

    /**
     * 대시보드 조회 (GET /api/dashboard)
     *
     * role은 UserDetails.getAuthorities()에서 뽑는다 ("ROLE_ADMIN" → "ADMIN"). 화면 컨트롤러는 isAdmin
     * boolean만 넘겼지만, API는 값 자체("ADMIN"/"USER")를 내려줘야 프론트가 UI 분기에 바로 쓸 수 있다.
     * 세션에 이미 있는 정보라 DB 조회가 필요 없다 (username 조회 후 User.role을 다시 볼 필요 없음).
     */
    @GetMapping
    public DashboardResponse dashboard(@AuthenticationPrincipal UserDetails userDetails) {
        String username = userDetails.getUsername();
        String role = userDetails.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(authority -> authority.startsWith("ROLE_"))
                .map(authority -> authority.substring("ROLE_".length()))
                .findFirst()
                .orElseThrow(); // 인증된 사용자는 반드시 ROLE_USER 또는 ROLE_ADMIN 권한을 갖는다 (UserService.loadUserByUsername)

        return new DashboardResponse(username, role, orderService.getStats(username));
    }
}
