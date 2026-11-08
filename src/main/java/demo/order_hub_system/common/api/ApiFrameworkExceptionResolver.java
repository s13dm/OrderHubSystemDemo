package demo.order_hub_system.common.api;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.ErrorResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;

import java.io.IOException;

/**
 * 컨트롤러에 도달하지 못한 /api/** 요청의 프레임워크 예외(405 / 415 / 404)를 JSON으로 바꾸는 리졸버
 *
 * 수정 전 문제:
 *   허용되지 않는 메서드(POST만 되는 곳에 GET 등), 지원하지 않는 Content-Type, 존재하지 않는 경로 요청은
 *   "어느 컨트롤러도 매칭되지 않은" 상태라 핸들러가 null이다. @RestControllerAdvice(annotations = RestController.class)는
 *   핸들러의 타입으로 적용 여부를 판단하므로 핸들러가 없으면 적용되지 않는다 → 본문 없는 기본 에러 응답이 나가
 *   클라이언트가 공통 에러 형식({code, message})으로 파싱할 수 없었다.
 *   (범위 제한을 풀면 기존 Thymeleaf 컨트롤러 예외까지 JSON으로 바뀌어 화면이 깨지므로 풀 수 없다.)
 * 수정 내용:
 *   HandlerExceptionResolver를 직접 두어 "/api/** 경로 + 컨트롤러 메서드(HandlerMethod)가 아닌 곳에서 난
 *   ErrorResponse 예외"만 골라 JSON으로 응답한다. 처리 대상이 아니면 null을 반환해 다음 리졸버에게 넘긴다
 *   (null = "나는 처리하지 않음"이라는 HandlerExceptionResolver의 표준 약속).
 *
 * 컨트롤러 메서드에서 난 ErrorResponse 예외는 HandlerMethod가 있으므로 여기서 가로채지 않고
 * ApiExceptionHandler가 처리한다 (예: MethodArgumentNotValidException은 필드별 오류를 담아야 하므로).
 */
@Component
@RequiredArgsConstructor
public class ApiFrameworkExceptionResolver implements HandlerExceptionResolver, Ordered {

    private static final Logger log = LoggerFactory.getLogger(ApiFrameworkExceptionResolver.class);

    private final ApiErrorWriter apiErrorWriter;

    @Override
    public ModelAndView resolveException(HttpServletRequest request, HttpServletResponse response,
                                         Object handler, Exception ex) {
        boolean apiRequest = request.getRequestURI().startsWith("/api/");
        if (!apiRequest || handler instanceof HandlerMethod || !(ex instanceof ErrorResponse errorResponse)) {
            return null; // 처리 대상 아님 → 다음 리졸버(기존 동작)로 위임
        }
        try {
            ApiErrorCode code = ApiErrorCode.fromStatus(errorResponse.getStatusCode());
            apiErrorWriter.write(response, code);
        } catch (IOException ioException) {
            log.warn("에러 응답 작성 실패", ioException);
            return null;
        }
        return new ModelAndView(); // 빈 ModelAndView = "응답을 직접 처리했으니 뷰 렌더링 하지 말 것"
    }

    /** 기본 리졸버(DefaultHandlerExceptionResolver 등)보다 먼저 실행되어야 본문 없는 기본 응답이 나가지 않는다 */
    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
