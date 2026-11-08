package demo.order_hub_system.user.controller;

import demo.order_hub_system.user.entity.User;
import demo.order_hub_system.user.repository.UserRepository;
import demo.order_hub_system.user.service.LoginAttemptService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

/**
 * login-lockout-20261108: 화면 폼 로그인(POST /auth/login)의 실패 횟수 제한 검증
 *
 * 이유: 폼 로그인(Security 필터)과 JSON 로그인(컨트롤러)은 경로가 달라서, 한쪽만 막으면 다른 쪽으로 우회된다.
 * 폼 경로에서도 5회 실패 후 잠금 + 잠금 안내 페이지로 이동하는지 따로 확인한다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Transactional
class LoginLockoutFormTest {

    private static final String USERNAME = "lock_form_user";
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
                .email("lock_form_user@test.com").role(User.Role.USER).build());
    }

    private ResultActions formLogin(String username, String password) throws Exception {
        return mockMvc.perform(post("/auth/login").with(csrf())
                .param("username", username)
                .param("password", password));
    }

    @Test
    @DisplayName("폼에서 5회 틀리면 올바른 비밀번호로도 잠금 안내 페이지(?locked=true)로 이동한다")
    void fiveWrong_thenCorrectPassword_redirectsToLocked() throws Exception {
        for (int i = 0; i < 5; i++) {
            formLogin(USERNAME, "wrong-password").andExpect(redirectedUrl("/auth/login?error=true"));
        }

        formLogin(USERNAME, PASSWORD).andExpect(redirectedUrl("/auth/login?locked=true"));
    }

    @Test
    @DisplayName("폼에서 한 번 틀리면 실패 횟수는 정확히 1 증가한다 (부모 AuthenticationManager 때문에 2번 세어지면 안 됨)")
    void oneWrongLogin_countsExactlyOnce() throws Exception {
        formLogin(USERNAME, "wrong-password").andExpect(redirectedUrl("/auth/login?error=true"));

        assertThat(userRepository.findByUsername(USERNAME).orElseThrow().getFailedLoginAttempts()).isEqualTo(1);
    }

    @Test
    @DisplayName("폼에서 4회 틀린 뒤 올바른 비밀번호는 로그인에 성공한다")
    void fourWrong_thenSuccess() throws Exception {
        for (int i = 0; i < 4; i++) {
            formLogin(USERNAME, "wrong-password").andExpect(redirectedUrl("/auth/login?error=true"));
        }

        formLogin(USERNAME, PASSWORD).andExpect(redirectedUrl("/dashboard"));
    }

    @Test
    @DisplayName("존재하지 않는 아이디는 몇 번을 틀려도 일반 실패 안내(?error=true)만 나온다")
    void unknownUsername_neverRedirectsToLocked() throws Exception {
        for (int i = 0; i < 7; i++) {
            formLogin("no_such_form_user", "whatever123").andExpect(redirectedUrl("/auth/login?error=true"));
        }
    }

    @Test
    @DisplayName("로그인 페이지에 locked 파라미터가 있으면 잠금 안내 문구를 보여 준다")
    void loginPage_showsLockedMessage() throws Exception {
        mockMvc.perform(get("/auth/login").param("locked", "true"))
                .andExpect(model().attribute("errorMsg", LoginAttemptService.lockedMessage()));
    }
}
