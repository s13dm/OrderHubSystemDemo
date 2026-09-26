package demo.order_hub_system.order.dto;

import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.order.entity.OrderStatusHistory;

import java.util.List;

public record OrderDetail(Order order, List<OrderStatusHistory> statusHistory) {
}
