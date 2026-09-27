package demo.order_hub_system.common.exception;

/**
 * 이미 존재하는 값과 충돌할 때(아이디/이메일/상품명 중복) 던지는 예외 → API에서 409 DUPLICATE로 변환된다.
 *
 * 400이 아니라 409인 이유:
 *   요청 형식은 올바르지만 "현재 서버에 있는 데이터와 충돌"하기 때문이다.
 *   (400은 값 자체가 잘못된 경우, 409는 현재 상태와 충돌하는 경우 — study/study_20260927_2.md "상태 코드 선택 기준")
 *
 * IllegalArgumentException을 상속하는 이유는 ResourceNotFoundException과 같다 (기존 코드/테스트 하위 호환).
 */
public class DuplicateResourceException extends IllegalArgumentException {

    public DuplicateResourceException(String message) {
        super(message);
    }
}
