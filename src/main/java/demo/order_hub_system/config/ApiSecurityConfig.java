package demo.order_hub_system.config;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.savedrequest.NullRequestCache;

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
                // withHttpOnlyFalse : JS(React)가 쿠키 값을 읽어 헤더에 복사해야 하므로 HttpOnly를 끈다.
                //   (세션 쿠키 JSESSIONID는 HttpOnly 그대로 - 두 쿠키의 역할이 다르다)
                .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                .csrfTokenRequestHandler(new SpaCsrfTokenRequestHandler())
            )
            // CsrfFilter 다음에 실행되어 토큰을 읽어 두면 401 응답에도 쿠키가 실린다
            .addFilterAfter(new CsrfCookieFilter(), CsrfFilter.class)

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
