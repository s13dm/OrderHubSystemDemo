package demo.order_hub_system.user.controller;

import demo.order_hub_system.user.entity.User;
import demo.order_hub_system.user.repository.UserRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 인증 REST API(회원가입 / 로그인 / 로그아웃, /api/auth/**)에 대한 테스트
 *
 * 문제 상황(수정 전):
 *   인증 기능이 Thymeleaf 폼(formLogin, 폼 POST 회원가입) 전용이라 JSON 클라이언트가 쓸 수 없었다.
 *   로그인 실패는 로그인 페이지 리다이렉트, 회원가입 실패는 폼 재렌더링이라 클라이언트가 원인을 구분할 수도 없었다.
 *
 * 수정 내용:
 *   POST /api/auth/register, /api/auth/login, /api/auth/logout 추가 (JSON 요청/응답, 세션 유지).
 *   검증 실패(fieldErrors)/깨진 JSON 본문 처리도 함께 추가 (1단계에서 "본문을 받는 API가 없어" 미뤄둔 것).
 *
 * 이 테스트가 검증하는 것 (모두 실제 엔드포인트 + 실제 Security 체인 + 실제 DB(H2) 기준):
 *   [회원가입] 201과 UserResponse(비밀번호 비노출) / DB에는 BCrypt 해시 저장 / 중복 409 / 비밀번호 불일치·검증 실패·깨진 JSON 400 /
 *              요청에 role=ADMIN을 끼워 넣어도 항상 USER (권한 상승 방지)
 *   [로그인]   성공 시 세션이 유지되어 /api/auth/me가 200 / 실패 시 401 / 없는 아이디와 틀린 비밀번호가 같은 응답(계정 존재 여부 비노출) /
 *              로그인 성공 시 세션 ID 재발급(세션 고정 공격 방어) / CSRF 토큰도 재발급
 *   [로그아웃] 204 + 세션 무효화 / 이후 /api/auth/me가 401
 *   [CSRF]    세 엔드포인트 모두 CSRF 토큰 없이는 403
 *
 * CSRF는 실제 방식 그대로 쓴다: GET /api/auth/me 로 XSRF-TOKEN 쿠키를 받아, 그 값을 쿠키와 X-XSRF-TOKEN 헤더로 함께 보낸다.
 * (SecurityMockMvcRequestPostProcessors.csrf()는 공유 컨텍스트의 토큰 저장소를 바꿔 다른 테스트를 오염시키므로 쓰지 않는다.
 *  참고: study/study_20260927_2.md 8-5)
 *
 * (참고: study/study_20260927_3.md "세션 고정 공격", "인증 API 설계")
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Transactional
class AuthApiControllerTest {

    private static final String USERNAME = "auth_api_user";
    private static final String PASSWORD = "secret123";

    @Autowired
    private WebApplicationContext webApplicationContext;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        // 로그인 테스트용 기존 회원 - 실제 서비스처럼 BCrypt 해시로 저장
        userRepository.save(User.builder()
                .username(USERNAME).password(passwordEncoder.encode(PASSWORD))
                .email("auth_api_user@test.com").role(User.Role.USER).build());
    }

    // ---- 헬퍼 -------------------------------------------------------------------------------------------------

    /** 클라이언트의 앱 시작 요청(GET /api/auth/me → 401)처럼 XSRF-TOKEN 쿠키를 받아온다 */
    private Cookie issueCsrfCookie() throws Exception {
        Cookie cookie = mockMvc.perform(get("/api/auth/me")).andReturn().getResponse().getCookie("XSRF-TOKEN");
        assertThat(cookie).as("XSRF-TOKEN 쿠키").isNotNull();
        return cookie;
    }

    /** 브라우저(JS)가 하는 대로 쿠키 값을 X-XSRF-TOKEN 헤더에 그대로 복사해 보낸다 (Double Submit Cookie) */
    private static RequestPostProcessor csrf(Cookie cookie) {
        return request -> {
            request.setCookies(cookie);
            request.addHeader("X-XSRF-TOKEN", cookie.getValue());
            return request;
        };
    }

    private static String json(String... keyValues) {
        StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i < keyValues.length; i += 2) {
            if (i > 0) sb.append(",");
            sb.append("\"").append(keyValues[i]).append("\":\"").append(keyValues[i + 1]).append("\"");
        }
        return sb.append("}").toString();
    }

    private String registerBody(String username, String email, String password, String confirm) {
        return json("username", username, "email", email, "password", password, "confirmPassword", confirm);
    }

    private MvcResult login(String username, String password, Cookie csrfCookie, MockHttpSession session) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                        .session(session)
                        .with(csrf(csrfCookie))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("username", username, "password", password)))
                .andReturn();
    }

    // ---- 회원가입 ---------------------------------------------------------------------------------------------

    @Test
    @DisplayName("회원가입 성공 → 201 + UserResponse(비밀번호 없음), DB에는 BCrypt 해시로 저장된다")
    void register_success() throws Exception {
        Cookie csrf = issueCsrfCookie();

        mockMvc.perform(post("/api/auth/register")
                        .with(csrf(csrf))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody("new_api_user", "new_api_user@test.com", "secret123", "secret123")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.username").value("new_api_user"))
                .andExpect(jsonPath("$.email").value("new_api_user@test.com"))
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.password").doesNotExist());

        User saved = userRepository.findByUsername("new_api_user").orElseThrow();
        assertThat(saved.getPassword()).isNotEqualTo("secret123");
        assertThat(passwordEncoder.matches("secret123", saved.getPassword())).isTrue();
    }

    @Test
    @DisplayName("회원가입 요청에 role=ADMIN을 끼워 넣어도 무시되고 항상 USER로 가입된다 (권한 상승 방지)")
    void register_ignoresClientSuppliedRole() throws Exception {
        Cookie csrf = issueCsrfCookie();

        mockMvc.perform(post("/api/auth/register")
                        .with(csrf(csrf))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"sneaky_admin\",\"email\":\"sneaky@test.com\","
                                + "\"password\":\"secret123\",\"confirmPassword\":\"secret123\",\"role\":\"ADMIN\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("USER"));

        assertThat(userRepository.findByUsername("sneaky_admin").orElseThrow().getRole()).isEqualTo(User.Role.USER);
    }

    @Test
    @DisplayName("이미 사용 중인 아이디 → 409 DUPLICATE")
    void register_duplicateUsername() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .with(csrf(issueCsrfCookie()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody(USERNAME, "other@test.com", "secret123", "secret123")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE"))
                .andExpect(jsonPath("$.message").value("이미 사용 중인 아이디입니다"));
    }

    @Test
    @DisplayName("이미 사용 중인 이메일 → 409 DUPLICATE")
    void register_duplicateEmail() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .with(csrf(issueCsrfCookie()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody("another_user", "auth_api_user@test.com", "secret123", "secret123")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE"))
                .andExpect(jsonPath("$.message").value("이미 사용 중인 이메일입니다"));
    }

    @Test
    @DisplayName("비밀번호 확인 불일치 → 400 BAD_REQUEST")
    void register_passwordMismatch() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .with(csrf(issueCsrfCookie()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody("mismatch_user", "mismatch@test.com", "secret123", "different")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.message").value("비밀번호가 일치하지 않습니다"));
    }

    @Test
    @DisplayName("입력값 검증 실패 → 400 VALIDATION_FAILED + 필드별 fieldErrors")
    void register_validationFailed() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .with(csrf(issueCsrfCookie()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody("ab", "not-an-email", "123", "123")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='username')].message").value("아이디는 3~50자 사이여야 합니다"))
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='email')].message").value("올바른 이메일 형식이 아닙니다"))
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='password')].message").value("비밀번호는 8자 이상이어야 합니다"));
    }

    // password-policy-20261108: 비밀번호 8자 상향 / 72바이트 상한이 API(JSON)에도 적용되는지 확인
    @Test
    @DisplayName("비밀번호 7자 → 400 VALIDATION_FAILED (최소 8자 정책)")
    void register_passwordTooShort() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .with(csrf(issueCsrfCookie()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody("short_pw_user", "short_pw@test.com", "abcd123", "abcd123")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='password')].message").value("비밀번호는 8자 이상이어야 합니다"));

        assertThat(userRepository.findByUsername("short_pw_user")).isEmpty();
    }

    @Test
    @DisplayName("비밀번호 73자(72바이트 초과) → 400 VALIDATION_FAILED (BCrypt 한계)")
    void register_passwordTooLong() throws Exception {
        String tooLong = "a".repeat(73);
        mockMvc.perform(post("/api/auth/register")
                        .with(csrf(issueCsrfCookie()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody("long_pw_user", "long_pw@test.com", tooLong, tooLong)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='password')].message")
                        .value("비밀번호는 영문 기준 72자(한글은 24자)를 넘을 수 없습니다"));

        assertThat(userRepository.findByUsername("long_pw_user")).isEmpty();
    }

    @Test
    @DisplayName("깨진 JSON 본문 → 500이 아니라 400 BAD_REQUEST")
    void register_unreadableBody() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .with(csrf(issueCsrfCookie()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.message").value("요청 본문을 읽을 수 없습니다"));
    }

    @Test
    @DisplayName("CSRF 토큰 없이 회원가입 → 403 CSRF_INVALID (로그인 전 API도 CSRF 검사 대상)")
    void register_withoutCsrf() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody("no_csrf_user", "no_csrf@test.com", "secret123", "secret123")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));

        assertThat(userRepository.findByUsername("no_csrf_user")).isEmpty();
    }

    // ---- 로그인 -----------------------------------------------------------------------------------------------

    @Test
    @DisplayName("로그인 성공 → 200 + UserResponse, 같은 세션으로 /api/auth/me 가 200 (세션 인증 유지)")
    void login_success_sessionKeepsAuthentication() throws Exception {
        MockHttpSession session = new MockHttpSession();
        Cookie csrf = issueCsrfCookie();

        mockMvc.perform(post("/api/auth/login")
                        .session(session)
                        .with(csrf(csrf))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("username", USERNAME, "password", PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(USERNAME))
                .andExpect(jsonPath("$.email").value("auth_api_user@test.com"))
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.password").doesNotExist());

        // 로그인 응답 이후, 같은 세션(= 브라우저의 JSESSIONID 쿠키)으로 요청하면 인증된 상태여야 한다
        mockMvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(USERNAME));
    }

    @Test
    @DisplayName("비밀번호가 틀리면 → 401 INVALID_CREDENTIALS, 세션은 인증되지 않는다")
    void login_wrongPassword() throws Exception {
        MockHttpSession session = new MockHttpSession();

        mockMvc.perform(post("/api/auth/login")
                        .session(session)
                        .with(csrf(issueCsrfCookie()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("username", USERNAME, "password", "wrong-password")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.message").value("아이디 또는 비밀번호가 올바르지 않습니다"));

        mockMvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("없는 아이디도 틀린 비밀번호와 똑같은 응답 → 계정 존재 여부를 알 수 없다 (사용자 열거 방지)")
    void login_unknownUser_sameResponseAsWrongPassword() throws Exception {
        Cookie csrf = issueCsrfCookie();

        MvcResult unknown = login("no_such_user", "whatever123", csrf, new MockHttpSession());
        MvcResult wrongPw = login(USERNAME, "wrong-password", csrf, new MockHttpSession());

        assertThat(unknown.getResponse().getStatus()).isEqualTo(401).isEqualTo(wrongPw.getResponse().getStatus());
        assertThat(unknown.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8))
                .isEqualTo(wrongPw.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("빈 아이디/비밀번호 → 400 VALIDATION_FAILED")
    void login_validationFailed() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .with(csrf(issueCsrfCookie()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("username", "", "password", "")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(2));
    }

    @Test
    @DisplayName("[세션 고정 방어] 로그인 성공 시 로그인 전에 쓰던 세션 ID가 새 값으로 바뀐다")
    void login_regeneratesSessionId() throws Exception {
        // 공격자가 심어 둔 세션 ID로 사용자가 로그인하는 상황을 재현: 로그인 "전에" 이미 세션이 존재한다
        MockHttpSession session = new MockHttpSession();
        String idBeforeLogin = session.getId();

        MvcResult result = login(USERNAME, PASSWORD, issueCsrfCookie(), session);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getRequest().getSession().getId())
                .as("로그인 후 세션 ID (로그인 전과 달라야 공격자가 알던 ID가 무효가 된다)")
                .isNotEqualTo(idBeforeLogin);
    }

    @Test
    @DisplayName("[CSRF 토큰 재발급] 로그인 성공 시 XSRF-TOKEN 쿠키 값이 새 값으로 바뀐다")
    void login_rotatesCsrfToken() throws Exception {
        Cookie before = issueCsrfCookie();

        MockHttpServletResponse response = login(USERNAME, PASSWORD, before, new MockHttpSession()).getResponse();

        // 응답에는 (기존 토큰 삭제 → 새 토큰 발급) 순서로 XSRF-TOKEN Set-Cookie가 실릴 수 있으므로 값이 있는 마지막 것을 본다
        Cookie after = Arrays.stream(response.getCookies())
                .filter(c -> "XSRF-TOKEN".equals(c.getName()) && !c.getValue().isEmpty())
                .reduce((first, second) -> second)
                .orElse(null);
        assertThat(after).as("로그인 응답의 새 XSRF-TOKEN 쿠키").isNotNull();
        assertThat(after.getValue()).isNotEqualTo(before.getValue());
    }

    @Test
    @DisplayName("CSRF 토큰 없이 로그인 → 403 CSRF_INVALID")
    void login_withoutCsrf() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("username", USERNAME, "password", PASSWORD)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
    }

    // ---- 로그아웃 ---------------------------------------------------------------------------------------------

    @Test
    @DisplayName("로그아웃 → 204, 세션이 무효화되어 이후 /api/auth/me 는 401")
    void logout_invalidatesSession() throws Exception {
        MockHttpSession session = new MockHttpSession();
        Cookie csrf = issueCsrfCookie();
        assertThat(login(USERNAME, PASSWORD, csrf, session).getResponse().getStatus()).isEqualTo(200);

        mockMvc.perform(post("/api/auth/logout").session(session).with(csrf(csrf)))
                .andExpect(status().isNoContent());

        assertThat(session.isInvalid()).as("세션 무효화").isTrue();
        mockMvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("CSRF 토큰 없이 로그아웃 → 403 CSRF_INVALID (다른 사이트가 사용자를 강제 로그아웃시키는 것 방지)")
    void logout_withoutCsrf() throws Exception {
        MockHttpSession session = new MockHttpSession();
        assertThat(login(USERNAME, PASSWORD, issueCsrfCookie(), session).getResponse().getStatus()).isEqualTo(200);

        mockMvc.perform(post("/api/auth/logout").session(session))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));

        mockMvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isOk());
    }
}
