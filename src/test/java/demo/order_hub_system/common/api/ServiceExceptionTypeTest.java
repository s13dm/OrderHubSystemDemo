package demo.order_hub_system.common.api;

import demo.order_hub_system.common.exception.DuplicateResourceException;
import demo.order_hub_system.common.exception.ResourceNotFoundException;
import demo.order_hub_system.order.service.OrderService;
import demo.order_hub_system.product.service.ProductService;
import demo.order_hub_system.user.dto.RegisterRequest;
import demo.order_hub_system.user.service.UserService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 서비스가 "찾을 수 없음"/"중복"을 세분화된 예외로 던지는지 검증하는 테스트
 *
 * 문제 상황(수정 전):
 *   서비스는 조회 실패, 아이디/이메일 중복, 비밀번호 불일치를 모두 IllegalArgumentException 하나로 던져서
 *   API에서 404 / 409 / 400을 구분해 응답할 수 없었다.
 *
 * 수정 내용:
 *   조회 실패는 ResourceNotFoundException, 중복은 DuplicateResourceException으로 던진다.
 *   두 예외 모두 IllegalArgumentException을 상속하므로 기존 코드/테스트(catch, assertThrows)는 그대로 동작한다.
 *   비밀번호 불일치는 "값 자체가 잘못된" 400이라 IllegalArgumentException 그대로 둔다.
 *
 * 이 테스트가 검증하는 것:
 *   - 세분화 예외가 IllegalArgumentException의 하위 타입이다 (하위 호환)
 *   - 실제 서비스 호출에서 해당 예외가 던져진다
 *
 * (참고: study/study_20260927_2.md "에러 응답을 어떻게 설계할까")
 */
@SpringBootTest
@Transactional
class ServiceExceptionTypeTest {

    @Autowired
    private ProductService productService;
    @Autowired
    private UserService userService;
    @Autowired
    private OrderService orderService;

    private RegisterRequest registerRequest(String username, String email) {
        RegisterRequest req = new RegisterRequest();
        req.setUsername(username);
        req.setPassword("secret1");
        req.setConfirmPassword("secret1");
        req.setEmail(email);
        return req;
    }

    @Test
    @DisplayName("세분화 예외는 IllegalArgumentException의 하위 타입이다 (기존 catch/테스트 하위 호환)")
    void newExceptions_extendIllegalArgumentException() {
        assertThat(new ResourceNotFoundException("x")).isInstanceOf(IllegalArgumentException.class);
        assertThat(new DuplicateResourceException("x")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("없는 상품 조회 → ResourceNotFoundException")
    void getProduct_notFound() {
        assertThatThrownBy(() -> productService.getProduct(999_999L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("상품을 찾을 수 없습니다");
    }

    @Test
    @DisplayName("없는 주문 조회 → ResourceNotFoundException")
    void getOrder_notFound() {
        userService.register(registerRequest("exc_type_user", "exc_type_user@test.com"));

        assertThatThrownBy(() -> orderService.getOrder(999_999L, "exc_type_user"))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("주문을 찾을 수 없습니다");
    }

    @Test
    @DisplayName("이미 사용 중인 아이디로 가입 → DuplicateResourceException")
    void register_duplicateUsername() {
        userService.register(registerRequest("exc_dup_user", "exc_dup_user@test.com"));

        assertThatThrownBy(() -> userService.register(registerRequest("exc_dup_user", "other@test.com")))
                .isInstanceOf(DuplicateResourceException.class)
                .hasMessage("이미 사용 중인 아이디입니다");
    }

    @Test
    @DisplayName("이미 사용 중인 이메일로 가입 → DuplicateResourceException")
    void register_duplicateEmail() {
        userService.register(registerRequest("exc_dup_mail1", "exc_dup_mail@test.com"));

        assertThatThrownBy(() -> userService.register(registerRequest("exc_dup_mail2", "exc_dup_mail@test.com")))
                .isInstanceOf(DuplicateResourceException.class)
                .hasMessage("이미 사용 중인 이메일입니다");
    }

    @Test
    @DisplayName("비밀번호 불일치는 그대로 IllegalArgumentException (400)")
    void register_passwordMismatch_staysIllegalArgument() {
        RegisterRequest req = registerRequest("exc_pw_user", "exc_pw_user@test.com");
        req.setConfirmPassword("different");

        assertThatThrownBy(() -> userService.register(req))
                .isExactlyInstanceOf(IllegalArgumentException.class)
                .hasMessage("비밀번호가 일치하지 않습니다");
    }
}
