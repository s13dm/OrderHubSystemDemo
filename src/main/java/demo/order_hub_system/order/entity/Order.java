package demo.order_hub_system.order.entity;

import demo.order_hub_system.product.entity.Product;
import demo.order_hub_system.user.entity.User;
import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 주문 정보를 담는 JPA 엔티티 클래스
 *
 * DB 테이블명: orders
 * (order는 SQL 예약어이므로 복수형 사용)
 *
 * 연관관계:
 *   - User와 N:1 (다대일) 관계
 *   - 한 명의 User가 여러 개의 Order를 가질 수 있음
 *   - orders 테이블에 user_id 외래키(FK) 컬럼이 생성됨
 */
@Entity
@Table(name = "orders")
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * 주문자와의 연관관계 (N:1)
     *
     * @ManyToOne : 이 주문은 하나의 User에 속함 (Many Orders → One User)
     * fetch = FetchType.LAZY : 지연 로딩
     *   - Order 를 조회할 때 User 까지 즉시 JOIN 하지 않음
     *   - user.getUsername() 처럼 실제로 접근할 때 그 시점에 SELECT 실행
     *   - 불필요한 DB 조회를 줄여 성능 향상 (N+1 문제 주의 필요)
     *   (반대는 FetchType.EAGER - 즉시 로딩)
     *
     * @JoinColumn(name = "user_id") : FK 컬럼명 지정
     *   - orders 테이블에 user_id 컬럼이 생성됨
     *   - nullable = false : 주문에는 반드시 주문자가 있어야 함
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /**
     * 주문한 상품(재고) 참조 (N:1)
     *
     * 이 필드를 통해 재고 차감(주문 생성)/복구(주문 취소) 대상을 식별함
     * (OrderService.create()/cancel()에서 ProductService.decreaseStock()/increaseStock() 호출 시 사용)
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    /**
     * 주문 시점의 상품명 스냅샷(snapshot)
     *
     * product.getName()을 매번 JOIN해서 가져오지 않고 주문 시점 값을 그대로 복사해 저장하는 이유:
     *   - 이후 상품명이 변경되거나 상품이 삭제되어도 과거 주문 내역은 "주문 당시의 이름"으로 남아야 함
     *   - 목록/상세 화면(order.productName)에서 지연 로딩 없이 바로 조회 가능 (N+1 방지 효과도 있음)
     */
    @Column(nullable = false, length = 200)
    private String productName;

    @Column(nullable = false)
    private Integer quantity;

    /**
     * BigDecimal : 금액 계산에 사용하는 정밀 실수 타입
     *   - double/float은 부동소수점 오차가 있어 금액에 절대 사용하면 안 됨
     *   - precision = 12 : 전체 자릿수 최대 12자리 (1조 단위까지 가능)
     *   - scale = 2      : 소수점 이하 2자리 (원 단위면 0도 무방)
     */
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal price;

    /**
     * 주문 상태 - OrderStatus enum으로 관리
     * DB에 문자열("PENDING" 등)로 저장
     */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderStatus status;

    // 주문 요청 사항/메모 - 선택 입력 (nullable)
    @Column(length = 500)
    private String orderNote;

    @Column(updatable = false) // 최초 생성 시각 - 변경 불가
    private LocalDateTime createdAt;

    private LocalDateTime updatedAt; // 마지막 수정 시각

    /**
     * INSERT 직전 자동 실행
     * 생성/수정 시각 초기화, 기본 상태 설정
     */
    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
        if (status == null) status = OrderStatus.PENDING; // 기본 상태: 대기중
    }

    /**
     * UPDATE 직전 자동 실행
     * 상태 변경 등 수정 시 updatedAt 자동 갱신
     */
    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    /**
     * 합계 금액 계산 (단가 × 수량)
     * DB에 저장하지 않고 필요할 때 계산 (Transient 값)
     * BigDecimal.multiply() : 정밀 곱셈
     * BigDecimal.valueOf(int) : int → BigDecimal 변환
     */
    public BigDecimal getTotalPrice() {
        return price.multiply(BigDecimal.valueOf(quantity));
    }
}
