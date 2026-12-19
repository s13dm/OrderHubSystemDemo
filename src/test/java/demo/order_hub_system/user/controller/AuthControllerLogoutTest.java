package demo.order_hub_system.user.controller;

import demo.order_hub_system.order.service.OrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 로그아웃 기능에 대한 회귀 테스트
 *
 * 문제 상황(수정 전):
 *   dashboard.html 등 화면 6곳의 "로그아웃" 버튼이 모두 <a th:href="@{/auth/logout}">,
 *   즉 GET 요청이었다. 그런데 SecurityConfig.filterChain()의 .logout(logout -> logout
 *   .logoutUrl("/auth/logout")...)는 기본적으로 POST 요청만 매칭한다(로그아웃은 상태를
 *   바꾸는 요청이라 CSRF 보호 대상이기 때문 - Spring Security의 기본 LogoutFilter 동작).
 *   그래서 버튼을 눌러도 로그아웃 필터를 거치지 않고 anyRequest().authenticated()로
 *   흘러가는데, GET /auth/logout을 처리하는 컨트롤러 메서드가 없어 404가 났다.
 *   (AuthController에는 /auth/login, /auth/register만 있고 로그아웃 GET 핸들러는 없음 -
 *    로그아웃 자체는 SecurityConfig의 필터가 처리하도록 설계되어 있기 때문)
 *
 * 수정 내용:
 *   화면의 로그아웃 버튼을 전부 th:action 기반 POST form으로 바꿨다(각 템플릿 참고).
 *   thymeleaf-extras-springsecurity6가 th:action이 있는 <form>에 자동으로 _csrf
 *   hidden 필드를 넣어주므로(다른 기존 POST form들과 동일한 방식) 별도 처리는 필요 없다.
 *
 * 이 테스트가 검증하는 것:
 *   1) POST /auth/logout(+csrf)이 실제로 세션을 끝내고 /auth/login?logout=true로
 *      리다이렉트하는지 (SecurityConfig의 로그아웃 설정이 의도대로 동작하는지)
 *   2) GET /auth/logout은 더 이상 쓰이지 않아야 하므로 404임을 재확인 (수정 전 버그의 원인)
 *   3) 화면(dashboard)에 더 이상 GET 앵커가 아니라 POST form으로 로그아웃 버튼이 렌더링되는지
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
class AuthControllerLogoutTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @MockitoBean
    private OrderService orderService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    @WithMockUser(username = "user1", roles = "USER")
    @DisplayName("POST /auth/logout은 세션을 종료하고 로그인 페이지로 리다이렉트한다")
    void postLogout_endsSessionAndRedirectsToLogin() throws Exception {
        mockMvc.perform(post("/auth/logout").with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/auth/login?logout=true"))
                .andExpect(unauthenticated());
    }

    @Test
    @WithMockUser(username = "user1", roles = "USER")
    @DisplayName("GET /auth/logout은 더 이상 지원하지 않는다 (수정 전 버그였던 경로)")
    void getLogout_isNotHandled() throws Exception {
        // logout 필터는 POST만 매칭하고, GET을 처리하는 컨트롤러 메서드도 없으므로 404여야 한다.
        // (수정 전 템플릿들이 바로 이 경로로 요청을 보내서 로그아웃이 동작하지 않았다)
        mockMvc.perform(get("/auth/logout"))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(username = "user1", roles = "USER")
    @DisplayName("대시보드 화면의 로그아웃 버튼은 GET 앵커가 아니라 POST form으로 렌더링된다")
    void dashboard_rendersLogoutAsPostForm() throws Exception {
        when(orderService.getStats(anyString())).thenReturn(Map.of());

        mockMvc.perform(get("/dashboard"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("action=\"/auth/logout\"")))
                .andExpect(content().string(not(containsString("href=\"/auth/logout\""))));
    }
}
