package demo.order_hub_system.product.service;

import demo.order_hub_system.product.entity.Product;
import demo.order_hub_system.product.repository.ProductRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 비관적 락 테스트 전용 헬퍼 (src/test 소속 - 프로덕션 코드가 아님)
 *
 * 왜 별도 빈으로 분리했는가:
 *   - "락을 잡은 채로 일부러 오래 대기(Thread.sleep)"하는 로직은 순전히 테스트에서
 *     "다른 트랜잭션이 실제로 대기하는지"를 관찰 가능하게 만들기 위한 장치일 뿐,
 *     프로덕션 서비스 코드(ProductService)에 넣을 이유가 없음
 *   - @Component로 등록해두면 @SpringBootTest가 메인 애플리케이션과 동일한
 *     컴포넌트 스캔 범위(demo.order_hub_system 이하)를 쓰기 때문에,
 *     src/test 아래에 있어도 정상적으로 빈으로 등록되어 트랜잭션 프록시가 적용됨
 *     (테스트 클래스 안에서 자기 자신을 호출하는 self-invocation이 아니므로
 *      @Transactional이 정상적으로 새 트랜잭션을 만들어줌)
 */
@Component
public class PessimisticLockTestHelper {

    @Autowired
    private ProductRepository productRepository;

    /**
     * 비관적 락으로 상품을 조회한 뒤, holdMillis만큼 그 잠금을 놓지 않고 버팀
     *
     * @param productId  대상 상품 id
     * @param quantity   차감할 수량
     * @param holdMillis 잠금을 잡은 채로 대기할 시간(ms) - 이 시간 동안 다른 트랜잭션은
     *                   이 상품 행에 대한 PESSIMISTIC_WRITE 조회 시 블로킹됨
     */
    @Transactional
    public void decreaseStockAndHoldLock(Long productId, int quantity, long holdMillis) throws InterruptedException {
        Product product = productRepository.findByIdForUpdate(productId)
                .orElseThrow(() -> new IllegalArgumentException("상품을 찾을 수 없습니다"));

        if (holdMillis > 0) {
            Thread.sleep(holdMillis); // 잠금을 잡은 상태를 일부러 오래 유지
        }

        product.decreaseStock(quantity);
        // 메서드 종료 시 트랜잭션 커밋 -> 이 시점에 비로소 잠금이 풀림
    }
}
