package demo.order_hub_system.product.controller;

import demo.order_hub_system.product.dto.ProductCreateRequest;
import demo.order_hub_system.product.dto.ProductResponse;
import demo.order_hub_system.product.service.ProductService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 상품 REST API 컨트롤러 (React 프론트용, /api/products)
 *
 * 기존 ProductController(@Controller, /products)는 Thymeleaf 화면용이라 프론트 분리가 끝날 때까지 그대로 두고,
 * JSON을 반환하는 컨트롤러를 별도 클래스로 둔다. 서비스(ProductService)와 요청 DTO(ProductCreateRequest)는
 * 화면과 API가 함께 쓴다 — 비즈니스 규칙(관리자 검사, 이름 중복)이 한 곳에만 있어야 두 진입점의 동작이 어긋나지 않는다.
 *
 * 엔드포인트 (명세: result/api-spec.md 5-2):
 *   GET  /api/products   목록 (로그인한 모든 사용자)
 *   POST /api/products   등록 (ADMIN 전용, 201)
 *
 * 예외 처리 코드가 없는 이유: 검증 실패(400), 관리자 아님(403), 이름 중복(409) 등은 모두 서비스/검증이 던진 예외를
 * ApiExceptionHandler가 한곳에서 상태 코드로 변환한다. 컨트롤러에는 정상 흐름만 남는다.
 */
@RestController
@RequestMapping("/api/products")
@RequiredArgsConstructor
public class ProductApiController {

    private final ProductService productService;

    /**
     * 상품 목록 조회 (GET /api/products) — 이름순
     *
     * 로그인한 모든 사용자가 재고 현황을 볼 수 있다. (비로그인은 Security 필터에서 401)
     * 엔티티가 아니라 ProductResponse로 변환해 반환한다 (version 등 내부 필드 비노출).
     */
    @GetMapping
    public List<ProductResponse> list() {
        return productService.findAll().stream()
                .map(ProductResponse::from)
                .toList();
    }

    /**
     * 상품 등록 (POST /api/products) → 201 + ProductResponse (ADMIN 전용)
     *
     * 관리자 검사는 여기(URL 권한 설정)가 아니라 서비스(ProductService.create)가 DB의 User.role로 수행한다:
     *   - 기존 화면과 API가 같은 규칙을 공유해 어긋나지 않는다.
     *   - 세션의 authority가 아니라 DB의 실제 role을 기준으로 판단한다.
     *   서비스가 던지는 AccessDeniedException은 ApiExceptionHandler가 403 FORBIDDEN으로 변환한다.
     *
     * @Valid @RequestBody : JSON 본문을 검증한다. 실패하면 400 VALIDATION_FAILED + fieldErrors.
     * 요청 DTO(ProductCreateRequest)에는 id/version 필드가 없어서 JSON에 끼워 보내도 바인딩되지 않는다
     * (서버가 정하는 값은 클라이언트 입력을 받지 않는다 — study/study_4.md "필드 제거").
     *
     * Location 헤더를 주지 않는 이유: 단건 조회 API(GET /api/products/{id})가 아직 없어서
     * 존재하지 않는 주소를 알려주는 셈이 되기 때문이다. 응답 본문에 생성된 상품(id 포함)을 담아 준다.
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ProductResponse create(@Valid @RequestBody ProductCreateRequest request,
                                  @AuthenticationPrincipal UserDetails userDetails) {
        return ProductResponse.from(productService.create(request, userDetails.getUsername()));
    }
}
