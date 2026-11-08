package demo.order_hub_system.user.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import java.nio.charset.StandardCharsets;

/**
 * [password-policy-20261108] {@link MaxUtf8Bytes} 검증 구현
 *
 * String.getBytes(UTF_8).length로 실제 저장/해시에 쓰이는 바이트 수를 센다.
 * (String.length()는 UTF-16 글자 수라 BCrypt의 72바이트 한계와 기준이 다르다)
 */
public class MaxUtf8BytesValidator implements ConstraintValidator<MaxUtf8Bytes, String> {

    private int max;

    @Override
    public void initialize(MaxUtf8Bytes annotation) {
        this.max = annotation.value();
    }

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        // null은 @NotBlank가 처리하므로 여기서는 통과
        return value == null || value.getBytes(StandardCharsets.UTF_8).length <= max;
    }
}
