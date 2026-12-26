package demo.order_hub_system.order.service;

import demo.order_hub_system.common.metrics.BusinessMetrics;
import demo.order_hub_system.order.dto.OrderDetail;
import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.order.entity.OrderStatusHistory;
import demo.order_hub_system.order.repository.OrderRepository;
import demo.order_hub_system.order.repository.OrderStatusHistoryRepository;
import demo.order_hub_system.product.service.ProductService;
import demo.order_hub_system.user.entity.User;
import demo.order_hub_system.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderRepository orderRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private OrderStatusHistoryRepository orderStatusHistoryRepository;
    @Mock
    private ProductService productService;

    @Mock
    private BusinessMetrics businessMetrics;

    @InjectMocks
    private OrderService orderService;

    @Test
    void getOrderDetailLoadsOrderAndHistoryTogether() {
        User user = user(1L);
        Order order = order(10L, user, OrderStatus.PENDING);
        List<OrderStatusHistory> history = List.of(OrderStatusHistory.builder()
                .order(order)
                .toStatus(OrderStatus.PENDING)
                .changedBy(user)
                .build());

        when(userRepository.findByUsername("user")).thenReturn(Optional.of(user));
        when(orderRepository.findById(10L)).thenReturn(Optional.of(order));
        when(orderStatusHistoryRepository.findByOrderOrderByChangedAtDesc(order)).thenReturn(history);

        OrderDetail result = orderService.getOrderDetail(10L, "user");

        assertThat(result.order()).isSameAs(order);
        assertThat(result.statusHistory()).isSameAs(history);
        verify(orderRepository).findById(10L);
        verify(orderStatusHistoryRepository).findByOrderOrderByChangedAtDesc(order);
    }

    @Test
    void cancelRejectsAlreadyCancelledOrderWithoutRestoringStockAgain() {
        User user = user(1L);
        Order order = order(10L, user, OrderStatus.CANCELLED);

        when(userRepository.findByUsername("user")).thenReturn(Optional.of(user));
        when(orderRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> orderService.cancel(10L, "user"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("이미 취소된 주문입니다");

        verifyNoInteractions(orderStatusHistoryRepository, productService);
    }

    /**
     * 상태 머신 — 종료 상태(COMPLETED)에서는 관리자도 상태를 되돌릴 수 없어야 한다.
     *
     * 수정 전 문제: cancel()은 COMPLETED 주문의 취소를 막지만, updateStatus()(관리자용 임의 상태 변경)는
     * 같은 제약이 없어 관리자가 COMPLETED 주문을 PROCESSING으로 되돌릴 수 있었다.
     * 완료 처리는 배송/정산이 끝났다는 의미라 되돌리면 이력·재고와 어긋난다.
     * (참고: result/HANDOVER.md 9장 "주문 상태 머신과 허용 상태 전이 명시")
     */
    @Test
    void updateStatusRejectsChangingAlreadyCompletedOrder() {
        User admin = adminUser(1L);
        Order order = order(10L, user(2L), OrderStatus.COMPLETED);

        when(userRepository.findByUsername("admin")).thenReturn(Optional.of(admin));
        when(orderRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> orderService.updateStatus(10L, OrderStatus.PROCESSING, "admin"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("완료 또는 취소된 주문은 상태를 변경할 수 없습니다");

        verifyNoInteractions(orderStatusHistoryRepository, productService);
    }

    /** 위와 동일한 이유로, CANCELLED 주문도 다른 상태로 되돌릴 수 없어야 한다. */
    @Test
    void updateStatusRejectsChangingAlreadyCancelledOrder() {
        User admin = adminUser(1L);
        Order order = order(10L, user(2L), OrderStatus.CANCELLED);

        when(userRepository.findByUsername("admin")).thenReturn(Optional.of(admin));
        when(orderRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> orderService.updateStatus(10L, OrderStatus.COMPLETED, "admin"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("완료 또는 취소된 주문은 상태를 변경할 수 없습니다");

        verifyNoInteractions(orderStatusHistoryRepository, productService);
    }

    /** 동일 상태로의 "변경"은 종료 상태여도 허용된다(실질적인 전이가 아니라 아무 일도 하지 않음). */
    @Test
    void updateStatusAllowsNoOpOnAlreadyCompletedOrder() {
        User admin = adminUser(1L);
        Order order = order(10L, user(2L), OrderStatus.COMPLETED);

        when(userRepository.findByUsername("admin")).thenReturn(Optional.of(admin));
        when(orderRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(order));

        orderService.updateStatus(10L, OrderStatus.COMPLETED, "admin");

        assertThat(order.getStatus()).isEqualTo(OrderStatus.COMPLETED);
        verifyNoInteractions(orderStatusHistoryRepository, productService);
    }

    /**
     * 상태 머신 — 전이표에 없는 "뒤로 가기"(PROCESSING → PENDING)도 관리자 변경에서 거부해야 한다.
     * (브랜치: order-status-state-machine-20261219)
     * 수정 전: 종료 상태만 막았기 때문에 처리 중 주문을 대기중으로 되돌릴 수 있었다.
     */
    @Test
    void updateStatusRejectsGoingBackFromProcessingToPending() {
        User admin = adminUser(1L);
        Order order = order(10L, user(2L), OrderStatus.PROCESSING);

        when(userRepository.findByUsername("admin")).thenReturn(Optional.of(admin));
        when(orderRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> orderService.updateStatus(10L, OrderStatus.PENDING, "admin"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("처리중 상태에서 대기중 상태로 변경할 수 없습니다");

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PROCESSING);
        verifyNoInteractions(orderStatusHistoryRepository, productService);
    }

    /** 표에 있는 전이(PENDING → PROCESSING)는 여전히 이력과 함께 정상 처리된다. */
    @Test
    void updateStatusAllowsPendingToProcessingAndRecordsHistory() {
        User admin = adminUser(1L);
        Order order = order(10L, user(2L), OrderStatus.PENDING);

        when(userRepository.findByUsername("admin")).thenReturn(Optional.of(admin));
        when(orderRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(order));

        orderService.updateStatus(10L, OrderStatus.PROCESSING, "admin");

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PROCESSING);
        verify(orderStatusHistoryRepository).save(org.mockito.ArgumentMatchers.any(OrderStatusHistory.class));
    }

    /**
     * 상태 머신 — 결제 승인 경로(completeAfterPayment)도 같은 전이표를 따라야 한다.
     * 수정 전: 이 메서드는 COMPLETED만 확인하고 setStatus를 호출해, 취소된 주문도 COMPLETED로
     * 되살릴 수 있었다(PaymentService가 앞에서 막아 주지만, 취소와 결제가 경합하면 안쪽 트랜잭션에서
     * 새로 읽은 주문이 이미 CANCELLED일 수 있다 — HANDOVER 9장 결제 후속 허점 ④).
     */
    @Test
    void completeAfterPaymentRejectsCancelledOrder() {
        User user = user(1L);
        Order order = order(10L, user, OrderStatus.CANCELLED);

        assertThatThrownBy(() -> orderService.completeAfterPayment(order, user))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("이미 취소된 주문입니다");

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        verifyNoInteractions(orderStatusHistoryRepository);
    }

    private User user(Long id) {
        return User.builder()
                .id(id)
                .username("user")
                .role(User.Role.USER)
                .build();
    }

    private User adminUser(Long id) {
        return User.builder()
                .id(id)
                .username("admin")
                .role(User.Role.ADMIN)
                .build();
    }

    private Order order(Long id, User user, OrderStatus status) {
        return Order.builder()
                .id(id)
                .user(user)
                .status(status)
                .build();
    }
}
