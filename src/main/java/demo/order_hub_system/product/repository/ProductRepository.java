package demo.order_hub_system.product.repository;

import demo.order_hub_system.product.entity.Product;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/**
 * 상품 DB 접근을 담당하는 Repository 인터페이스
 */
public interface ProductRepository extends JpaRepository<Product, Long> {

    /**
     * 전체 상품을 이름순으로 조회 (주문 등록 폼의 상품 선택 목록용)
     * SQL: SELECT * FROM products ORDER BY name ASC
     */
    List<Product> findAllByOrderByNameAsc();

    /**
     * 상품명 중복 확인 (상품 등록 시 사용)
     * SQL: SELECT EXISTS(SELECT 1 FROM products WHERE name = ?)
     */
    boolean existsByName(String name);
}
