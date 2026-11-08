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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * login-lockout-20261108: JSON 로그인(POST /api/auth/login)의 실패 횟수 제한 검증
 *
 * 검증 내용: 5회 틀리면 올바른 비밀번호로도 423 ACCOUNT_LOCKED, 성공하면 횟수 초기화,
 * 잠금 시간이 지나면 다시 로그인 가능, 없는 아이디는 잠금 안내 없이 계속 401.
 * (화면 폼 경로는 LoginLockoutFormTest가 같은 규칙을 검증한다)
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Transactional
class LoginLockoutApiTest {

    private static final String USERNAME = "lock_api_user";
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
        userRepository.save(User.builder()
                .username(USERNAME).password(passwordEncoder.encode(PASSWORD))
                .email("lock_api_user@test.com").role(User.Role.USER).build());
    }

    private Cookie issueCsrfCookie() throws Exception {
        Cookie cookie = mockMvc.perform(get("/api/auth/me")).andReturn().getResponse().getCookie("XSRF-TOKEN");
        assertThat(cookie).as("XSRF-TOKEN 쿠키").isNotNull();
        return cookie;
    }

    private static RequestPostProcessor csrf(Cookie cookie) {
        return request -> {
            request.setCookies(cookie);
            request.addHeader("X-XSRF-TOKEN", cookie.getValue());
            return request;
        };
    }

    private ResultActions login(String username, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                .with(csrf(issueCsrfCookie()))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"));
    }

    private void wrongLogins(String username, int times) throws Exception {
        for (int i = 0; i < times; i++) {
            login(username, "wrong-password").andExpect(status().isUnauthorized());
        }
    }

    @Test
    @DisplayName("5회 틀리면 올바른 비밀번호로도 423 ACCOUNT_LOCKED + 잠금 안내 메시지")
    void fiveWrong_thenCorrectPassword_isLocked() throws Exception {
        wrongLogins(USERNAME, 5);

        login(USERNAME, PASSWORD)
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"))
                .andExpect(jsonPath("$.message").value(
                        "로그인 시도가 너무 많아 계정이 잠겼습니다. 15분 후 다시 시도해 주세요"));
    }

    @Test
    @DisplayName("4회 틀린 뒤 올바른 비밀번호는 성공하고, 횟수가 초기화되어 이후 4회 더 틀려도 잠기지 않는다")
    void fourWrong_thenSuccess_resetsCounter() throws Exception {
        wrongLogins(USERNAME, 4);
        login(USERNAME, PASSWORD).andExpect(status().isOk());

        wrongLogins(USERNAME, 4); // 초기화되지 않았다면 여기서 합계 5회가 되어 잠긴다

        login(USERNAME, PASSWORD).andExpect(status().isOk());
    }

    @Test
    @DisplayName("잠금 시간이 지나면 올바른 비밀번호로 다시 로그인할 수 있다")
    void afterLockExpired_canLoginAgain() throws Exception {
        User user = userRepository.findByUsername(USERNAME).orElseThrow();
        user.setFailedLoginAttempts(5);
        user.setLockedUntil(LocalDateTime.now().minusMinutes(1)); // 이미 만료된 잠금
        userRepository.saveAndFlush(user);

        login(USERNAME, PASSWORD).andExpect(status().isOk());
    }

    @Test
    @DisplayName("존재하지 않는 아이디는 몇 번을 틀려도 401 INVALID_CREDENTIALS (잠금 안내로 계정 존재가 드러나지 않음)")
    void unknownUsername_neverShowsLockedMessage() throws Exception {
        for (int i = 0; i < 7; i++) {
            login("no_such_user", "whatever123")
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        }
    }
}
