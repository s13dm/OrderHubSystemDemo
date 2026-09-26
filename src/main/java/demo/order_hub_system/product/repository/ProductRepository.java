package demo.order_hub_system.product.repository;

import demo.order_hub_system.product.entity.Product;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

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

    /**
     * 비관적 락(Pessimistic Lock)으로 상품을 조회 (학습/비교용 - study/study_2.md 2장/8장 참고)
     *
     * @Lock(LockModeType.PESSIMISTIC_WRITE) : 이 쿼리를 실행할 때 SQL을
     *   `SELECT ... FOR UPDATE`로 바꿔서, 조회하는 즉시 그 행에 DB 레벨 잠금을 걺
     *   - 이 트랜잭션이 끝날 때까지, 같은 행을 PESSIMISTIC_WRITE로 조회하려는
     *     다른 트랜잭션은 그 행의 잠금이 풀릴 때까지 대기(blocking)함
     *   - 반면 낙관적 락(@Version)은 잠그지 않고 진행하다가 "저장 시점"에만 충돌을 확인함
     *
     * 실제 이 프로젝트(OrderService/ProductService)는 낙관적 락을 채택했고,
     * 이 메서드는 "다른 방식은 어떻게 다른가"를 실습/비교하기 위한 용도로 추가함
     * (검증: ProductPessimisticLockTest 참고)
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Product p WHERE p.id = :id")
    Optional<Product> findByIdForUpdate(@Param("id") Long id);
}
