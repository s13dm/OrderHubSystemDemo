package demo.order_hub_system.common.api;

import demo.order_hub_system.common.exception.DuplicateResourceException;
import demo.order_hub_system.common.exception.ResourceNotFoundException;
import demo.order_hub_system.user.service.UserService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * API 공통 예외 처리(@RestControllerAdvice)에 대한 테스트
 *
 * 문제 상황(수정 전):
 *   지금 컨트롤러들은 예외를 각자 try-catch로 화면 메시지로 바꾼다. REST API에는 이런 처리가 없어서
 *   서비스가 던진 예외가 그대로 전파되면 500 에러 페이지가 되고, 클라이언트가 원인을 구분할 수 없다.
 *   또한 서비스가 "찾을 수 없음"/"중복"/"불일치"를 모두 IllegalArgumentException 하나로 던져
 *   상태 코드(404/409/400)를 나눌 수 없었다.
 *
 * 수정 내용:
 *   1. ResourceNotFoundException(404), DuplicateResourceException(409)을 IllegalArgumentException을
 *      상속해서 추가 (기존 서비스 테스트가 깨지지 않음)
 *   2. @RestControllerAdvice에서 예외 → {code, message} 로 한곳에서 변환
 *   3. 매칭되는 컨트롤러가 없는 405/415/404는 ApiFrameworkExceptionResolver가 JSON으로 변환
 *
 * 이 테스트가 검증하는 것:
 *   각 예외가 result/api-spec.md 3장의 상태 코드 / code 로 변환되는지, 405가 JSON 형식으로 나오는지,
 *   예상 밖 예외(500)의 내부 메시지가 응답으로 노출되지 않는지.
 *
 * 실제 엔드포인트 GET /api/auth/me 를 쓰고, 그 뒤의 서비스(UserService)만 @MockitoBean으로 바꿔
 * 원하는 예외를 던지게 한다 (테스트 전용 가짜 컨트롤러 없음):
 *   - 요청은 실제 컨트롤러 → 예외 처리기를 그대로 통과하므로 "실제 MVC 경로에서" 예외가 변환되는지 확인된다.
 *   - 낙관적 락 충돌이나 500처럼 실제 API로는 일부러 만들기 어려운 예외도 재현할 수 있다.
 *
 * 검증 실패(fieldErrors)와 깨진 JSON 본문 처리는 요청 본문을 받는 API가 있어야 검증할 수 있으므로
 * 회원가입 API를 만드는 2-1단계에서 함께 구현/테스트한다. (result/idea.md 2단계)
 *
 * TDD로 보면: 수정 전에는 신규 예외 클래스/핸들러가 없어 컴파일부터 실패(Red)하고, 구현 후 모두 PASS(Green)한다.
 * MockMvc 구성 방식은 OrderPriceTamperingTest 참고.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@WithMockUser(username = "user1", roles = "USER")
class ApiExceptionHandlerTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    // /api/auth/me 컨트롤러가 호출하는 서비스 - 테스트마다 원하는 예외를 던지게 만든다
    @MockitoBean
    private UserService userService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    /**
     * POST 요청에 CSRF 통과용 쿠키/헤더 쌍을 붙인다 (Double Submit Cookie: 쿠키 값 == X-XSRF-TOKEN 헤더 값).
     *
     * SecurityMockMvcRequestPostProcessors.csrf()를 쓰지 않는 이유:
     *   csrf()는 공유 Spring 컨텍스트의 CsrfFilter가 가진 토큰 저장소를 테스트용으로 바꿔 버린다.
     *   같은 컨텍스트를 쓰는 다른 테스트가 그 뒤에 실행되면 "XSRF-TOKEN 쿠키가 내려간다"는 검증이
     *   실패할 수 있다(실행 순서에 따라 통과/실패가 달라지는 테스트 간 오염).
     *   이 테스트의 관심사는 CSRF가 아니라 예외 변환이므로, 실제 방식 그대로 쿠키+헤더를 실어 통과시킨다.
     */
    private static RequestPostProcessor csrfCookieAndHeader() {
        return request -> {
            request.setCookies(new Cookie("XSRF-TOKEN", "test-token"));
            request.addHeader("X-XSRF-TOKEN", "test-token");
            return request;
        };
    }

    @Test
    @DisplayName("ResourceNotFoundException → 404 NOT_FOUND, 서비스가 던진 메시지를 그대로 전달")
    void notFound() throws Exception {
        when(userService.getUser("user1")).thenThrow(new ResourceNotFoundException("사용자를 찾을 수 없습니다"));

        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("사용자를 찾을 수 없습니다"))
                .andExpect(jsonPath("$.fieldErrors").doesNotExist());
    }

    @Test
    @DisplayName("DuplicateResourceException → 409 DUPLICATE")
    void duplicate() throws Exception {
        when(userService.getUser("user1")).thenThrow(new DuplicateResourceException("이미 사용 중인 아이디입니다"));

        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE"))
                .andExpect(jsonPath("$.message").value("이미 사용 중인 아이디입니다"));
    }

    @Test
    @DisplayName("IllegalArgumentException → 400 BAD_REQUEST")
    void badRequest() throws Exception {
        when(userService.getUser("user1")).thenThrow(new IllegalArgumentException("비밀번호가 일치하지 않습니다"));

        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.message").value("비밀번호가 일치하지 않습니다"));
    }

    @Test
    @DisplayName("IllegalStateException(재고 부족 등) → 409 INVALID_STATE")
    void invalidState() throws Exception {
        when(userService.getUser("user1"))
                .thenThrow(new IllegalStateException("재고가 부족합니다 (상품: 테스트, 현재 재고: 1개)"));

        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"))
                .andExpect(jsonPath("$.message").value("재고가 부족합니다 (상품: 테스트, 현재 재고: 1개)"));
    }

    @Test
    @DisplayName("서비스가 던진 AccessDeniedException → 403 FORBIDDEN")
    void forbidden() throws Exception {
        when(userService.getUser("user1")).thenThrow(new AccessDeniedException("관리자만 상태를 변경할 수 있습니다"));

        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("관리자만 상태를 변경할 수 있습니다"));
    }

    @Test
    @DisplayName("낙관적 락 충돌 → 409 CONCURRENT_MODIFICATION, 안내 문구는 고정")
    void optimisticLockConflict() throws Exception {
        when(userService.getUser("user1")).thenThrow(new ObjectOptimisticLockingFailureException("Product", 1L));

        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"))
                .andExpect(jsonPath("$.message").value("다른 사용자가 동시에 처리했습니다. 다시 시도해 주세요"));
    }

    @Test
    @DisplayName("허용되지 않는 메서드 → 500이 아니라 405 METHOD_NOT_ALLOWED (JSON)")
    void methodNotAllowed() throws Exception {
        mockMvc.perform(post("/api/auth/me").with(csrfCookieAndHeader()))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
    }

    @Test
    @DisplayName("예상 밖 예외 → 500 INTERNAL_ERROR, 내부 메시지(SQL 등)는 응답에 노출하지 않는다")
    void internalErrorDoesNotLeakDetails() throws Exception {
        when(userService.getUser("user1"))
                .thenThrow(new RuntimeException("SQL syntax error near 'secret_table'"));

        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(content().string(not(containsString("secret_table"))))
                .andExpect(content().string(not(containsString("SQL"))));
    }
}
