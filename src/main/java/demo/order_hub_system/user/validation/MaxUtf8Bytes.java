package demo.order_hub_system.user.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * [password-policy-20261108] 문자열의 UTF-8 바이트 길이 상한 검사
 *
 * 이유: BCrypt는 입력의 앞 72바이트만 사용한다. @Size는 "글자 수"만 세서 한글(글자당 3바이트)이
 * 섞이면 글자 수는 짧아도 72바이트를 넘길 수 있다. 바이트 기준으로 막아야 뒤쪽이 조용히 무시되는 일이 없다.
 * null은 통과시킨다 (필수 여부는 @NotBlank가 담당 - 검사 책임을 분리).
 */
@Documented
@Constraint(validatedBy = MaxUtf8BytesValidator.class)
@Target({ElementType.FIELD})
@Retention(RetentionPolicy.RUNTIME)
public @interface MaxUtf8Bytes {

    /** 허용하는 최대 바이트 수 */
    int value();

    String message() default "허용 길이를 넘었습니다";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
