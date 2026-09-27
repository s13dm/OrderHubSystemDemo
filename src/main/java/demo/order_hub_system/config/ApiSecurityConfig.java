package demo.order_hub_system.config;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.savedrequest.NullRequestCache;

import java.util.List;

/**
 * /api/** 전용 Security 설정 (React SPA가 호출하는 REST API용) — 세션 인증 + CSRF 유지
 *
 * 왜 체인을 둘로 나누는가:
 *   기존 화면(Thymeleaf)은 미인증 시 로그인 페이지로 "리다이렉트"해야 하고, API는 401 "JSON"을 줘야 한다.
 *   한 체인으로는 경로별로 다른 동작을 깔끔하게 표현하기 어렵다. securityMatcher("/api/**")로 이 체인이
 *   담당할 경로를 한정하고, 나머지는 기존 SecurityConfig 체인이 그대로 처리한다(병행 기간 동안 화면 유지).
 *   @Order로 이 체인을 먼저 평가하게 해야 /api/** 요청이 기존 체인에 잡히지 않는다.
 *
 * 세션은 그대로 쓴다 (JWT 아님):
 *   로그인하면 JSESSIONID 쿠키(HttpOnly)를 브라우저가 자동으로 보낸다. 세션 쿠키는 자동 전송되므로
 *   CSRF 방어를 끄면 안 된다 → XSRF-TOKEN 쿠키 + X-XSRF-TOKEN 헤더(Double Submit Cookie)로 유지한다.
 *   (명세: result/api-spec.md 2장 / 개념: study/study_20260927_2.md "세션 + CSRF + CORS + SameSite")
 */
@Configuration
@RequiredArgsConstructor
public class ApiSecurityConfig {

    private final DaoAuthenticationProvider authenticationProvider;
    private final ApiSecurityHandlers apiSecurityHandlers;

    // CSRF 토큰 저장소/요청 핸들러를 필드로 두는 이유:
    //   보안 체인 설정(.csrf)과 "로그인 시 CSRF 토큰 재발급" 전략(apiSessionAuthenticationStrategy)이
    //   반드시 같은 저장소·핸들러를 써야 하기 때문이다. (다르면 재발급이 엉뚱한 곳에 저장된다)
    //   초기화된 final 필드는 Lombok 생성자 주입 대상에서 제외된다.
    // withHttpOnlyFalse : JS(React)가 쿠키 값을 읽어 헤더에 복사해야 하므로 HttpOnly를 끈다.
    //   (세션 쿠키 JSESSIONID는 HttpOnly 그대로 - 두 쿠키의 역할이 다르다)
    private final CookieCsrfTokenRepository csrfTokenRepository = CookieCsrfTokenRepository.withHttpOnlyFalse();
    private final SpaCsrfTokenRequestHandler csrfTokenRequestHandler = new SpaCsrfTokenRequestHandler();

    /**
     * 로그인 API(POST /api/auth/login)가 아이디/비밀번호를 검증할 때 쓰는 AuthenticationManager
     *
     * formLogin은 Spring Security가 내부 필터에서 인증을 처리해 주지만, JSON 로그인은 컨트롤러가 직접
     * 인증을 호출해야 하므로 AuthenticationManager가 필요하다. 기존 화면과 같은 DaoAuthenticationProvider
     * (DB 사용자 + BCrypt)를 그대로 써서 두 로그인 방식의 인증 기준이 달라지지 않게 한다.
     */
    @Bean
    public AuthenticationManager apiAuthenticationManager() {
        return new ProviderManager(authenticationProvider);
    }

    /**
     * 로그인 성공 직후 적용할 세션 보호 전략 — 세션 ID 재발급 + CSRF 토큰 재발급
     *
     * 수정 전 문제(만약 아무것도 안 하고 컨트롤러에서 SecurityContext만 저장한다면):
     *   formLogin은 Spring Security 필터가 로그인 성공 시 세션 고정(Session Fixation) 방어를 자동 적용하지만,
     *   컨트롤러에서 직접 인증하는 JSON 로그인에는 자동 적용되지 않는다. 그러면 공격자가 미리 알아낸(또는 심어 둔)
     *   세션 ID로 사용자가 로그인했을 때, 로그인 후에도 같은 세션 ID가 유지되어 공격자가 그 세션을 그대로 쓸 수 있다.
     * 수정 내용:
     *   1. ChangeSessionIdAuthenticationStrategy : 로그인 성공 시 세션 ID를 새 값으로 바꾼다 (세션 내용은 유지)
     *   2. CsrfAuthenticationStrategy : 로그인 성공 시 CSRF 토큰도 새로 발급한다.
     *      (로그인 전에 노출됐을 수 있는 토큰을 로그인 후에도 쓰지 않게 하려는 formLogin의 기본 동작과 같다)
     * (참고: study/study_20260927_3.md "세션 고정 공격")
     */
    @Bean
    public SessionAuthenticationStrategy apiSessionAuthenticationStrategy() {
        CsrfAuthenticationStrategy csrfStrategy = new CsrfAuthenticationStrategy(csrfTokenRepository);
        csrfStrategy.setRequestHandler(csrfTokenRequestHandler);
        return new CompositeSessionAuthenticationStrategy(
                List.of(new ChangeSessionIdAuthenticationStrategy(), csrfStrategy));
    }

    @Bean
    @Order(1) // 기존 화면용 체인(@Order(2))보다 먼저 평가되어야 /api/** 가 이 체인으로 들어온다
    public SecurityFilterChain apiFilterChain(HttpSecurity http) throws Exception {
        http
            .securityMatcher("/api/**")
            .authenticationProvider(authenticationProvider)

            .authorizeHttpRequests(auth -> auth
                // 로그인/회원가입은 비로그인 상태에서 호출해야 한다 (엔드포인트는 2단계에서 구현, 명세 4장 권한 매트릭스)
                .requestMatchers("/api/auth/login", "/api/auth/register").permitAll()
                .anyRequest().authenticated()
            )

            .csrf(csrf -> csrf
                .csrfTokenRepository(csrfTokenRepository)
                .csrfTokenRequestHandler(csrfTokenRequestHandler)
            )
            // CsrfFilter 다음에 실행되어 토큰을 읽어 두면 401 응답에도 쿠키가 실린다
            .addFilterAfter(new CsrfCookieFilter(), CsrfFilter.class)

            // 로그아웃: POST /api/auth/logout → 204 (세션 무효화 + 인증 정보 삭제 + CSRF 쿠키 정리는 Security 기본 핸들러가 수행).
            //   기본 로그아웃 성공 처리는 로그인 페이지로 리다이렉트라 API에서는 쓸 수 없어 204로 바꾼다.
            //   로그아웃 요청은 다른 사이트가 사용자를 강제 로그아웃시키는 공격을 막기 위해 CSRF 검사를 그대로 받는다.
            //   LogoutFilter가 인가 검사보다 먼저 동작하므로 이미 로그아웃된 상태에서 호출해도 204다(멱등).
            .logout(logout -> logout
                .logoutUrl("/api/auth/logout")
                .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT))
                .deleteCookies("JSESSIONID")
            )

            // 미인증 → 401 JSON, 권한 없음/CSRF 실패 → 403 JSON (리다이렉트 없음)
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint(apiSecurityHandlers)
                .accessDeniedHandler(apiSecurityHandlers)
            )

            // 미인증 요청을 세션에 저장했다가 로그인 후 그 URL로 보내는 기능(HttpSessionRequestCache)은
            // 화면 리다이렉트 흐름용이다. API는 리다이렉트를 하지 않으므로 끈다.
            .requestCache(cache -> cache.requestCache(new NullRequestCache()));

        return http.build();
    }
}
