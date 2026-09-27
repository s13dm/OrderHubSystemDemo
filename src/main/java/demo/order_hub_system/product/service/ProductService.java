package demo.order_hub_system.product.service;

import demo.order_hub_system.common.exception.ResourceNotFoundException;
import demo.order_hub_system.common.exception.DuplicateResourceException;
import demo.order_hub_system.product.dto.ProductCreateRequest;
import demo.order_hub_system.product.entity.Product;
import demo.order_hub_system.product.repository.ProductRepository;
import demo.order_hub_system.user.entity.User;
import demo.order_hub_system.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 상품(재고) 관련 비즈니스 로직을 담당하는 서비스 클래스
 *
 * 핵심 역할:
 *   1. 상품 등록 (관리자 전용) + 상품명 중복 검사
 *   2. 주문 생성/취소와 연동되는 재고 차감/복구 (OrderService에서 호출)
 */
@Service
@RequiredArgsConstructor
public class ProductService {

    private final ProductRepository productRepository;
    private final UserRepository userRepository;

    /**
     * 전체 상품 목록 조회 (이름순) - 주문 등록 폼의 선택 목록, 상품 관리 페이지에서 사용
     */
    public List<Product> findAll() {
        return productRepository.findAllByOrderByNameAsc();
    }

    /**
     * 상품 단건 조회
     */
    public Product getProduct(Long id) {
        return productRepository.findById(id)
                // 수정 전: IllegalArgumentException → 수정 후: ResourceNotFoundException(404). 하위 호환은 위 OrderService와 같다
                .orElseThrow(() -> new ResourceNotFoundException("상품을 찾을 수 없습니다"));
    }

    /**
     * 상품 등록 (관리자 전용)
     *
     * @throws AccessDeniedException   관리자가 아닌 경우
     * @throws IllegalArgumentException 이미 등록된 상품명인 경우
     */
    @Transactional
    public Product create(ProductCreateRequest req, String username) {
        User user = findUser(username);
        if (user.getRole() != User.Role.ADMIN) {
            throw new AccessDeniedException("관리자만 상품을 등록할 수 있습니다");
        }
        if (productRepository.existsByName(req.getName())) {
            // 수정 전: IllegalArgumentException(400) → 수정 후: DuplicateResourceException(409, 현재 데이터와 충돌)
            throw new DuplicateResourceException("이미 등록된 상품명입니다");
        }

        Product product = Product.builder()
                .name(req.getName())
                .price(req.getPrice())
                .stockQuantity(req.getStockQuantity())
                .build();

        return productRepository.save(product);
    }

    /**
     * 재고 차감 (주문 생성 시 OrderService에서 호출)
     *
     * 실제 검증+차감 로직은 Product 엔티티(decreaseStock)에 위임
     * → 재고 부족 시 IllegalStateException이 그대로 전파되어 OrderService.create()의
     *   @Transactional에 의해 주문 저장까지 함께 롤백됨
     */
    @Transactional
    public void decreaseStock(Long productId, int quantity) {
        Product product = getProduct(productId);
        product.decreaseStock(quantity); // 변경 감지로 UPDATE 자동 실행
    }

    /**
     * 재고 복구 (주문 취소 시 OrderService에서 호출)
     */
    @Transactional
    public void increaseStock(Long productId, int quantity) {
        Product product = getProduct(productId);
        product.increaseStock(quantity);
    }

    private User findUser(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException("사용자를 찾을 수 없습니다"));
    }
}
