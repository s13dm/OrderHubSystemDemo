package demo.order_hub_system.user.controller;

import demo.order_hub_system.user.dto.RegisterRequest;
import demo.order_hub_system.user.service.LoginAttemptService;
import demo.order_hub_system.user.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * 인증(로그인/회원가입) 관련 요청을 처리하는 컨트롤러
 *
 * @Controller : View(Thymeleaf 템플릿)를 반환하는 MVC 컨트롤러
 *               (REST API는 @RestController 사용)
 * @RequestMapping("/auth") : 이 컨트롤러의 모든 메서드 URL 앞에 /auth 가 붙음
 *
 * [로그인 처리 특이사항]
 *   실제 로그인(POST /auth/login) 처리는 Spring Security가 자동으로 담당
 *   이 컨트롤러는 로그인 페이지(GET)만 반환하면 됨
 */
@Controller
@RequestMapping("/auth")
@RequiredArgsConstructor
public class AuthController {

    private final UserService userService;

    /**
     * 로그인 페이지 반환 (GET /auth/login)
     *
     * @param error  로그인 실패 시 쿼리 파라미터로 전달됨 (?error=true)
     * @param logout 로그아웃 후 이동 시 쿼리 파라미터로 전달됨 (?logout=true)
     * @param model  Thymeleaf 템플릿에 데이터를 전달하는 객체
     *
     * 동작 흐름:
     *   - 로그인 실패 → Security가 /auth/login?error=true 로 리다이렉트
     *   - 이 메서드에서 error 파라미터 감지 → 에러 메시지를 model에 추가
     *   - Thymeleaf가 th:if="${errorMsg}" 로 화면에 표시
     */
    @GetMapping("/login")
    public String loginPage(@RequestParam(required = false) String error,
                            @RequestParam(required = false) String logout,
                            @RequestParam(required = false) String locked, // login-lockout-20261108: 잠긴 계정 안내
                            Model model) {
        if (error != null) model.addAttribute("errorMsg", "아이디 또는 비밀번호가 올바르지 않습니다");
        if (locked != null) model.addAttribute("errorMsg", LoginAttemptService.lockedMessage());
        if (logout != null) model.addAttribute("logoutMsg", "로그아웃 되었습니다");
        return "auth/login"; // src/main/resources/templates/auth/login.html 렌더링
    }

    /**
     * 회원가입 폼 페이지 반환 (GET /auth/register)
     *
     * 빈 RegisterRequest 객체를 model에 담아서 보내는 이유:
     *   Thymeleaf의 th:object="${registerRequest}" 를 쓰려면
     *   model에 해당 이름의 객체가 반드시 있어야 함
     */
    @GetMapping("/register")
    public String registerPage(Model model) {
        model.addAttribute("registerRequest", new RegisterRequest());
        return "auth/register";
    }

    /**
     * 회원가입 처리 (POST /auth/register)
     *
     * @Valid : RegisterRequest 의 Bean Validation 어노테이션(@NotBlank 등) 자동 검사
     * @ModelAttribute : HTTP 폼 파라미터를 RegisterRequest 객체에 자동 바인딩
     * BindingResult : @Valid 검사 결과가 담기는 객체
     *                 반드시 @Valid 파라미터 바로 다음에 선언해야 함
     * RedirectAttributes : 리다이렉트 후에도 데이터를 전달할 수 있는 객체 (Flash Attribute)
     *
     * 처리 흐름:
     *   1. @Valid 로 Bean Validation 실행
     *   2. 오류 있으면 → 폼 페이지로 다시 렌더링 (입력값 유지)
     *   3. 오류 없으면 → userService.register() 호출
     *   4. 성공 시 → 로그인 페이지로 리다이렉트 + 성공 메시지
     *   5. 중복 등 예외 시 → 폼 페이지에 에러 메시지 표시
     */
    @PostMapping("/register")
    public String register(@Valid @ModelAttribute RegisterRequest registerRequest,
                           BindingResult bindingResult,
                           RedirectAttributes redirectAttributes,
                           Model model) {
        // Bean Validation 실패 (빈 값, 길이 오류 등)
        if (bindingResult.hasErrors()) {
            return "auth/register"; // 폼 페이지 재렌더링 (입력값은 th:field 덕분에 유지됨)
        }
        try {
            userService.register(registerRequest);
            // addFlashAttribute: 리다이렉트 후 단 한번만 사용되는 임시 데이터
            redirectAttributes.addFlashAttribute("successMsg", "회원가입이 완료되었습니다! 로그인해주세요");
            return "redirect:/auth/login"; // 로그인 페이지로 리다이렉트
        } catch (IllegalArgumentException e) {
            // 중복 아이디/이메일, 비밀번호 불일치 등 비즈니스 로직 오류
            model.addAttribute("errorMsg", e.getMessage());
            return "auth/register";
        }
    }
}
