package demo.order_hub_system.common.api;

import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

/**
 * 에러 응답(JSON)을 서블릿 응답에 직접 써주는 공용 컴포넌트
 *
 * 왜 필요한가:
 *   @RestControllerAdvice는 "컨트롤러 안"에서 난 예외만 다룰 수 있다. Security 필터 단계의 401/403,
 *   그리고 매칭되는 컨트롤러가 없는 요청(405/415/404)은 컨트롤러에 도달하기 전이라 응답 본문을 직접 써야 한다.
 *   그 코드가 두 곳(ApiSecurityHandlers, ApiFrameworkExceptionResolver)에서 똑같이 필요하므로 한곳에 모았다.
 */
@Component
@RequiredArgsConstructor
public class ApiErrorWriter {

    // Jackson 3 (Spring Boot 4) - 에러 응답 record를 JSON 문자열로 변환
    private final ObjectMapper objectMapper;

    public void write(HttpServletResponse response, ApiErrorCode code) throws IOException {
        write(response, code, ApiErrorResponse.of(code));
    }

    public void write(HttpServletResponse response, ApiErrorCode code, ApiErrorResponse body) throws IOException {
        response.setStatus(code.getStatus().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8"); // 한글 메시지 깨짐 방지
        response.getWriter().write(objectMapper.writeValueAsString(body));
    }
}
