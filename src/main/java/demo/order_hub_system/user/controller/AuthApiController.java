package demo.order_hub_system.user.controller;

import demo.order_hub_system.user.dto.LoginRequest;
import demo.order_hub_system.user.dto.RegisterRequest;
import demo.order_hub_system.user.dto.UserResponse;
import demo.order_hub_system.user.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 인증 관련 REST API 컨트롤러 (React 프론트용, /api/auth/**)
 *
 * 기존 AuthController(@Controller, /auth/**)는 Thymeleaf 화면을 반환하는 컨트롤러다. 프론트 분리가 끝날 때까지
 * 병행해야 하므로 건드리지 않고, JSON을 반환하는 REST 컨트롤러를 별도 클래스로 둔다.
 * (@RestController = @Controller + @ResponseBody : 반환값을 뷰 이름이 아니라 JSON 본문으로 사용)
 *
 * 엔드포인트 (명세: result/api-spec.md 5-1):
 *   GET  /api/auth/me        현재 로그인 사용자
 *   POST /api/auth/register  회원가입
 *   POST /api/auth/login     로그인 (세션 발급)
 *   POST /api/auth/logout    로그아웃 - 컨트롤러 없이 ApiSecurityConfig의 logout 설정이 처리한다 (204)
 */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthApiController {

    private final UserService userService;
    private final AuthenticationManager authenticationManager;
    // 로그인 성공 직후 세션 ID 재발급 + CSRF 토큰 재발급 (ApiSecurityConfig.apiSessionAuthenticationStrategy)
    private final SessionAuthenticationStrategy sessionAuthenticationStrategy;

    // 인증 결과(SecurityContext)를 HTTP 세션에 저장/복원하는 저장소 - 이후 요청에서 JSESSIONID 쿠키만으로 로그인 상태가 유지된다
    private final SecurityContextRepository securityContextRepository = new HttpSessionSecurityContextRepository();
    private final SecurityContextHolderStrategy securityContextHolderStrategy = SecurityContextHolder.getContextHolderStrategy();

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

    /**
     * 회원가입 (POST /api/auth/register) → 201 + UserResponse
     *
     * @RequestBody : JSON 본문을 RegisterRequest로 변환 (폼 방식의 @ModelAttribute와 다름)
     * @Valid       : Bean Validation 실행. 실패하면 MethodArgumentNotValidException → ApiExceptionHandler가
     *                400 VALIDATION_FAILED + fieldErrors로 변환한다 (컨트롤러에 검증 실패 분기가 필요 없다)
     *
     * 권한(role)은 요청에서 받지 않는다: RegisterRequest에 role 필드 자체가 없어서 JSON에 "role":"ADMIN"을
     * 끼워 보내도 바인딩되지 않고, 서비스가 항상 USER로 저장한다 (가격 조작 취약점과 같은 원칙 - "필드 제거"가 가장 확실한 방어.
     * 참고: study/study_4.md).
     * 자동 로그인은 하지 않는다 (기존 화면 동작과 동일 - 가입 후 사용자가 로그인 화면에서 직접 로그인).
     */
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse register(@Valid @RequestBody RegisterRequest request) {
        return UserResponse.from(userService.register(request));
    }

    /**
     * 로그인 (POST /api/auth/login) → 200 + UserResponse, 실패 시 401 INVALID_CREDENTIALS
     *
     * formLogin은 Spring Security 필터가 인증→세션 저장→세션 보호를 모두 처리하지만,
     * JSON 로그인은 컨트롤러가 그 단계를 직접 수행해야 한다:
     *   1. authenticate()                : 아이디/비밀번호 검증 (틀리면 AuthenticationException → ApiExceptionHandler가 401로 변환)
     *   2. sessionAuthenticationStrategy : 세션 ID 재발급 + CSRF 토큰 재발급 (세션 고정 공격 방어 - 빠뜨리면 취약점이 된다)
     *   3. SecurityContext 저장          : 인증 결과를 세션에 넣어 이후 요청에서 로그인 상태 유지
     * (참고: study/study_20260927_3.md "세션 고정 공격", "JSON 로그인을 컨트롤러에서 직접 구현할 때 챙길 것")
     *
     * 실패 시 세션에는 아무것도 저장하지 않는다 (인증에 성공한 경우에만 3번까지 진행).
     */
    @PostMapping("/login")
    public UserResponse login(@Valid @RequestBody LoginRequest request,
                              HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        // 1) 인증 - 실패하면 여기서 예외가 나가고 아래는 실행되지 않는다
        Authentication authentication = authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(request.getUsername(), request.getPassword()));

        // 2) 세션 고정 방어 - 로그인 "전에" 쓰던 세션 ID를 새 값으로 교체
        sessionAuthenticationStrategy.onAuthentication(authentication, httpRequest, httpResponse);

        // 3) 인증 결과를 세션에 저장 (빈 컨텍스트를 새로 만들어 채운다 - 기존 컨텍스트 객체를 공유하지 않기 위함)
        SecurityContext context = securityContextHolderStrategy.createEmptyContext();
        context.setAuthentication(authentication);
        securityContextHolderStrategy.setContext(context);
        securityContextRepository.saveContext(context, httpRequest, httpResponse);

        return UserResponse.from(userService.getUser(authentication.getName()));
    }
}
