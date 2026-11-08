package demo.order_hub_system.user.controller;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * [password-policy-20261108] Thymeleaf 회원가입 폼(POST /auth/register)에도 비밀번호 정책이 적용되는지 검증
 *
 * 이유: 화면 폼과 JSON API가 같은 RegisterRequest를 쓰지만, 화면 쪽은 별도 컨트롤러라
 * "폼에서도 실제로 막히는지"를 따로 확인해 둬야 한쪽만 규칙이 빠지는 일을 막을 수 있다.
 * 검증 실패는 DB 저장 전에 끝나므로 이 테스트는 사용자 데이터를 만들지 않는다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
class AuthControllerPasswordPolicyTest {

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
    @DisplayName("폼에서 비밀번호 7자 → 가입 폼으로 되돌아가며 password 필드 오류가 담긴다")
    void registerForm_rejectsSevenCharPassword() throws Exception {
        mockMvc.perform(post("/auth/register").with(csrf())
                        .param("username", "form_short_pw")
                        .param("email", "form_short_pw@test.com")
                        .param("password", "abcd123")
                        .param("confirmPassword", "abcd123"))
                .andExpect(status().isOk())
                .andExpect(view().name("auth/register"))
                .andExpect(model().attributeHasFieldErrors("registerRequest", "password"));
    }

    @Test
    @DisplayName("폼에서 비밀번호 73자(72바이트 초과) → 가입 폼으로 되돌아가며 password 필드 오류가 담긴다")
    void registerForm_rejectsOverLongPassword() throws Exception {
        String tooLong = "a".repeat(73);
        mockMvc.perform(post("/auth/register").with(csrf())
                        .param("username", "form_long_pw")
                        .param("email", "form_long_pw@test.com")
                        .param("password", tooLong)
                        .param("confirmPassword", tooLong))
                .andExpect(status().isOk())
                .andExpect(view().name("auth/register"))
                .andExpect(model().attributeHasFieldErrors("registerRequest", "password"));
    }
}
