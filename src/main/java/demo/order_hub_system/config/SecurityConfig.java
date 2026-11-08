package demo.order_hub_system.config;

import demo.order_hub_system.user.service.LoginAttemptService;
import demo.order_hub_system.user.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.*;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.builders.AuthenticationManagerBuilder;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Spring Security 전반적인 보안 설정 클래스
 *
 * 주요 역할:
 *   1. 인증 공급자(AuthenticationProvider) 설정 - DB 기반 사용자 인증
 *   2. URL 별 접근 권한 설정
 *   3. 로그인/로그아웃 처리 URL 및 리다이렉트 설정
 *
 * [순환 참조 방지]
 *   SecurityConfig → UserService 의존
 *   UserService → PasswordEncoder 의존
 *   PasswordEncoder 빈을 SecurityConfig 안에 두면 순환 참조가 발생하므로
 *   PasswordEncoderConfig 라는 별도 클래스에서 정의하고 여기서 주입받는다.
 */
@Configuration          // Spring 설정 클래스 선언
@EnableWebSecurity      // Spring Security 활성화
@RequiredArgsConstructor // final 필드에 대한 생성자 자동 생성 (Lombok)
public class SecurityConfig {

    // UserDetailsService 를 구현한 서비스 - DB에서 사용자 정보를 조회하는 역할
    private final UserService userService;

    // BCryptPasswordEncoder 빈 (PasswordEncoderConfig 에서 별도 정의 - 순환 참조 방지)
    private final PasswordEncoder passwordEncoder;

    // login-lockout-20261108: 로그인 실패 횟수 기록/잠금
    private final LoginAttemptService loginAttemptService;

    /**
     * DB 기반 인증 공급자 설정
     *
     * DaoAuthenticationProvider:
     *   - 사용자가 입력한 username으로 DB에서 사용자 조회 (UserDetailsService 이용)
     *   - 입력한 비밀번호와 DB의 암호화된 비밀번호를 PasswordEncoder로 비교
     *   - Spring Security 6.x 부터 기본 생성자가 제거되어 반드시 UserDetailsService를
     *     생성자 인수로 전달해야 함
     */
    @Bean
    public DaoAuthenticationProvider authenticationProvider() {
        // login-lockout-20261108: 실패/성공을 기록하는 Provider로 교체 (폼·API 로그인이 이 빈을 함께 씀)
        DaoAuthenticationProvider provider = new LoginAttemptAuthenticationProvider(userService, loginAttemptService);
        provider.setPasswordEncoder(passwordEncoder);
        return provider;
    }

    /**
     * HTTP 보안 필터 체인 설정
     *
     * Spring Security는 요청이 들어오면 여러 필터를 순서대로 통과시킴.
     * SecurityFilterChain 으로 각 URL 패턴에 대한 정책을 선언.
     */
    // 기존 화면(Thymeleaf)용 체인. /api/** 는 ApiSecurityConfig의 @Order(1) 체인이 먼저 처리하고,
    // 여기는 나머지 모든 경로를 담당하므로 가장 나중(@Order(2))에 평가되게 명시한다.
    @Bean
    @Order(2)
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        // login-lockout-20261108: 부모(전역) AuthenticationManager 연결을 끊는다.
        //   이 체인의 매니저가 인증에 실패하면 부모에게 같은 Provider로 한 번 더 시도시키는데(전역 매니저에도 같은 빈이
        //   자동 등록됨), 그러면 한 번의 로그인 실패가 2회로 기록되어 3번째 시도에 잠긴다. 위 provider만 쓰면 충분하다.
        http.getSharedObject(AuthenticationManagerBuilder.class).parentAuthenticationManager(null);

        http
            // 위에서 만든 인증 공급자를 Security 에 등록
            .authenticationProvider(authenticationProvider())

            // URL 별 접근 권한 설정
            .authorizeHttpRequests(auth -> auth
                // /auth/** : 로그인·회원가입 페이지 → 비로그인 상태에서도 접근 가능
                // /css/**, /js/**, /images/** : 정적 리소스 → 항상 허용
                .requestMatchers("/auth/**", "/css/**", "/js/**", "/images/**").permitAll()
                // 위에서 명시하지 않은 나머지 모든 URL → 로그인 필수
                .anyRequest().authenticated()
            )

            // 폼 로그인 설정
            .formLogin(form -> form
                .loginPage("/auth/login")               // 커스텀 로그인 페이지 URL (GET)
                .loginProcessingUrl("/auth/login")      // 폼 POST 처리 URL (Spring Security가 자동 처리)
                .defaultSuccessUrl("/dashboard", true)  // 로그인 성공 후 이동할 URL
                // login-lockout-20261108: failureUrl 고정 → 핸들러로 변경. 잠긴 계정이면 ?locked=true로 보내 안내 문구를 구분
                .failureHandler((request, response, exception) -> {
                    String target = (exception instanceof LockedException)
                            ? "/auth/login?locked=true" : "/auth/login?error=true";
                    response.sendRedirect(request.getContextPath() + target);
                })
                .permitAll()                            // 위 URL들은 모두 비로그인 접근 허용
            )

            // 로그아웃 설정
            .logout(logout -> logout
                .logoutUrl("/auth/logout")                      // 로그아웃 요청 URL (POST)
                .logoutSuccessUrl("/auth/login?logout=true")    // 로그아웃 후 이동 URL
                .permitAll()
            );

        return http.build();
    }
}
