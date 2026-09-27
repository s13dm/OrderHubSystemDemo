package demo.order_hub_system.user.controller;

import demo.order_hub_system.user.dto.UserResponse;
import demo.order_hub_system.user.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 인증 관련 REST API 컨트롤러 (React 프론트용, /api/auth/**)
 *
 * 기존 AuthController(@Controller, /auth/**)는 Thymeleaf 화면을 반환하는 컨트롤러다. 프론트 분리가 끝날 때까지
 * 병행해야 하므로 건드리지 않고, JSON을 반환하는 REST 컨트롤러를 별도 클래스로 둔다.
 * (@RestController = @Controller + @ResponseBody : 반환값을 뷰 이름이 아니라 JSON 본문으로 사용)
 *
 * 현재는 GET /api/auth/me 만 구현되어 있다. 로그인/로그아웃/회원가입은 2-1단계에서 추가한다.
 * (명세: result/api-spec.md 5-1)
 */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthApiController {

    private final UserService userService;

    /**
     * 현재 로그인한 사용자 조회 (GET /api/auth/me)
     *
     * 프론트가 이 API를 쓰는 두 가지 용도:
     *   1. 앱 시작 시 로그인 여부 확인 (200이면 로그인 상태, 401이면 로그인 화면으로)
     *   2. 비로그인이어도 이 응답(401)에 XSRF-TOKEN 쿠키가 실려 내려오므로, 이후 POST 요청의
     *      X-XSRF-TOKEN 헤더에 실을 CSRF 토큰을 확보할 수 있다 (result/api-spec.md 2장)
     *
     * @AuthenticationPrincipal : 세션에 저장된 인증 정보에서 현재 사용자를 꺼낸다 (DB 조회 없음).
     *   다만 응답에 email이 필요하므로 username으로 User를 한 번 조회한다.
     *   비로그인 요청은 컨트롤러에 오기 전에 Security 필터에서 401 JSON으로 끝난다.
     *
     * 응답에 엔티티가 아닌 UserResponse를 쓰는 이유: password 해시 등 내부 필드 노출 방지 (UserResponse 주석 참고)
     */
    @GetMapping("/me")
    public UserResponse me(@AuthenticationPrincipal UserDetails userDetails) {
        return UserResponse.from(userService.getUser(userDetails.getUsername()));
    }
}
