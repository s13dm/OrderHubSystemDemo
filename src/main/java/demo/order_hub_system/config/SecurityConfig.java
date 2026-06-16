package demo.order_hub_system.config;

import demo.order_hub_system.user.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.*;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Spring Security 전반적인 보안 설정 클래스
 *
 * 주요 역할:
 *   1. 비밀번호 암호화 방식 지정 (BCrypt)
 *   2. 인증 공급자(AuthenticationProvider) 설정
 *   3. URL 별 접근 권한 설정
 *   4. 로그인/로그아웃 처리 URL 및 리다이렉트 설정
 *
 * [순환 참조 주의]
 *   SecurityConfig → UserService 의존
 *   UserService → PasswordEncoder 의존
 *   PasswordEncoder 를 SecurityConfig 안에 두면 순환이 생기므로
 *   PasswordEncoderConfig 라는 별도 클래스에서 빈을 정의해야 한다.
 *   (현재는 편의상 SecurityConfig 안에 두되, Spring Boot 순환 참조 허용 설정 필요)
 */
@Configuration          // Spring 설정 클래스 선언
@EnableWebSecurity      // Spring Security 활성화
@RequiredArgsConstructor // final 필드에 대한 생성자 자동 생성 (Lombok)
public class SecurityConfig {

    // UserDetailsService 를 구현한 서비스 - DB에서 사용자 정보를 조회하는 역할
    private final UserService userService;

    /**
     * 비밀번호 암호화에 사용할 PasswordEncoder 빈 등록
     *
     * BCryptPasswordEncoder: 단방향 해시 알고리즘 사용
     *   - 같은 비밀번호도 호출할 때마다 다른 해시값 생성 (salt 자동 포함)
     *   - matches() 메서드로 평문과 해시값 비교
     *   - 강도(strength) 기본값은 10 (2^10 = 1024번 반복 해싱)
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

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
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userService);
        provider.setPasswordEncoder(passwordEncoder());
        return provider;
    }

    /**
     * HTTP 보안 필터 체인 설정
     *
     * Spring Security는 요청이 들어오면 여러 필터를 순서대로 통과시킴.
     * SecurityFilterChain 으로 각 URL 패턴에 대한 정책을 선언.
     */
    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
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
                .failureUrl("/auth/login?error=true")   // 로그인 실패 시 이동할 URL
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
