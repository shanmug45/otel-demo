package com.oteldemo.orderservice.model;

import java.time.Instant;
import java.util.UUID;

public class Order {
    private String id;
    private String customerId;
    private int itemCount;
    private double totalAmount;
    private String status;
    private Instant createdAt;

    public Order() {
        this.id = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        this.createdAt = Instant.now();
        this.status = "PENDING";
    }

    public Order(String customerId, int itemCount, double totalAmount) {
        this();
        this.customerId = customerId;
        this.itemCount = itemCount;
        this.totalAmount = totalAmount;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getCustomerId() { return customerId; }
    public void setCustomerId(String customerId) { this.customerId = customerId; }
    public int getItemCount() { return itemCount; }
    public void setItemCount(int itemCount) { this.itemCount = itemCount; }
    public double getTotalAmount() { return totalAmount; }
    public void setTotalAmount(double totalAmount) { this.totalAmount = totalAmount; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
