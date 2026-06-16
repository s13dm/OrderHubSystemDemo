package demo.order_hub_system.order.service;

import demo.order_hub_system.order.dto.OrderCreateRequest;
import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.order.repository.OrderRepository;
import demo.order_hub_system.user.entity.User;
import demo.order_hub_system.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orderRepository;
    private final UserRepository userRepository;

    public List<Order> getOrdersForUser(String username) {
        User user = findUser(username);
        if (user.getRole() == User.Role.ADMIN) {
            return orderRepository.findAllByOrderByCreatedAtDesc();
        }
        return orderRepository.findByUserOrderByCreatedAtDesc(user);
    }

    public Order getOrder(Long id, String username) {
        User user = findUser(username);
        Order order = orderRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("주문을 찾을 수 없습니다"));
        if (user.getRole() != User.Role.ADMIN && !order.getUser().getId().equals(user.getId())) {
            throw new AccessDeniedException("접근 권한이 없습니다");
        }
        return order;
    }

    @Transactional
    public Order create(OrderCreateRequest req, String username) {
        User user = findUser(username);
        Order order = Order.builder()
                .user(user)
                .productName(req.getProductName())
                .quantity(req.getQuantity())
                .price(req.getPrice())
                .orderNote(req.getOrderNote())
                .status(OrderStatus.PENDING)
                .build();
        return orderRepository.save(order);
    }

    @Transactional
    public void updateStatus(Long id, OrderStatus status, String username) {
        User user = findUser(username);
        if (user.getRole() != User.Role.ADMIN) {
            throw new AccessDeniedException("관리자만 상태를 변경할 수 있습니다");
        }
        Order order = orderRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("주문을 찾을 수 없습니다"));
        order.setStatus(status);
    }

    @Transactional
    public void cancel(Long id, String username) {
        User user = findUser(username);
        Order order = orderRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("주문을 찾을 수 없습니다"));
        if (user.getRole() != User.Role.ADMIN && !order.getUser().getId().equals(user.getId())) {
            throw new AccessDeniedException("접근 권한이 없습니다");
        }
        if (order.getStatus() == OrderStatus.COMPLETED) {
            throw new IllegalStateException("완료된 주문은 취소할 수 없습니다");
        }
        order.setStatus(OrderStatus.CANCELLED);
    }

    public Map<String, Long> getStats(String username) {
        User user = findUser(username);
        if (user.getRole() == User.Role.ADMIN) {
            return Map.of(
                "total",      orderRepository.count(),
                "pending",    orderRepository.countByStatus(OrderStatus.PENDING),
                "processing", orderRepository.countByStatus(OrderStatus.PROCESSING),
                "completed",  orderRepository.countByStatus(OrderStatus.COMPLETED),
                "cancelled",  orderRepository.countByStatus(OrderStatus.CANCELLED)
            );
        }
        return Map.of(
            "total",      orderRepository.countByUser(user),
            "pending",    orderRepository.countByUserAndStatus(user, OrderStatus.PENDING),
            "processing", orderRepository.countByUserAndStatus(user, OrderStatus.PROCESSING),
            "completed",  orderRepository.countByUserAndStatus(user, OrderStatus.COMPLETED),
            "cancelled",  orderRepository.countByUserAndStatus(user, OrderStatus.CANCELLED)
        );
    }

    private User findUser(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new IllegalArgumentException("사용자를 찾을 수 없습니다"));
    }
}
