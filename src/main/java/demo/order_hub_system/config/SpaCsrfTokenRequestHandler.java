package demo.order_hub_system.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.csrf.CsrfTokenRequestHandler;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;
import org.springframework.util.StringUtils;

import java.util.function.Supplier;

/**
 * JS 클라이언트(SPA 방식)용 CSRF 토큰 요청 핸들러 — Spring Security 공식 SPA 가이드의 구성을 따른다.
 *
 * 두 가지 다른 방식을 목적에 따라 나눠 쓴다:
 *   - 토큰을 "응답에 실어 내보낼 때" : XOR(BREACH 공격 방어용으로 매번 다르게 마스킹) 방식
 *   - 요청 헤더(X-XSRF-TOKEN)로 "돌아온 값을 검증할 때" : 쿠키 원본 값 그대로(plain) 비교
 *     → JS가 XSRF-TOKEN 쿠키 값을 읽어 헤더에 그대로 복사하므로, 헤더로 온 값은 마스킹되지 않은 원본이다.
 *   - 헤더가 없으면(예: 기존 폼의 hidden _csrf 파라미터) XOR 방식으로 검증한다.
 *
 * (개념: study/study_20260927_2.md "세션 + CSRF + CORS + SameSite" — Double Submit Cookie)
 */
final class SpaCsrfTokenRequestHandler implements CsrfTokenRequestHandler {

    private final CsrfTokenRequestHandler plain = new CsrfTokenRequestAttributeHandler();
    private final CsrfTokenRequestHandler xor = new XorCsrfTokenRequestAttributeHandler();

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, Supplier<CsrfToken> csrfToken) {
        // 요청 속성(_csrf)에 마스킹된 토큰을 등록해 둔다
        this.xor.handle(request, response, csrfToken);
        // Spring Security 6+ 는 토큰을 "필요할 때까지 로딩하지 않는다(지연 로딩)".
        // 여기서 한 번 읽어 두지 않으면 쿠키가 내려가지 않는 경우가 있어 즉시 로딩을 강제한다.
        csrfToken.get();
    }

    @Override
    public String resolveCsrfTokenValue(HttpServletRequest request, CsrfToken csrfToken) {
        String headerValue = request.getHeader(csrfToken.getHeaderName());
        // 헤더로 왔다면 JS가 쿠키 원본 값을 복사한 것 → plain 비교, 아니면 폼 파라미터 방식 → xor 비교
        return (StringUtils.hasText(headerValue) ? this.plain : this.xor).resolveCsrfTokenValue(request, csrfToken);
    }
}
