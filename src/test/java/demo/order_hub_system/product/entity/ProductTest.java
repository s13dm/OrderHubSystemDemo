package demo.order_hub_system.product.entity;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Product 엔티티의 재고 도메인 로직에 대한 순수 단위 테스트 (Spring 컨텍스트 없이 JUnit만으로 실행)
 *
 * TDD로 작성했던 순서 (Red → Green → Refactor):
 *   1. RED   : decreaseStock_exactAmount, decreaseStock_nonPositiveQuantity 등을 먼저 작성
 *              → decreaseStock()에 수량 검증(quantity <= 0)이 없어서 실패
 *   2. GREEN : Product.decreaseStock()/increaseStock()에 "0 이하 수량 거부" 검증을 추가해 통과시킴
 *   3. REFACTOR : 매 테스트마다 반복되는 Product 생성 코드를 @BeforeEach로 추출
 *
 * DB/트랜잭션이 필요 없는 "엔티티 자체의 규칙"만 검증 - 동시성(낙관적 락) 테스트는
 * ProductOptimisticLockTest(@DataJpaTest)에서 별도로 다룸.
 */
class ProductTest {

    private Product product;

    @BeforeEach
    void setUp() {
        product = Product.builder()
                .name("테스트 상품")
                .price(new BigDecimal("10000"))
                .stockQuantity(10)
                .build();
    }

    @Nested
    @DisplayName("재고 차감 (decreaseStock)")
    class DecreaseStock {

        @Test
        @DisplayName("재고보다 적은 수량을 차감하면 재고가 정확히 줄어든다")
        void decreaseStock_success() {
            product.decreaseStock(3);

            assertThat(product.getStockQuantity()).isEqualTo(7);
        }

        @Test
        @DisplayName("재고와 정확히 같은 수량을 차감하면 재고가 0이 된다 (경계값)")
        void decreaseStock_exactAmount() {
            product.decreaseStock(10);

            assertThat(product.getStockQuantity()).isZero();
        }

        @Test
        @DisplayName("재고보다 많은 수량을 차감하려 하면 IllegalStateException이 발생하고 재고는 변하지 않는다")
        void decreaseStock_insufficientStock() {
            assertThatThrownBy(() -> product.decreaseStock(11))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("재고가 부족합니다");

            // 예외가 발생하면 재고는 원자적으로 그대로 유지되어야 함 (중간 상태로 깨지면 안 됨)
            assertThat(product.getStockQuantity()).isEqualTo(10);
        }

        @Test
        @DisplayName("0 이하의 수량을 차감하려 하면 IllegalArgumentException이 발생한다")
        void decreaseStock_nonPositiveQuantity() {
            assertThatThrownBy(() -> product.decreaseStock(0))
                    .isInstanceOf(IllegalArgumentException.class);

            assertThatThrownBy(() -> product.decreaseStock(-1))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("재고 복구 (increaseStock)")
    class IncreaseStock {

        @Test
        @DisplayName("재고를 복구하면 수량만큼 증가한다")
        void increaseStock_success() {
            product.increaseStock(5);

            assertThat(product.getStockQuantity()).isEqualTo(15);
        }

        @Test
        @DisplayName("0 이하의 수량을 복구하려 하면 IllegalArgumentException이 발생한다")
        void increaseStock_nonPositiveQuantity() {
            assertThatThrownBy(() -> product.increaseStock(0))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
