package demo.order_hub_system.user.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 로그인 API(POST /api/auth/login) 요청 본문 — { "username", "password" }
 *
 * 형식 검증(빈 값 거부)만 Bean Validation으로 하고, 아이디/비밀번호가 맞는지는 AuthenticationManager가 판단한다.
 * 비밀번호 길이 같은 "형식" 규칙은 로그인에서 검사하지 않는다: 회원가입 때의 규칙(6자 이상)을 로그인에서 또 검사하면
 * "이 아이디는 존재하고 규칙은 통과했다" 같은 정보가 응답 차이로 새어 나갈 수 있고, 규칙이 바뀐 뒤에도
 * 옛 규칙으로 가입한 사용자가 로그인할 수 있어야 하기 때문이다.
 * (명세: result/api-spec.md 5-1)
 */
@Data
public class LoginRequest {

    @NotBlank(message = "아이디를 입력해주세요")
    private String username;

    @NotBlank(message = "비밀번호를 입력해주세요")
    private String password;
}
