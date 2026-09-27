package demo.order_hub_system.common.exception;

/**
 * 조회하려는 자원(주문/상품/사용자 등)이 없을 때 던지는 예외 → API에서 404 NOT_FOUND로 변환된다.
 *
 * 수정 전 문제:
 *   서비스가 "찾을 수 없음"을 IllegalArgumentException으로 던졌는데, 같은 예외를 "값이 잘못됨"(400)에도 써서
 *   API가 두 상황을 구분해 상태 코드를 줄 수 없었다.
 *
 * 왜 IllegalArgumentException을 상속하는가:
 *   기존 코드의 catch(IllegalArgumentException)와 테스트의 assertThrows(IllegalArgumentException.class, ...)가
 *   하나도 깨지지 않게 하기 위해서다. 전체를 한 번에 바꾸지 않고 점진적으로 세분화할 수 있다.
 *   (예외 → 상태 코드 변환은 ApiExceptionHandler에서 구체적인 예외를 먼저 매핑한다)
 *
 * (참고: study/study_20260927_2.md "에러 응답을 어떻게 설계할까")
 */
public class ResourceNotFoundException extends IllegalArgumentException {

    public ResourceNotFoundException(String message) {
        super(message);
    }
}
