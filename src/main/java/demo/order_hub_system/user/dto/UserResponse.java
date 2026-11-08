package demo.order_hub_system.user.dto;

import demo.order_hub_system.user.entity.User;

/**
 * API 응답용 사용자 정보 — { "username", "email", "role" }
 *
 * User 엔티티를 그대로 JSON으로 반환하지 않는 이유:
 *   엔티티에는 password(BCrypt 해시)가 들어 있어 응답에 섞이면 안 된다. 그리고 엔티티 필드가 바뀔 때마다
 *   API 응답이 함께 바뀌어 API 클라이언트가 깨질 수 있다. 응답에 보낼 필드만 담은 전용 DTO를 두면
 *   "무엇을 노출하는가"가 코드에 명시되고 password는 애초에 담을 수 없다.
 *   (명세: result/api-spec.md 6장 UserResponse / 개념: study/study_20260927_2.md "DTO 분리")
 *
 * record: 값을 담아 나르기만 하는 불변 객체라 getter/생성자를 직접 쓰지 않아도 된다.
 */
public record UserResponse(String username, String email, User.Role role) {

    public static UserResponse from(User user) {
        return new UserResponse(user.getUsername(), user.getEmail(), user.getRole());
    }
}
