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
 *   - (참고: study/study_2.md의 "Anemic vs Rich Domain Model" 항목 참고)
 */
@Entity
@Table(name = "products")
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class Product {

    /**
     * 기본키 컬럼명을 명시적으로 product_id로 지정
     * Order 쪽에서 이미 FK 컬럼명을 "product_id"로 참조하고 있어(Order.product 필드의 @JoinColumn),
     * PK 쪽도 같은 이름으로 맞춰서 "무엇을 가리키는 id인지" 테이블만 봐도 명확하게 함
     * (자바 필드명/getId()·setId()는 그대로 유지 — DB 컬럼명만 바뀜)
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "product_id")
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

    /**
     * 낙관적 락(Optimistic Lock)을 위한 버전 컬럼
     *
     * 동작 원리:
     *   - 이 엔티티를 UPDATE할 때 Hibernate가 자동으로
     *     `UPDATE products SET ..., version = version + 1 WHERE id = ? AND version = ?` 형태의 SQL을 생성
     *   - WHERE 절의 version이 내가 조회했던 시점의 값과 다르면(=그 사이 다른 트랜잭션이 먼저 수정했다면)
     *     UPDATE 대상 행이 0건이 되고, Hibernate/JPA가 이를 감지해 OptimisticLockException을 던짐
     *   - 즉 "잠그지 않고(Lock 없이) 진행하되, 저장 시점에 충돌 여부만 확인"하는 방식 → 낙관적(Optimistic)
     *
     * 왜 재고(Product)에 필요한가:
     *   - 두 사용자가 동시에 같은 상품의 마지막 재고를 주문하면, @Version 없이는 둘 다
     *     "재고 충분함"으로 판단하고 각자 차감해 재고가 마이너스가 될 수 있음(Race Condition)
     *   - @Version이 있으면 나중에 저장을 시도하는 쪽이 예외를 받으므로, 그 시점에 재시도하거나
     *     "다시 시도해주세요" 안내로 데이터 정합성을 지킬 수 있음
     *   - (참고: study/study_2.md "동시성 문제와 재고 관리" 섹션)
     */
    @Version
    private Long version;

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
     * @throws IllegalArgumentException 차감 수량이 0 이하일 때
     * @throws IllegalStateException    재고보다 많은 수량을 차감하려 할 때
     */
    public void decreaseStock(int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("차감 수량은 0보다 커야 합니다");
        }
        if (this.stockQuantity < quantity) {
            throw new IllegalStateException(
                    "재고가 부족합니다 (상품: " + this.name + ", 현재 재고: " + this.stockQuantity + "개)");
        }
        this.stockQuantity -= quantity;
    }

    /**
     * 재고 복구 (주문 취소 시 호출)
     *
     * @throws IllegalArgumentException 복구 수량이 0 이하일 때
     */
    public void increaseStock(int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("복구 수량은 0보다 커야 합니다");
        }
        this.stockQuantity += quantity;
    }
}
