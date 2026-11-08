package demo.order_hub_system.user.dto;

import demo.order_hub_system.user.validation.MaxUtf8Bytes;
import jakarta.validation.constraints.*;
import lombok.Data;

/**
 * 회원가입 요청 데이터를 담는 DTO(Data Transfer Object)
 *
 * DTO란?
 *   - 계층 간 데이터 전달을 위한 전용 클래스
 *   - 엔티티(User)를 직접 노출하지 않고, 필요한 데이터만 담아서 전달
 *   - 유효성 검사 어노테이션을 붙여 입력값을 검증하는 역할도 함
 *
 * @Data (Lombok):
 *   - @Getter + @Setter + @ToString + @EqualsAndHashCode + @RequiredArgsConstructor
 *   - DTO처럼 단순 데이터 홀더에 주로 사용
 *
 * Bean Validation (jakarta.validation):
 *   - @Valid 어노테이션과 함께 사용하면 Spring이 자동으로 검증 실행
 *   - 검증 실패 시 BindingResult에 오류 정보가 담김
 */
@Data
public class RegisterRequest {

    /**
     * @NotBlank : null, 빈 문자열(""), 공백만 있는 문자열(" ") 모두 거부
     *             (참고: @NotNull은 null만, @NotEmpty는 null+빈문자열만 거부)
     * @Size     : 문자열 길이 범위 검사
     */
    @NotBlank(message = "아이디를 입력해주세요")
    @Size(min = 3, max = 50, message = "아이디는 3~50자 사이여야 합니다")
    private String username;

    // password-policy-20261108: 최소 6자 → 8자로 상향. 화면 안내는 "영문·숫자 조합"이었지만 서버가 강제하지 않아 어긋나 있었음
    //   (조합/아이디 포함 검사는 하지 않기로 결정). 최대는 BCrypt가 앞 72바이트만 쓰므로 글자 수가 아닌 바이트로 제한
    @NotBlank(message = "비밀번호를 입력해주세요")
    @Size(min = 8, message = "비밀번호는 8자 이상이어야 합니다")
    @MaxUtf8Bytes(value = 72, message = "비밀번호는 영문 기준 72자(한글은 24자)를 넘을 수 없습니다")
    private String password;

    // 비밀번호 일치 여부 확인용 - Bean Validation 어노테이션 없이 서비스 계층에서 직접 비교
    @NotBlank(message = "비밀번호 확인을 입력해주세요")
    private String confirmPassword;

    /**
     * @Email : 이메일 형식 검사 (@ 포함, 도메인 포함 여부 등)
     */
    @NotBlank(message = "이메일을 입력해주세요")
    @Email(message = "올바른 이메일 형식이 아닙니다")
    private String email;
}
