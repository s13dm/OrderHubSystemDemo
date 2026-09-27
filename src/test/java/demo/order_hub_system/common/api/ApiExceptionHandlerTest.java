package demo.order_hub_system.common.api;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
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
 *   서비스가 던진 예외가 그대로 전파되면 500 에러 페이지가 되고, 프론트가 원인을 구분할 수 없다.
 *   또한 서비스가 "찾을 수 없음"/"중복"/"불일치"를 모두 IllegalArgumentException 하나로 던져
 *   상태 코드(404/409/400)를 나눌 수 없었다.
 *
 * 수정 내용:
 *   1. ResourceNotFoundException(404), DuplicateResourceException(409)을 IllegalArgumentException을
 *      상속해서 추가 (기존 서비스 테스트가 깨지지 않음)
 *   2. @RestControllerAdvice에서 예외 → {status, code, message, fieldErrors} 로 한곳에서 변환
 *
 * 이 테스트가 검증하는 것:
 *   각 예외가 result/api-spec.md 3장의 상태 코드 / code 로 변환되는지, 검증 실패에는 fieldErrors가 실리는지,
 *   예상 밖 예외(500)의 내부 메시지가 응답으로 노출되지 않는지.
 *
 * TDD로 보면: 수정 전에는 신규 예외 클래스/핸들러가 없어 컴파일부터 실패(Red)하고,
 * 구현 후 모두 PASS(Green)한다.
 *
 * 임시 컨트롤러(ApiTestController)를 @Import 하는 이유: 1단계에는 실제 /api/** 엔드포인트가 아직 없어서
 * 테스트 안에서만 존재하는 가짜 엔드포인트로 검증한다. MockMvc 구성 방식은 OrderPriceTamperingTest 참고.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Import(ApiTestController.class)
@WithMockUser(username = "user1", roles = "USER")
class ApiExceptionHandlerTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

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
     *   같은 컨텍스트를 쓰는 ApiSecurityTest가 그 뒤에 실행되면 "XSRF-TOKEN 쿠키가 내려간다"는 검증이
     *   저장소가 바뀐 탓에 실패한다(실행 순서에 따라 통과/실패가 달라지는 테스트 간 오염).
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
        mockMvc.perform(get("/api/test/not-found"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("주문을 찾을 수 없습니다"))
                .andExpect(jsonPath("$.fieldErrors").doesNotExist());
    }

    @Test
    @DisplayName("DuplicateResourceException → 409 DUPLICATE")
    void duplicate() throws Exception {
        mockMvc.perform(get("/api/test/duplicate"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE"))
                .andExpect(jsonPath("$.message").value("이미 사용 중인 아이디입니다"));
    }

    @Test
    @DisplayName("IllegalArgumentException → 400 BAD_REQUEST")
    void badRequest() throws Exception {
        mockMvc.perform(get("/api/test/bad-request"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.message").value("비밀번호가 일치하지 않습니다"));
    }

    @Test
    @DisplayName("IllegalStateException(재고 부족 등) → 409 INVALID_STATE")
    void invalidState() throws Exception {
        mockMvc.perform(get("/api/test/invalid-state"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"))
                .andExpect(jsonPath("$.message").value("재고가 부족합니다 (상품: 테스트, 현재 재고: 1개)"));
    }

    @Test
    @DisplayName("AccessDeniedException → 403 FORBIDDEN")
    void forbidden() throws Exception {
        mockMvc.perform(get("/api/test/forbidden"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("관리자만 상태를 변경할 수 있습니다"));
    }

    @Test
    @DisplayName("낙관적 락 충돌 → 409 CONCURRENT_MODIFICATION, 안내 문구는 고정")
    void optimisticLockConflict() throws Exception {
        mockMvc.perform(get("/api/test/conflict"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"))
                .andExpect(jsonPath("$.message").value("다른 사용자가 동시에 처리했습니다. 다시 시도해 주세요"));
    }

    @Test
    @DisplayName("Bean Validation 실패 → 400 VALIDATION_FAILED + 필드별 fieldErrors")
    void validationFailed() throws Exception {
        mockMvc.perform(post("/api/test/validate")
                        .with(csrfCookieAndHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\",\"quantity\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(2))
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='name')].message").value("이름을 입력해주세요"))
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='quantity')].message").value("수량은 1 이상이어야 합니다"));
    }

    @Test
    @DisplayName("깨진 JSON 본문 → 400 BAD_REQUEST")
    void unreadableBody() throws Exception {
        mockMvc.perform(post("/api/test/validate")
                        .with(csrfCookieAndHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    @Test
    @DisplayName("허용되지 않는 메서드 → 500이 아니라 405 METHOD_NOT_ALLOWED")
    void methodNotAllowed() throws Exception {
        mockMvc.perform(post("/api/test/ok").with(csrfCookieAndHeader()))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
    }

    @Test
    @DisplayName("예상 밖 예외 → 500 INTERNAL_ERROR, 내부 메시지(SQL 등)는 응답에 노출하지 않는다")
    void internalErrorDoesNotLeakDetails() throws Exception {
        mockMvc.perform(get("/api/test/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(content().string(not(containsString("secret_table"))))
                .andExpect(content().string(not(containsString("SQL"))));
    }
}
