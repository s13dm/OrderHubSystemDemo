package demo.order_hub_system.common.api;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 모든 API 에러 응답의 공통 본문 — { "code", "message", "fieldErrors"(검증 실패 시에만) }
 *
 * record로 만든 이유: 값을 담아 나르기만 하는 불변 객체라 getter/생성자를 직접 쓸 필요가 없다.
 * fieldErrors가 null이면 JSON에서 아예 빼서(NON_NULL) 검증 실패가 아닌 응답이 단순하게 유지된다.
 * (명세: result/api-spec.md 3장)
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiErrorResponse(String code, String message, List<FieldError> fieldErrors) {

    /** 폼 입력칸 옆에 오류를 붙일 수 있도록 필드 단위로 내려주는 검증 오류 */
    public record FieldError(String field, String message) {
    }

    public static ApiErrorResponse of(ApiErrorCode code, String message) {
        return new ApiErrorResponse(code.name(), message, null);
    }

    public static ApiErrorResponse of(ApiErrorCode code) {
        return of(code, code.getDefaultMessage());
    }
}
