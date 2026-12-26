package demo.order_hub_system.config;

import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;

/**
 * observability-metrics-20261226: 관리 포트(actuator) 전용 보안 체인.
 * Prometheus는 로그인할 수 없으므로 health·prometheus만 열고 나머지 관리 엔드포인트는 모두 거부한다.
 * 접근 범위는 "별도 포트 + 127.0.0.1 바인딩(application.yaml)"이 먼저 제한한다.
 */
@Configuration
public class ActuatorSecurityConfig {

    @Bean
    @Order(0) // 화면/API 체인보다 먼저
    public SecurityFilterChain actuatorFilterChain(HttpSecurity http) throws Exception {
        http
            .securityMatcher(EndpointRequest.toAnyEndpoint())
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(EndpointRequest.to("health", "prometheus")).permitAll()
                .anyRequest().denyAll()
            )
            // sendError를 쓰면 /error로 다시 디스패치되어 화면용 체인이 로그인 페이지로 리다이렉트한다. 상태 코드만 쓴다.
            .exceptionHandling(ex -> ex.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.FORBIDDEN)));
        return http.build();
    }
}
