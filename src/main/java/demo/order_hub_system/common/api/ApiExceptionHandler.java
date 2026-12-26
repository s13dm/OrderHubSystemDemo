package demo.order_hub_system.common.api;

import demo.order_hub_system.common.metrics.BusinessMetrics;
import demo.order_hub_system.user.service.LoginAttemptService;
import demo.order_hub_system.common.exception.DuplicateResourceException;
import demo.order_hub_system.common.exception.ResourceNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;

/**
 * REST API(@RestController) 전용 공통 예외 처리기 — 예외를 상태 코드 + {code, message}로 한곳에서 변환한다.
 *
 * 수정 전 문제:
 *   기존 컨트롤러는 예외마다 try-catch로 Flash 메시지/폼 재렌더링을 했다. REST API에는 그런 화면이 없어서
 *   서비스 예외가 그대로 전파되면 500이 되고, 새 엔드포인트를 만들 때마다 catch를 빠뜨릴 위험도 있었다.
 * 수정 내용:
 *   예외 → HTTP 상태/에러 코드 변환을 이 클래스 한곳에 모았다. 새 엔드포인트는 예외 처리 코드를 쓰지 않아도 된다.
 *
 * annotations = RestController.class 로 범위를 제한한 이유:
 *   병행 기간 동안 기존 Thymeleaf @Controller들은 자신의 try-catch/화면 흐름을 그대로 써야 한다.
 *   제한하지 않으면 그쪽 예외까지 JSON으로 바뀌어 화면이 깨진다.
 *
 * 핸들러 선택 규칙: Spring은 "가장 구체적인(가까운) 예외 타입"의 핸들러를 고른다.
 *   그래서 IllegalArgumentException 핸들러(400)가 있어도, 그 하위인 ResourceNotFoundException(404) /
 *   DuplicateResourceException(409)은 각자의 핸들러로 간다.
 *
 * (명세: result/api-spec.md 3장 / 참고: study/study_20260927_2.md "에러 응답을 어떻게 설계할까")
 */
@RestControllerAdvice(annotations = org.springframework.web.bind.annotation.RestController.class)
public class ApiExceptionHandler {

    private final BusinessMetrics businessMetrics;

    public ApiExceptionHandler(BusinessMetrics businessMetrics) {
        this.businessMetrics = businessMetrics;
    }

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /**
     * Bean Validation 실패(@Valid @RequestBody) → 400 + 필드별 오류
     *
     * 폼 입력칸 옆에 "어느 필드가 왜 틀렸는지" 붙일 수 있도록 fieldErrors에 필드 단위로 담는다.
     * (1단계에서는 본문을 받는 API가 없어 테스트할 수 없어서 미뤄 두었다가, 회원가입/로그인 API와 함께 추가했다)
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleValidation(MethodArgumentNotValidException e) {
        List<ApiErrorResponse.FieldError> fieldErrors = e.getBindingResult().getFieldErrors().stream()
                .map(fe -> new ApiErrorResponse.FieldError(fe.getField(), fe.getDefaultMessage()))
                .toList();
        return respond(ApiErrorCode.VALIDATION_FAILED,
                new ApiErrorResponse(ApiErrorCode.VALIDATION_FAILED.name(),
                        ApiErrorCode.VALIDATION_FAILED.getDefaultMessage(), fieldErrors));
    }

    /** JSON 문법 오류, 타입 불일치(예: 잘못된 enum 값) 등 요청 본문을 읽을 수 없는 경우 → 400 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleUnreadable(HttpMessageNotReadableException e) {
        // 파서의 원문 메시지에는 내부 클래스명 등이 섞여 있어 그대로 노출하지 않고 고정 문구를 쓴다
        return respond(ApiErrorCode.BAD_REQUEST,
                ApiErrorResponse.of(ApiErrorCode.BAD_REQUEST, "요청 본문을 읽을 수 없습니다"));
    }

    /**
     * 로그인 인증 실패(아이디/비밀번호 불일치) → 401 INVALID_CREDENTIALS
     *
     * 예외에 담긴 메시지를 쓰지 않고 항상 같은 고정 문구를 준다:
     *   "없는 아이디"와 "틀린 비밀번호"를 응답으로 구분할 수 있으면 공격자가 존재하는 계정을 알아낼 수 있다(사용자 열거).
     *   (DaoAuthenticationProvider도 UsernameNotFoundException을 BadCredentialsException으로 바꿔 던져 이를 돕는다)
     * 여기는 컨트롤러 안(로그인 API)에서 난 인증 예외만 다룬다. 보호된 경로에 미인증으로 접근한 401은
     * 서블릿 필터 단계라 ApiSecurityHandlers가 UNAUTHENTICATED로 처리한다 (둘은 code가 다르다).
     */
    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiErrorResponse> handleAuthentication(AuthenticationException e) {
        return respond(ApiErrorCode.INVALID_CREDENTIALS, ApiErrorResponse.of(ApiErrorCode.INVALID_CREDENTIALS));
    }

    /**
     * login-lockout-20261108: 잠긴 계정 → 423 ACCOUNT_LOCKED
     * LockedException은 AuthenticationException의 하위 타입이라, 더 구체적인 이 핸들러가 위의 401 핸들러보다 먼저 선택된다.
     * 잠금 안내는 5회 연속 실패한 "존재하는 계정"에만 나가므로 이 시점에 계정 존재가 드러나는 것은 정책상 허용(사용자 결정).
     */
    @ExceptionHandler(LockedException.class)
    public ResponseEntity<ApiErrorResponse> handleLocked(LockedException e) {
        return respond(ApiErrorCode.ACCOUNT_LOCKED,
                ApiErrorResponse.of(ApiErrorCode.ACCOUNT_LOCKED, LoginAttemptService.lockedMessage()));
    }

    /** 조회 실패 → 404 */
    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNotFound(ResourceNotFoundException e) {
        return respond(ApiErrorCode.NOT_FOUND, ApiErrorResponse.of(ApiErrorCode.NOT_FOUND, e.getMessage()));
    }

    /** 중복 → 409 (요청은 올바르지만 현재 데이터와 충돌) */
    @ExceptionHandler(DuplicateResourceException.class)
    public ResponseEntity<ApiErrorResponse> handleDuplicate(DuplicateResourceException e) {
        return respond(ApiErrorCode.DUPLICATE, ApiErrorResponse.of(ApiErrorCode.DUPLICATE, e.getMessage()));
    }

    /** 값 자체가 잘못됨(비밀번호 불일치 등) → 400. 위 두 하위 예외는 더 구체적인 핸들러가 먼저 처리한다 */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiErrorResponse> handleIllegalArgument(IllegalArgumentException e) {
        return respond(ApiErrorCode.BAD_REQUEST, ApiErrorResponse.of(ApiErrorCode.BAD_REQUEST, e.getMessage()));
    }

    /** 재고 부족, 이미 취소된 주문, 완료된 주문 취소 불가 등 "현재 상태와 충돌" → 409 */
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ApiErrorResponse> handleIllegalState(IllegalStateException e) {
        return respond(ApiErrorCode.INVALID_STATE, ApiErrorResponse.of(ApiErrorCode.INVALID_STATE, e.getMessage()));
    }

    /**
     * 낙관적 락 충돌 → 409. 자동 재시도는 하지 않고 안내만 한다 (study/study_20260927.md §4).
     * 예외 원문(엔티티명/id 포함)은 노출하지 않고 고정 문구를 쓴다.
     */
    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<ApiErrorResponse> handleOptimisticLock(ObjectOptimisticLockingFailureException e) {
        businessMetrics.optimisticLockConflict(); // observability-metrics-20261226
        return respond(ApiErrorCode.CONCURRENT_MODIFICATION, ApiErrorResponse.of(ApiErrorCode.CONCURRENT_MODIFICATION));
    }

    /**
     * 서비스 계층이 던지는 권한 오류(타인 주문 접근, 관리자 전용 기능) → 403
     * (URL 단위 접근 거부와 CSRF 실패는 서블릿 필터 단계라 여기까지 오지 않고 ApiSecurityHandlers가 처리한다)
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiErrorResponse> handleAccessDenied(AccessDeniedException e) {
        return respond(ApiErrorCode.FORBIDDEN, ApiErrorResponse.of(ApiErrorCode.FORBIDDEN, e.getMessage()));
    }

    /**
     * 그 외 모든 예외 → 500, 내부 정보는 노출하지 않는다.
     *
     * Spring MVC가 던지는 표준 예외 중 컨트롤러 메서드 실행 중에 나는 것(필수 파라미터 누락 400 등)은
     * ErrorResponse 인터페이스를 구현하고 자기 상태 코드를 알고 있다. 이것까지 500으로 뭉개면 안 되므로
     * 원래 상태 코드를 살려서 매핑한다.
     * (매칭되는 컨트롤러 자체가 없어서 여기까지 오지 못하는 405/415/404는 ApiFrameworkExceptionResolver가 처리)
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleException(Exception e) {
        if (e instanceof ErrorResponse errorResponse) {
            return ResponseEntity.status(errorResponse.getStatusCode())
                    .body(ApiErrorResponse.of(ApiErrorCode.fromStatus(errorResponse.getStatusCode())));
        }
        // 원인 추적은 서버 로그(스택 트레이스)로만 하고, 응답에는 일반 문구만 준다 (SQL/클래스명 등 내부 정보 노출 방지)
        log.error("처리되지 않은 예외", e);
        return respond(ApiErrorCode.INTERNAL_ERROR, ApiErrorResponse.of(ApiErrorCode.INTERNAL_ERROR));
    }

    private ResponseEntity<ApiErrorResponse> respond(ApiErrorCode code, ApiErrorResponse body) {
        return ResponseEntity.status(code.getStatus()).body(body);
    }
}
