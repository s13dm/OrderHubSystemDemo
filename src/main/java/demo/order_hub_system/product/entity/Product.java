package demo.order_hub_system.product.entity;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 상품(재고) 정보를 담는 JPA 엔티티 클래스
 *
 * DB 테이블명: products
 *
 * 역할:
 *   - 주문 가능한 상품의 마스터 데이터 (이름, 기본 단가, 현재 재고 수량)
 *   - Order는 이 Product를 참조하여 주문 생성 시 재고를 차감하고, 취소 시 복구함
 *
 * 재고 검증/차감/복구 로직을 Product 엔티티 내부 메서드로 캡슐화한 이유:
 *   - "재고가 수량보다 적으면 안 된다"는 규칙은 Product 자신의 데이터(stockQuantity)에 대한 규칙
 *   - 이 규칙을 Service가 아닌 엔티티 스스로 지키게 하면(Rich Domain Model),
 *     재고를 다루는 모든 코드가 항상 같은 검증을 통과하게 되어 데이터 무결성이 깨질 여지가 줄어듦
 *   - (참고: study_2.md의 "Anemic vs Rich Domain Model" 항목 참고)
 */
@Entity
@Table(name = "products")
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * 상품명 - 중복 등록 방지를 위해 unique 제약
     */
    @Column(nullable = false, unique = true, length = 200)
    private String name;

    /**
     * 기본 단가 - 주문 등록 시 초기값으로 활용 (주문 시점에 관리자가 조정 가능)
     */
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal price;

    /**
     * 현재 재고 수량
     * - 주문 생성 시 차감(decreaseStock), 주문 취소 시 복구(increaseStock)
     */
    @Column(nullable = false)
    private Integer stockQuantity;

    @Column(updatable = false)
    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    /**
     * 재고 차감 (주문 생성 시 호출)
     *
     * 재고보다 많은 수량을 주문하려는 시도를 엔티티 스스로 차단
     * → 이 메서드를 통하지 않고는 재고를 음수로 만들 방법이 없음
     *
     * @throws IllegalStateException 재고보다 많은 수량을 차감하려 할 때
     */
    public void decreaseStock(int quantity) {
        if (this.stockQuantity < quantity) {
            throw new IllegalStateException(
                    "재고가 부족합니다 (상품: " + this.name + ", 현재 재고: " + this.stockQuantity + "개)");
        }
        this.stockQuantity -= quantity;
    }

    /**
     * 재고 복구 (주문 취소 시 호출)
     */
    public void increaseStock(int quantity) {
        this.stockQuantity += quantity;
    }
}
