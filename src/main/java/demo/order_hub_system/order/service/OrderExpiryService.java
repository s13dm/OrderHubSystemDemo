package demo.order_hub_system.order.service;

import demo.order_hub_system.common.metrics.BusinessMetrics;
import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.order.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Limit;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * order-expiry-20261226: 결제하지 않은 채 기한이 지난 주문을 취소해 재고를 돌려놓는다
 * (개념: study/study_unpaid-order-expiry.md).
 *
 * 일부러 @Transactional을 붙이지 않는다. 주문마다 별도 트랜잭션이어야 한 건의 실패가
 * 나머지를 롤백하지 않고, 잠금도 한 건씩만 잡는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderExpiryService {

    private static final Limit BATCH = Limit.of(100);

    private final OrderRepository orderRepository;
    private final OrderService orderService;
    private final BusinessMetrics businessMetrics;

    /** @return 이번 실행에서 취소한 주문 수 */
    public int expireOrdersCreatedBefore(LocalDateTime cutoff) {
        int expired = 0;
        for (Long id : orderRepository.findUnpaidIdsCreatedBefore(OrderStatus.PENDING, cutoff, BATCH)) {
            try {
                if (orderService.expire(id, cutoff)) {
                    expired++;
                }
            } catch (ObjectOptimisticLockingFailureException e) {
                // 같은 상품의 재고가 동시에 바뀐 경우. 주문은 대기중으로 남아 다음 주기에 다시 시도한다
                businessMetrics.optimisticLockConflict();
                log.info("주문 {} 만료 처리 충돌, 다음 주기에 재시도", id);
            } catch (RuntimeException e) {
                log.warn("주문 {} 만료 처리 실패", id, e);
            }
        }
        return expired;
    }
}
