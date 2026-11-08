package demo.order_hub_system.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 모든 /api 응답에 XSRF-TOKEN 쿠키가 실리도록 CSRF 토큰을 강제로 "읽어 두는" 필터
 *
 * 수정 전 문제:
 *   Spring Security 6+ 는 CSRF 토큰을 지연 로딩한다. 토큰을 읽는 코드(폼 렌더링 등)가 없으면 쿠키가 발급되지 않아,
 *   JS 클라이언트가 첫 GET 요청만으로는 X-XSRF-TOKEN 헤더에 실을 값을 얻을 수 없다.
 * 수정 내용:
 *   요청마다 토큰의 값을 한 번 읽어(getToken) 쿠키 저장을 트리거한다. 401 응답에도 쿠키가 실리므로
 *   앱 시작 시 GET /api/auth/me(→ 401)만 호출해도 쿠키를 확보할 수 있다. (명세 2장)
 *
 * @Component 로 등록하지 않는 이유:
 *   빈으로 등록하면 Spring Boot가 이 필터를 모든 요청(/api 밖 포함)에 자동 적용해 버린다.
 *   /api/** 보안 체인 안에서만 동작해야 하므로 ApiSecurityConfig에서 직접 생성해 추가한다.
 */
final class CsrfCookieFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        // CsrfFilter가 요청 속성에 넣어 둔 (지연) 토큰 - 값을 읽는 순간 쿠키 저장소에 기록된다
        CsrfToken csrfToken = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
        if (csrfToken != null) {
            csrfToken.getToken();
        }
        filterChain.doFilter(request, response);
    }
}
