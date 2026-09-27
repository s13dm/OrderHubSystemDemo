package demo.order_hub_system.common.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import demo.order_hub_system.common.exception.DuplicateResourceException;
import demo.order_hub_system.common.exception.ResourceNotFoundException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * API 기반 장치(공통 예외 처리 / Security JSON 응답 / CSRF) 검증 전용 임시 컨트롤러 — 테스트 클래스패스에만 존재
 *
 * 왜 이런 컨트롤러가 필요한가:
 *   1단계 시점에는 실제 /api/** 엔드포인트가 아직 없다. 기반 장치가 제대로 동작하는지 보려면
 *   "특정 예외를 던지는 주소"가 필요하므로, 실제 서비스 코드를 건드리지 않고 테스트 안에서만
 *   가짜 엔드포인트를 만들어 쓴다. src/test 아래에 있으므로 실제 앱에는 포함되지 않는다.
 *   (각 예외 → 상태 코드 매핑은 result/api-spec.md 3장 참고)
 */
@RestController
@RequestMapping("/api/test")
public class ApiTestController {

    /** 정상 응답 - 인증된 사용자가 접근 가능한지, 응답에 CSRF 쿠키가 실리는지 확인용 */
    @GetMapping("/ok")
    public String ok() {
        return "ok";
    }

    /** 상태를 바꾸는 요청(POST) - CSRF 검사 대상 */
    @PostMapping("/write")
    public String write() {
        return "written";
    }

    @GetMapping("/not-found")
    public String notFound() {
        throw new ResourceNotFoundException("주문을 찾을 수 없습니다");
    }

    @GetMapping("/duplicate")
    public String duplicate() {
        throw new DuplicateResourceException("이미 사용 중인 아이디입니다");
    }

    @GetMapping("/bad-request")
    public String badRequest() {
        throw new IllegalArgumentException("비밀번호가 일치하지 않습니다");
    }

    @GetMapping("/invalid-state")
    public String invalidState() {
        throw new IllegalStateException("재고가 부족합니다 (상품: 테스트, 현재 재고: 1개)");
    }

    @GetMapping("/forbidden")
    public String forbidden() {
        throw new AccessDeniedException("관리자만 상태를 변경할 수 있습니다");
    }

    @GetMapping("/conflict")
    public String conflict() {
        throw new ObjectOptimisticLockingFailureException("Product", 1L);
    }

    /** 예상 밖 예외 - 내부 메시지가 응답으로 새어 나가면 안 된다 */
    @GetMapping("/boom")
    public String boom() {
        throw new RuntimeException("SQL syntax error near 'secret_table'");
    }

    /** Bean Validation 실패 재현용 요청 본문 */
    public record ValidateRequest(
            @NotBlank(message = "이름을 입력해주세요") String name,
            @Min(value = 1, message = "수량은 1 이상이어야 합니다") Integer quantity) {
    }

    @PostMapping("/validate")
    public String validate(@Valid @RequestBody ValidateRequest request) {
        return "valid";
    }
}
