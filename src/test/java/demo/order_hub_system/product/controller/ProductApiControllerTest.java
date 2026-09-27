package demo.order_hub_system.product.controller;

import demo.order_hub_system.product.entity.Product;
import demo.order_hub_system.product.repository.ProductRepository;
import demo.order_hub_system.user.entity.User;
import demo.order_hub_system.user.repository.UserRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 상품 REST API(GET/POST /api/products)에 대한 테스트
 *
 * 문제 상황(수정 전):
 *   상품 조회/등록이 Thymeleaf 화면(ProductController)으로만 제공되어 React 같은 SPA가 쓸 수 없었다.
 *   또한 Product 엔티티를 그대로 JSON으로 내보내면 version(낙관적 락용), createdAt 등 내부 필드가 노출되고
 *   API 응답이 엔티티 구조에 묶인다.
 *
 * 수정 내용:
 *   GET /api/products(목록, 로그인한 모든 사용자), POST /api/products(등록, ADMIN 전용) 추가.
 *   응답은 엔티티가 아니라 ProductResponse(id, name, price, stockQuantity)만 노출한다.
 *   관리자 검사는 기존처럼 서비스(ProductService.create)에 두어 화면과 API가 같은 규칙을 공유한다.
 *
 * 이 테스트가 검증하는 것 (실제 엔드포인트 + 실제 Security 체인 + 실제 DB(H2) 기준):
 *   [조회] 미로그인 401 / 이름순 목록 / 내부 필드(version, createdAt 등) 비노출
 *   [등록] ADMIN은 201 + 실제 저장 / USER는 403이고 저장되지 않음 / 중복 409 / 검증 실패 400(필드별) /
 *          재고 0 허용 / 요청에 id·version을 끼워 넣어도 무시 / CSRF 없으면 403
 *   [권한 기준] 관리자 여부는 세션의 authority가 아니라 서비스가 DB의 role로 판단한다 (서비스 검사 유지 결정)
 *
 * 관리자/일반 사용자는 DB에 실제로 저장해 둔다: 서비스가 username으로 DB의 User.role을 조회해 관리자 여부를 판단하기 때문이다.
 * CSRF는 실제 방식 그대로(GET /api/auth/me로 쿠키 확보 → 쿠키와 X-XSRF-TOKEN 헤더로 전송) 쓴다.
 * (참고: study/study_20260927_4.md "상품 API", study/study_20260927_2.md 8-5)
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Transactional
class ProductApiControllerTest {

    private static final String ADMIN = "prod_api_admin";
    private static final String USER = "prod_api_user";

    @Autowired
    private WebApplicationContext webApplicationContext;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private ProductRepository productRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        userRepository.save(User.builder().username(ADMIN).password("x")
                .email("prod_api_admin@test.com").role(User.Role.ADMIN).build());
        userRepository.save(User.builder().username(USER).password("x")
                .email("prod_api_user@test.com").role(User.Role.USER).build());
    }

    // ---- 헬퍼 -------------------------------------------------------------------------------------------------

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

    private static String productJson(String name, String price, String stock) {
        return "{\"name\":\"" + name + "\",\"price\":" + price + ",\"stockQuantity\":" + stock + "}";
    }

    private void saveProduct(String name, String price, int stock) {
        productRepository.save(Product.builder().name(name).price(new BigDecimal(price)).stockQuantity(stock).build());
    }

    // ---- 조회 -------------------------------------------------------------------------------------------------

    @Test
    @DisplayName("비로그인 목록 조회 → 401 UNAUTHENTICATED")
    void list_unauthenticated() throws Exception {
        mockMvc.perform(get("/api/products"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    @WithMockUser(username = USER, roles = "USER")
    @DisplayName("로그인한 일반 사용자도 목록을 조회하고, 이름순으로 정렬되어 있다")
    void list_authenticatedUser_sortedByName() throws Exception {
        saveProduct("zz_api_product_b", "2000", 5);
        saveProduct("zz_api_product_a", "1000", 7);

        String body = mockMvc.perform(get("/api/products"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);

        // 초기 데이터(한글 상품명)와 섞여 있으므로 "목록의 몇 번째"가 아니라 두 상품의 상대 순서만 검증한다.
        // (이름순 정렬에서 한글은 영문보다 뒤에 오므로 목록 끝에 온다고 가정하면 안 된다)
        int indexA = body.indexOf("zz_api_product_a");
        int indexB = body.indexOf("zz_api_product_b");
        assertThat(indexA).as("zz_api_product_a 위치").isGreaterThanOrEqualTo(0);
        assertThat(indexA).as("이름순: a가 b보다 앞").isLessThan(indexB);

        // 각 상품의 값(price/stockQuantity)이 그대로 내려오는지도 확인
        mockMvc.perform(get("/api/products"))
                .andExpect(jsonPath("$[?(@.name=='zz_api_product_a')].price").value(1000))
                .andExpect(jsonPath("$[?(@.name=='zz_api_product_a')].stockQuantity").value(7));
    }

    @Test
    @WithMockUser(username = USER, roles = "USER")
    @DisplayName("응답에는 id/name/price/stockQuantity만 있고, version·createdAt·updatedAt 같은 내부 필드는 없다")
    void list_doesNotExposeInternalFields() throws Exception {
        saveProduct("zz_api_internal_check", "1500", 3);

        mockMvc.perform(get("/api/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.name=='zz_api_internal_check')].id").isNotEmpty())
                .andExpect(jsonPath("$[*].version").isEmpty())
                .andExpect(jsonPath("$[*].createdAt").isEmpty())
                .andExpect(jsonPath("$[*].updatedAt").isEmpty());
    }

    // ---- 등록 -------------------------------------------------------------------------------------------------

    @Test
    @WithMockUser(username = ADMIN, roles = "ADMIN")
    @DisplayName("관리자 등록 → 201 + ProductResponse, 실제로 DB에 저장된다")
    void create_admin_success() throws Exception {
        mockMvc.perform(post("/api/products")
                        .with(csrf(issueCsrfCookie()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("api 기계식 키보드", "89000", "30")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.name").value("api 기계식 키보드"))
                .andExpect(jsonPath("$.price").value(89000))
                .andExpect(jsonPath("$.stockQuantity").value(30))
                .andExpect(jsonPath("$.version").doesNotExist());

        assertThat(productRepository.existsByName("api 기계식 키보드")).isTrue();
    }

    @Test
    @WithMockUser(username = ADMIN, roles = "ADMIN")
    @DisplayName("재고 0으로도 등록할 수 있다 (경계값: 재고는 0 이상)")
    void create_zeroStock_allowed() throws Exception {
        mockMvc.perform(post("/api/products")
                        .with(csrf(issueCsrfCookie()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("api 재고0 상품", "1000", "0")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.stockQuantity").value(0));
    }

    @Test
    @WithMockUser(username = ADMIN, roles = "ADMIN")
    @DisplayName("요청에 id·version을 끼워 넣어도 무시된다 (요청 DTO에 없는 필드는 바인딩되지 않음)")
    void create_ignoresClientSuppliedIdAndVersion() throws Exception {
        mockMvc.perform(post("/api/products")
                        .with(csrf(issueCsrfCookie()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":999999,\"version\":77,\"name\":\"api 끼워넣기 상품\",\"price\":1000,\"stockQuantity\":1}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(org.hamcrest.Matchers.not(999999)));

        Product saved = productRepository.findAll().stream()
                .filter(p -> "api 끼워넣기 상품".equals(p.getName())).findFirst().orElseThrow();
        assertThat(saved.getId()).isNotEqualTo(999999L);
        assertThat(saved.getVersion()).isNotEqualTo(77L);
    }

    @Test
    @WithMockUser(username = USER, roles = "USER")
    @DisplayName("일반 사용자 등록 → 403 FORBIDDEN, 상품은 저장되지 않는다")
    void create_user_forbidden() throws Exception {
        mockMvc.perform(post("/api/products")
                        .with(csrf(issueCsrfCookie()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("api 몰래 등록 상품", "1000", "10")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("관리자만 상품을 등록할 수 있습니다"));

        assertThat(productRepository.existsByName("api 몰래 등록 상품")).isFalse();
    }

    @Test
    @WithMockUser(username = USER, roles = "ADMIN") // 세션의 authority는 ADMIN이지만 DB의 role은 USER
    @DisplayName("[권한 기준] 관리자 여부는 세션 authority가 아니라 서비스가 DB의 role로 판단한다")
    void create_adminChecksUseDatabaseRole_notSessionAuthority() throws Exception {
        // 서비스 검사를 유지하기로 한 결정의 근거: URL 단위 검사가 authority만 본다면 이 요청은 통과했을 것이다.
        // 서비스는 username으로 DB의 User.role을 조회하므로, authority가 어긋난 세션이어도 요청이 거부된다.
        mockMvc.perform(post("/api/products")
                        .with(csrf(issueCsrfCookie()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("api authority 불일치 상품", "1000", "10")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        assertThat(productRepository.existsByName("api authority 불일치 상품")).isFalse();
    }

    @Test
    @WithMockUser(username = ADMIN, roles = "ADMIN")
    @DisplayName("이미 등록된 상품명 → 409 DUPLICATE")
    void create_duplicateName() throws Exception {
        saveProduct("api 중복 상품", "1000", 1);

        mockMvc.perform(post("/api/products")
                        .with(csrf(issueCsrfCookie()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("api 중복 상품", "2000", "5")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE"))
                .andExpect(jsonPath("$.message").value("이미 등록된 상품명입니다"));
    }

    @Test
    @WithMockUser(username = ADMIN, roles = "ADMIN")
    @DisplayName("빈 상품명/0원/음수 재고 → 400 VALIDATION_FAILED + 필드별 fieldErrors")
    void create_validationFailed() throws Exception {
        mockMvc.perform(post("/api/products")
                        .with(csrf(issueCsrfCookie()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("", "0", "-1")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='name')].message").value("상품명을 입력해주세요"))
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='price')].message").value("가격은 0보다 커야 합니다"))
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='stockQuantity')].message").value("재고는 0 이상이어야 합니다"));
    }

    @Test
    @WithMockUser(username = ADMIN, roles = "ADMIN")
    @DisplayName("필드를 모두 빼고 보내면 → 400 VALIDATION_FAILED (null 필드 3개)")
    void create_missingFields() throws Exception {
        mockMvc.perform(post("/api/products")
                        .with(csrf(issueCsrfCookie()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(3));
    }

    @Test
    @WithMockUser(username = ADMIN, roles = "ADMIN")
    @DisplayName("CSRF 토큰 없이 등록 → 403 CSRF_INVALID (관리자여도 동일)")
    void create_withoutCsrf() throws Exception {
        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("api csrf 없는 상품", "1000", "10")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));

        assertThat(productRepository.existsByName("api csrf 없는 상품")).isFalse();
    }

    @Test
    @DisplayName("비로그인 등록 → 401 UNAUTHENTICATED (CSRF 토큰이 맞아도 로그인은 필요하다)")
    void create_unauthenticated() throws Exception {
        mockMvc.perform(post("/api/products")
                        .with(csrf(issueCsrfCookie()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("api 비로그인 상품", "1000", "10")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        assertThat(productRepository.existsByName("api 비로그인 상품")).isFalse();
    }
}
