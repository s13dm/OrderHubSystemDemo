package demo.order_hub_system.common.api;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

/**
 * API 에러 코드 목록 — HTTP 상태 코드와 1:1로 묶어 한곳에서 관리한다.
 *
 * 왜 enum으로 모았는가:
 *   상태 코드와 code 문자열이 핸들러/Security 응답 곳곳에 흩어져 있으면 오타나 불일치가 생기기 쉽다.
 *   클라이언트는 message가 아니라 이 code로 분기하므로(message는 바뀔 수 있음) code는 "계약"이다.
 *   (명세: result/api-spec.md 3장 / 개념: study/study_20260927_2.md "에러 응답을 어떻게 설계할까")
 */
public enum ApiErrorCode {

    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "입력값이 올바르지 않습니다"),
    BAD_REQUEST(HttpStatus.BAD_REQUEST, "잘못된 요청입니다"),
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다"),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "아이디 또는 비밀번호가 올바르지 않습니다"),
    // login-lockout-20261108: 로그인 연속 실패로 잠긴 계정 (423 Locked). 구체적인 시간은 핸들러가 메시지로 채움
    ACCOUNT_LOCKED(HttpStatus.LOCKED, "로그인 시도가 너무 많아 계정이 잠겼습니다. 잠시 후 다시 시도해 주세요"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "접근 권한이 없습니다"),
    CSRF_INVALID(HttpStatus.FORBIDDEN, "보안 토큰이 올바르지 않습니다. 페이지를 새로고침한 뒤 다시 시도해 주세요"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "요청한 자원을 찾을 수 없습니다"),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "허용되지 않는 요청 방식입니다"),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "지원하지 않는 요청 형식입니다"),
    DUPLICATE(HttpStatus.CONFLICT, "이미 존재하는 값입니다"),
    INVALID_STATE(HttpStatus.CONFLICT, "현재 상태에서는 처리할 수 없는 요청입니다"),
    CONCURRENT_MODIFICATION(HttpStatus.CONFLICT, "다른 사용자가 동시에 처리했습니다. 다시 시도해 주세요"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "서버 오류가 발생했습니다. 잠시 후 다시 시도해 주세요");

    private final HttpStatus status;
    private final String defaultMessage;   // 서버가 별도 메시지를 주지 않을 때 쓰는 기본 안내 문구

    ApiErrorCode(HttpStatus status, String defaultMessage) {
        this.status = status;
        this.defaultMessage = defaultMessage;
    }

    /**
     * Spring MVC가 던지는 표준 예외(ErrorResponse)의 상태 코드를 우리 에러 코드로 옮긴다.
     * 정의하지 않은 4xx는 BAD_REQUEST, 그 외는 INTERNAL_ERROR로 처리한다.
     */
    public static ApiErrorCode fromStatus(HttpStatusCode status) {
        return switch (status.value()) {
            case 404 -> NOT_FOUND;
            case 405 -> METHOD_NOT_ALLOWED;
            case 415 -> UNSUPPORTED_MEDIA_TYPE;
            default -> status.is4xxClientError() ? BAD_REQUEST : INTERNAL_ERROR;
        };
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getDefaultMessage() {
        return defaultMessage;
    }
}
