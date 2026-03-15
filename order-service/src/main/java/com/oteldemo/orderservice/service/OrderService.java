package com.oteldemo.orderservice.service;

import com.oteldemo.orderservice.model.Order;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final Map<String, Order> orderStore = new ConcurrentHashMap<>();
    private final WebClient inventoryClient;
    private final WebClient paymentClient;

    private static final String[] CUSTOMERS = {"CUST-001", "CUST-002", "CUST-003", "CUST-004", "CUST-005"};
    private static final Random RANDOM = new Random();

    public OrderService(WebClient.Builder builder) {
        this.inventoryClient = builder.baseUrl("http://inventory-service:8081").build();
        this.paymentClient = builder.baseUrl("http://payment-service:8082").build();
    }

    public List<Order> getAllOrders() {
        return new ArrayList<>(orderStore.values());
    }

    public Optional<Order> findById(String id) {
        return Optional.ofNullable(orderStore.get(id));
    }

    public Order createOrder(Order order) {
        // Simulate inventory check
        try {
            Boolean available = inventoryClient.get()
                    .uri("/api/inventory/check?items=" + order.getItemCount())
                    .retrieve()
                    .bodyToMono(Boolean.class)
                    .block();
            if (Boolean.FALSE.equals(available)) {
                log.warn("Inventory not available for order customerId={} items={}", order.getCustomerId(), order.getItemCount());
                throw new RuntimeException("Inventory not available");
            }
        } catch (Exception e) {
            log.error("Inventory check failed for customerId={}: {}", order.getCustomerId(), e.getMessage());
            throw new RuntimeException("Inventory service unavailable", e);
        }

        // Simulate payment processing
        try {
            Boolean paid = paymentClient.post()
                    .uri("/api/payments/process")
                    .bodyValue(Map.of("orderId", order.getId(), "amount", order.getTotalAmount()))
                    .retrieve()
                    .bodyToMono(Boolean.class)
                    .block();
            if (Boolean.FALSE.equals(paid)) {
                log.error("Payment declined for orderId={} amount={}", order.getId(), order.getTotalAmount());
                throw new RuntimeException("Payment declined");
            }
        } catch (Exception e) {
            log.error("Payment failed for orderId={}: {}", order.getId(), e.getMessage());
            throw new RuntimeException("Payment service error", e);
        }

        order.setStatus("CONFIRMED");
        orderStore.put(order.getId(), order);
        log.info("Order stored in DB orderId={} status=CONFIRMED", order.getId());
        return order;
    }

    public boolean cancelOrder(String orderId) {
        Order order = orderStore.get(orderId);
        if (order == null) {
            return false;
        }
        order.setStatus("CANCELLED");
        log.info("Order status updated orderId={} status=CANCELLED", orderId);
        return true;
    }

    // Simulate continuous traffic for demo purposes
    @Scheduled(fixedDelay = 5000)
    public void simulateOrders() {
        String customer = CUSTOMERS[RANDOM.nextInt(CUSTOMERS.length)];
        int items = RANDOM.nextInt(5) + 1;
        double amount = Math.round(items * (10.0 + RANDOM.nextDouble() * 90.0) * 100.0) / 100.0;

        Order order = new Order(customer, items, amount);
        log.info("Simulating order creation customerId={} items={} amount={}", customer, items, amount);

        try {
            if (RANDOM.nextInt(10) < 2) {
                // 20% chance of simulated error
                log.error("Simulated order processing error for customerId={} - payment gateway timeout", customer);
                return;
            }
            order.setStatus("CONFIRMED");
            orderStore.put(order.getId(), order);
            log.info("Simulated order confirmed orderId={} customer={} total={}", order.getId(), customer, amount);
        } catch (Exception e) {
            log.error("Unexpected error during order simulation: {}", e.getMessage(), e);
        }
    }
}
