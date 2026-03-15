package com.oteldemo.orderservice.controller;

import com.oteldemo.orderservice.model.Order;
import com.oteldemo.orderservice.service.OrderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private static final Logger log = LoggerFactory.getLogger(OrderController.class);
    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @GetMapping
    public ResponseEntity<List<Order>> getAllOrders() {
        log.info("Fetching all orders");
        return ResponseEntity.ok(orderService.getAllOrders());
    }

    @GetMapping("/{orderId}")
    public ResponseEntity<Order> getOrder(@PathVariable String orderId) {
        log.info("Fetching order with id={}", orderId);
        return orderService.findById(orderId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> {
                    log.warn("Order not found id={}", orderId);
                    return ResponseEntity.notFound().build();
                });
    }

    @PostMapping
    public ResponseEntity<Order> createOrder(@RequestBody Order order) {
        log.info("Creating new order for customer={}, items={}", order.getCustomerId(), order.getItemCount());
        try {
            Order created = orderService.createOrder(order);
            log.info("Order created successfully orderId={}, total={}", created.getId(), created.getTotalAmount());
            return ResponseEntity.ok(created);
        } catch (Exception e) {
            log.error("Failed to create order for customer={}: {}", order.getCustomerId(), e.getMessage(), e);
            return ResponseEntity.internalServerError().build();
        }
    }

    @DeleteMapping("/{orderId}")
    public ResponseEntity<Void> cancelOrder(@PathVariable String orderId) {
        log.info("Cancelling order id={}", orderId);
        boolean cancelled = orderService.cancelOrder(orderId);
        if (cancelled) {
            log.info("Order cancelled successfully id={}", orderId);
            return ResponseEntity.noContent().build();
        } else {
            log.error("Failed to cancel order id={} - not found", orderId);
            return ResponseEntity.notFound().build();
        }
    }
}
