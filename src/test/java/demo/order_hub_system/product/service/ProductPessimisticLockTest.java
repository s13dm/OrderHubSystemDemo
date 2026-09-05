package demo.order_hub_system.product.service;

import demo.order_hub_system.product.entity.Product;
import demo.order_hub_system.product.repository.ProductRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 비관적 락(Pessimistic Lock)이 실제로 "동시 접근을 대기시키는지" 검증하는 테스트
 *
 * 낙관적 락(ProductOptimisticLockTest)과의 결정적 차이:
 *   - 낙관적 락 테스트는 하나의 스레드 안에서 em.clear()로 "서로 다른 시점"을 흉내내는
 *     결정적(deterministic) 시뮬레이션으로 충분했음 (충돌은 "저장 시점"에만 확인하니까)
 *   - 비관적 락은 "조회하는 즉시" 잠그고 다른 트랜잭션을 실제로 멈춰 세우는 것이 핵심이라,
 *     진짜로 스레드 두 개를 동시에 띄워야만 그 "대기(blocking)" 현상을 관찰할 수 있음
 *
 * 이 테스트는 @Transactional을 테스트 메서드에 붙이지 않는다 (의도적):
 *   두 스레드가 각자 독립된 진짜 트랜잭션을 가져야 하기 때문 - 테스트 전체를
 *   하나의 트랜잭션으로 묶어버리면애초에 "두 개의 트랜잭션"이라는 전제 자체가 깨짐
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class ProductPessimisticLockTest {

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private PessimisticLockTestHelper helper;

    @Test
    @DisplayName("먼저 잠금을 잡은 트랜잭션이 끝날 때까지, 나중 트랜잭션은 대기했다가 순서대로 처리된다")
    void pessimisticLock_blocksSecondTransactionUntilFirstCommits() throws Exception {
        // given: 재고 10개인 상품 (각 saveAndFlush 호출은 그 자체로 즉시 커밋되는 트랜잭션)
        Product saved = productRepository.saveAndFlush(
                Product.builder().name("비관적 락 테스트 상품").price(new BigDecimal("1000")).stockQuantity(10).build());
        Long id = saved.getId();

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            // A: 잠금을 잡고 1500ms 동안 놓지 않음 (이 스레드가 먼저 실행되도록 유도)
            Future<?> futureA = executor.submit(() -> {
                try {
                    helper.decreaseStockAndHoldLock(id, 3, 1500);
                } catch (InterruptedException e) {
                    throw new RuntimeException(e);
                }
            });

            Thread.sleep(300); // A가 확실히 먼저 락을 잡을 시간을 벌어줌

            // B: 같은 상품에 접근 시도 - A가 커밋(=잠금 해제)할 때까지 여기서 "대기"해야 함
            long beforeB = System.currentTimeMillis();
            Future<?> futureB = executor.submit(() -> {
                try {
                    helper.decreaseStockAndHoldLock(id, 2, 0); // B는 잠금을 오래 잡지 않음
                } catch (InterruptedException e) {
                    throw new RuntimeException(e);
                }
            });

            futureA.get(10, TimeUnit.SECONDS);
            futureB.get(10, TimeUnit.SECONDS);
            long elapsedForB = System.currentTimeMillis() - beforeB;

            // then: B는 A가 끝날 때까지 대기했어야 하므로,
            //       (A의 보유시간 1500ms - B가 늦게 시작한 만큼 300ms) ≈ 1200ms 근처만큼은
            //       최소한 걸렸을 것 (환경 편차 감안해 900ms 이상으로 여유 있게 검증)
            assertThat(elapsedForB).isGreaterThanOrEqualTo(900);

            // 데이터 정합성도 함께 확인: 두 트랜잭션이 순서대로 안전하게 반영되어야 함 (10 - 3 - 2 = 5)
            Product result = productRepository.findById(id).orElseThrow();
            assertThat(result.getStockQuantity()).isEqualTo(5);
        } finally {
            executor.shutdownNow();
        }
    }
}
