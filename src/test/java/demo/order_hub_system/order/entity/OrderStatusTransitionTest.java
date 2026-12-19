package demo.order_hub_system.order.entity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static demo.order_hub_system.order.entity.OrderStatus.CANCELLED;
import static demo.order_hub_system.order.entity.OrderStatus.COMPLETED;
import static demo.order_hub_system.order.entity.OrderStatus.PENDING;
import static demo.order_hub_system.order.entity.OrderStatus.PROCESSING;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * 주문 상태 머신의 "허용 전이표"를 검증한다 (브랜치: order-status-state-machine-20261219).
 *
 * 검증 내용:
 *   - 모든 (현재 상태 → 다음 상태) 16개 조합이 표와 정확히 일치하는가
 *     (표에 없는 조합까지 전부 나열하므로, 나중에 enum 값이나 규칙이 바뀌면 여기서 바로 드러난다)
 *   - 종료 상태(COMPLETED/CANCELLED)에서는 어디로도 나갈 수 없는가
 *   - 같은 상태로의 "전이"는 항상 허용되는가 (관리자 화면에서 같은 값을 다시 선택하는 no-op)
 *
 * 허용 전이표:
 *   PENDING    → PROCESSING, COMPLETED(결제 승인), CANCELLED
 *   PROCESSING → COMPLETED, CANCELLED          (PENDING으로 되돌리기는 불가)
 *   COMPLETED  → (없음)
 *   CANCELLED  → (없음)
 */
class OrderStatusTransitionTest {

    @Test
    @DisplayName("16개 조합이 허용 전이표와 정확히 일치한다")
    void transitionTableMatchesExactly() {
        // 행: 현재 상태, 열: 다음 상태 (PENDING, PROCESSING, COMPLETED, CANCELLED 순서)
        boolean[][] expected = {
                /* PENDING    */ {true,  true,  true,  true},
                /* PROCESSING */ {false, true,  true,  true},
                /* COMPLETED  */ {false, false, true,  false},
                /* CANCELLED  */ {false, false, false, true},
        };
        OrderStatus[] all = {PENDING, PROCESSING, COMPLETED, CANCELLED};

        for (int from = 0; from < all.length; from++) {
            for (int to = 0; to < all.length; to++) {
                assertThat(all[from].canTransitionTo(all[to]))
                        .as("%s -> %s", all[from], all[to])
                        .isEqualTo(expected[from][to]);
            }
        }
    }

    @Test
    @DisplayName("진행 중 주문은 PENDING으로 되돌릴 수 없다")
    void processingCannotGoBackToPending() {
        assertThat(PROCESSING.canTransitionTo(PENDING)).isFalse();
    }

    @Test
    @DisplayName("종료 상태는 COMPLETED/CANCELLED뿐이다")
    void onlyCompletedAndCancelledAreTerminal() {
        assertThat(PENDING.isTerminal()).isFalse();
        assertThat(PROCESSING.isTerminal()).isFalse();
        assertThat(COMPLETED.isTerminal()).isTrue();
        assertThat(CANCELLED.isTerminal()).isTrue();
    }

    @Test
    @DisplayName("화면 select에 보여줄 상태 목록은 '현재 상태 자신 + 갈 수 있는 상태'다")
    void selectableStatusesIncludeCurrentAndAllowedNext() {
        assertThat(PENDING.selectableStatuses()).containsExactly(PENDING, PROCESSING, COMPLETED, CANCELLED);
        assertThat(PROCESSING.selectableStatuses()).containsExactly(PROCESSING, COMPLETED, CANCELLED);
        assertThat(COMPLETED.selectableStatuses()).containsExactly(COMPLETED);
        assertThat(CANCELLED.selectableStatuses()).containsExactly(CANCELLED);
    }
}
