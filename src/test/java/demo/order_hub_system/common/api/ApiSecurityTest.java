package demo.order_hub_system.common.api;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * /api/** 전용 Security 설정(401/403 JSON 응답, SPA용 CSRF 쿠키)에 대한 테스트
 *
 * 문제 상황(수정 전):
 *   기존 SecurityConfig는 formLogin 기반이라 미인증 요청을 로그인 페이지로 302 리다이렉트하고,
 *   CSRF 토큰은 폼의 hidden 필드(_csrf)로만 전달된다. React 같은 SPA는 리다이렉트 응답을 처리할 수 없고
 *   (fetch가 로그인 HTML을 받아버림), hidden 필드도 쓸 수 없다.
 *
 * 수정 내용:
 *   1. /api/** 전용 SecurityFilterChain 추가 - 미인증 401 JSON, 권한 없음/CSRF 실패 403 JSON
 *   2. CSRF 토큰을 XSRF-TOKEN 쿠키(JS 읽기 가능)로 내려주고 X-XSRF-TOKEN 헤더로 검사 (Double Submit Cookie)
 *   3. 기존 화면용 체인(formLogin)은 그대로 유지
 *
 * 이 테스트가 검증하는 것:
 *   - 비로그인 /api 요청은 리다이렉트가 아니라 401 JSON이고, 이때 XSRF-TOKEN 쿠키도 함께 내려간다
 *     (앱 시작 시 GET /api/auth/me → 401 + 쿠키 확보하는 흐름, result/api-spec.md 2장)
 *   - CSRF 헤더 없이 POST하면 403 CSRF_INVALID, 쿠키 값을 헤더로 보내면 통과
 *   - 기존 Thymeleaf 화면의 미인증 리다이렉트 동작은 그대로다 (병행 기간 회귀 방지)
 *
 * (Spring Security 6+는 CSRF 토큰을 지연 로딩하므로, 토큰을 실제로 읽는 필터가 없으면 쿠키가 내려가지 않는다.
 *  "쿠키가 정말 내려가는가"가 이 테스트의 핵심 검증 포인트다. 참고: study/study_20260927_2.md "세션 + CSRF + CORS")
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Import(ApiTestController.class)
class ApiSecurityTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    @DisplayName("비로그인 /api 요청은 로그인 페이지 리다이렉트가 아니라 401 JSON이다")
    void unauthenticated_returns401Json() throws Exception {
        mockMvc.perform(get("/api/test/ok"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Location"))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    @Test
    @DisplayName("비로그인 401 응답에도 XSRF-TOKEN 쿠키가 내려간다 (앱 시작 시 쿠키 확보용)")
    void unauthenticated_stillIssuesCsrfCookie() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/test/ok"))
                .andExpect(status().isUnauthorized())
                .andReturn();

        Cookie xsrf = result.getResponse().getCookie("XSRF-TOKEN");
        assertThat(xsrf).as("XSRF-TOKEN 쿠키").isNotNull();
        assertThat(xsrf.getValue()).isNotBlank();
        // JS가 읽어서 헤더에 복사해야 하므로 HttpOnly가 아니어야 한다
        assertThat(xsrf.isHttpOnly()).isFalse();
    }

    @Test
    @WithMockUser(username = "user1", roles = "USER")
    @DisplayName("로그인한 사용자의 GET 요청은 정상 처리된다")
    void authenticated_get_ok() throws Exception {
        mockMvc.perform(get("/api/test/ok"))
                .andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = "user1", roles = "USER")
    @DisplayName("CSRF 토큰 없이 POST하면 403 CSRF_INVALID (JSON)")
    void post_withoutCsrf_returns403Json() throws Exception {
        mockMvc.perform(post("/api/test/write"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
    }

    @Test
    @WithMockUser(username = "user1", roles = "USER")
    @DisplayName("쿠키 값과 다른 CSRF 토큰을 헤더로 보내면 403 CSRF_INVALID")
    void post_withMismatchedCsrf_returns403Json() throws Exception {
        // 공격자는 다른 사이트에서 요청을 유도할 뿐, 우리 도메인의 XSRF-TOKEN 쿠키 값을 읽거나 심을 수 없다.
        // 따라서 브라우저가 자동으로 실어 보내는 "진짜 쿠키"와 공격자가 추측해 넣은 "헤더 값"이 달라진다.
        // (Double Submit Cookie는 쿠키 == 헤더일 때만 통과시키는 방식 - 둘 다 같은 값이면 정상 요청과 구분되지 않는다)
        mockMvc.perform(post("/api/test/write")
                        .cookie(new Cookie("XSRF-TOKEN", "real-token-from-server"))
                        .header("X-XSRF-TOKEN", "attacker-guess"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
    }

    @Test
    @WithMockUser(username = "user1", roles = "USER")
    @DisplayName("서버가 내려준 XSRF-TOKEN 쿠키 값을 X-XSRF-TOKEN 헤더로 보내면 POST가 통과한다 (Double Submit Cookie)")
    void post_withIssuedCsrfToken_passes() throws Exception {
        // 1) 서버가 쿠키를 내려주는 요청 (프론트의 앱 시작 요청에 해당)
        Cookie issued = mockMvc.perform(get("/api/test/ok"))
                .andReturn().getResponse().getCookie("XSRF-TOKEN");
        assertThat(issued).isNotNull();

        // 2) 프론트(JS)가 쿠키 값을 읽어 헤더에 복사해서 보내는 상태 변경 요청
        mockMvc.perform(post("/api/test/write")
                        .cookie(issued)
                        .header("X-XSRF-TOKEN", issued.getValue()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("[회귀] 기존 Thymeleaf 화면은 미인증 시 여전히 로그인 페이지로 리다이렉트된다")
    void legacyPages_stillRedirectToLogin() throws Exception {
        mockMvc.perform(get("/orders"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/auth/login"));
    }

    @Test
    @DisplayName("[회귀] 기존 화면용 로그인 페이지는 인증 없이 접근된다")
    void legacyLoginPage_isPublic() throws Exception {
        mockMvc.perform(get("/auth/login"))
                .andExpect(status().isOk());
    }
}
