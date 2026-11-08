package demo.order_hub_system.user.dto;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * [password-policy-20261108] 회원가입 비밀번호 정책 검증 테스트
 *
 * 정책(사용자 결정): 최소 8자 / 문자 조합은 검사하지 않음 / 아이디 포함 여부는 검사하지 않음.
 * 최대 길이는 BCrypt가 72바이트까지만 처리하기 때문에 추가했다 (한글은 글자당 3바이트).
 *
 * 스프링 컨텍스트 없이 Bean Validation만 돌려서 빠르게 검증한다.
 * 화면/API 두 회원가입이 같은 RegisterRequest를 쓰므로 여기가 통과하면 양쪽에 같은 규칙이 적용된다.
 */
class RegisterRequestPasswordPolicyTest {

    private static final String MIN_MSG = "비밀번호는 8자 이상이어야 합니다";
    private static final String MAX_MSG = "비밀번호는 영문 기준 72자(한글은 24자)를 넘을 수 없습니다";

    private static Validator validator;

    @BeforeAll
    static void setUp() {
        validator = Validation.buildDefaultValidatorFactory().getValidator();
    }

    /** password 필드만 검증해서 위반 메시지 집합을 돌려준다 (다른 필드 오류가 섞이지 않게) */
    private Set<String> passwordViolations(String username, String password) {
        RegisterRequest req = new RegisterRequest();
        req.setUsername(username);
        req.setPassword(password);
        req.setConfirmPassword(password);
        req.setEmail("tester@test.com");
        return validator.validateProperty(req, "password").stream()
                .map(ConstraintViolation::getMessage)
                .collect(Collectors.toSet());
    }

    private Set<String> passwordViolations(String password) {
        return passwordViolations("tester", password);
    }

    // ---- 최소 길이 -----------------------------------------------------------------------------

    @Test
    @DisplayName("7자는 거부된다 (기존 6자 기준에서 8자로 상향)")
    void sevenChars_rejected() {
        assertThat(passwordViolations("abcd123")).containsExactly(MIN_MSG);
    }

    @Test
    @DisplayName("8자는 통과한다 (경계값)")
    void eightChars_accepted() {
        assertThat(passwordViolations("abcd1234")).isEmpty();
    }

    @Test
    @DisplayName("공백만 8자는 거부된다 (@NotBlank)")
    void blankOnly_rejected() {
        assertThat(passwordViolations("        ")).contains("비밀번호를 입력해주세요");
    }

    // ---- 최대 길이 (BCrypt 72바이트) --------------------------------------------------------------

    @Test
    @DisplayName("영문 72자(72바이트)는 통과, 73자는 거부된다")
    void asciiMaxBoundary() {
        assertThat(passwordViolations("a".repeat(72))).isEmpty();
        assertThat(passwordViolations("a".repeat(73))).containsExactly(MAX_MSG);
    }

    @Test
    @DisplayName("한글은 글자당 3바이트라 24자(72바이트)까지 통과, 25자는 거부된다")
    void koreanMaxBoundary() {
        assertThat(passwordViolations("가".repeat(24))).isEmpty();
        assertThat(passwordViolations("가".repeat(25))).containsExactly(MAX_MSG);
    }

    @Test
    @DisplayName("한글 8자도 최소 길이를 만족하면 통과한다")
    void koreanEightChars_accepted() {
        assertThat(passwordViolations("가나다라마바사아")).isEmpty();
    }

    // ---- 하지 않기로 결정한 검사 (회귀 방지용으로 명시) ------------------------------------------------

    @Test
    @DisplayName("문자 조합은 검사하지 않는다: 숫자만 / 같은 글자 반복도 8자면 통과")
    void noCompositionRule() {
        assertThat(passwordViolations("12345678")).isEmpty();
        assertThat(passwordViolations("aaaaaaaa")).isEmpty();
    }

    @Test
    @DisplayName("아이디가 포함되어 있어도 검사하지 않는다")
    void noUsernameContainmentRule() {
        assertThat(passwordViolations("tester", "tester123")).isEmpty();
    }
}
