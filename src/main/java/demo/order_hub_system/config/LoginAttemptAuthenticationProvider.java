package demo.order_hub_system.config;

import demo.order_hub_system.user.service.LoginAttemptService;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.userdetails.UserDetailsService;

/**
 * login-lockout-20261108: 로그인 실패/성공을 기록하는 DaoAuthenticationProvider
 *
 * 이유: 화면 폼 로그인(Security 필터)과 JSON 로그인(AuthApiController)은 경로가 다르지만 같은 Provider 빈을 쓴다.
 * 컨트롤러나 핸들러에 각각 넣으면 한쪽이 빠지기 쉬워서, 두 경로가 반드시 지나는 이 지점에서 한 번만 처리한다.
 *
 * - 잠긴 계정: UserService가 accountNonLocked=false로 만들어 주므로 super.authenticate()가 비밀번호 검사 전에
 *   LockedException을 던진다 → 아래 catch(BadCredentials)에 걸리지 않아 잠금 중에는 횟수가 늘지 않는다.
 * - 없는 아이디: DaoAuthenticationProvider가 BadCredentialsException으로 바꿔 던지고, 기록 쿼리는 0행을 갱신해 무시된다.
 */
public class LoginAttemptAuthenticationProvider extends DaoAuthenticationProvider {

    private final LoginAttemptService loginAttemptService;

    public LoginAttemptAuthenticationProvider(UserDetailsService userDetailsService,
                                              LoginAttemptService loginAttemptService) {
        super(userDetailsService);
        this.loginAttemptService = loginAttemptService;
    }

    @Override
    public Authentication authenticate(Authentication authentication) throws AuthenticationException {
        String username = authentication.getName();
        try {
            Authentication result = super.authenticate(authentication);
            loginAttemptService.recordSuccess(username);
            return result;
        } catch (BadCredentialsException e) {
            loginAttemptService.recordFailure(username);
            throw e;
        }
    }
}
