package demo.order_hub_system.order.service;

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
        when(orderRepository.findById(10L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> orderService.cancel(10L, "user"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("이미 취소된 주문입니다");

        verifyNoInteractions(orderStatusHistoryRepository, productService);
    }

    private User user(Long id) {
        return User.builder()
                .id(id)
                .username("user")
                .role(User.Role.USER)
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
