package demo.order_hub_system.config;

import demo.order_hub_system.common.api.ApiErrorCode;
import demo.order_hub_system.common.api.ApiErrorWriter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * /api/** 요청의 인증/인가 실패를 HTTP 상태 코드 + JSON으로 응답하는 핸들러
 *
 * 수정 전 문제:
 *   기존 formLogin 설정은 미인증 요청을 로그인 페이지로 302 리다이렉트한다. 브라우저 fetch는 리다이렉트를 따라가
 *   로그인 HTML을 응답으로 받아버려 "로그인이 필요하다"는 사실을 구분할 수 없다. 접근 거부도 403 HTML 에러 페이지다.
 * 수정 내용:
 *   미인증 → 401 UNAUTHENTICATED, 권한 없음 → 403 FORBIDDEN, CSRF 실패 → 403 CSRF_INVALID (모두 JSON)
 *
 * 왜 @RestControllerAdvice가 아니라 별도 핸들러인가:
 *   Security 예외는 서블릿 "필터" 단계에서 발생해 Spring MVC(DispatcherServlet)까지 가지 못하므로
 *   @ExceptionHandler가 잡을 수 없다. 그래서 Security가 제공하는 확장점(EntryPoint/AccessDeniedHandler)에서
 *   직접 응답을 써야 한다. (서비스가 던지는 AccessDeniedException은 MVC 안이라 ApiExceptionHandler가 처리)
 *
 * 클라이언트 처리 기준: 401 → 로그인 화면으로 이동, 403 → "권한이 없습니다" 안내 (study/study_20260927_2.md "401 vs 403")
 */
@Component
@RequiredArgsConstructor
public class ApiSecurityHandlers implements AuthenticationEntryPoint, AccessDeniedHandler {

    // 에러 응답 JSON을 직접 써주는 공용 컴포넌트 (Security 필터 단계 / 리졸버에서 함께 사용)
    private final ApiErrorWriter apiErrorWriter;

    /** 인증되지 않은 사용자가 보호된 /api 경로에 접근 → 401 */
    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        apiErrorWriter.write(response, ApiErrorCode.UNAUTHENTICATED);
    }

    /** 인증은 됐지만 접근이 거부됨 → 403. CSRF 토큰 검사 실패는 별도 코드로 구분해 클라이언트가 원인을 알 수 있게 한다 */
    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException accessDeniedException) throws IOException {
        // CsrfException은 AccessDeniedException의 하위 타입 - 토큰 누락/불일치일 때 Security가 던진다
        ApiErrorCode code = (accessDeniedException instanceof CsrfException)
                ? ApiErrorCode.CSRF_INVALID
                : ApiErrorCode.FORBIDDEN;
        apiErrorWriter.write(response, code);
    }
}
