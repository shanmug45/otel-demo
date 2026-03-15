package com.oteldemo.inventoryservice.controller;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

@RestController
@RequestMapping("/api/inventory")
public class InventoryController {

    private static final Logger log = LoggerFactory.getLogger(InventoryController.class);
    private static final Random RANDOM = new Random();

    private final AtomicInteger stockLevel = new AtomicInteger(500);

    @GetMapping("/check")
    public ResponseEntity<Boolean> checkInventory(@RequestParam int items) {
        int current = stockLevel.get();
        log.info("Inventory check requested items={} currentStock={}", items, current);

        if (current < items) {
            log.warn("Inventory insufficient requested={} available={}", items, current);
            return ResponseEntity.ok(false);
        }

        // 5% simulated failure rate
        if (RANDOM.nextInt(20) == 0) {
            log.error("Inventory system error - DB connection timeout while checking stock for items={}", items);
            return ResponseEntity.internalServerError().build();
        }

        stockLevel.addAndGet(-items);
        log.info("Inventory reserved items={} remainingStock={}", items, stockLevel.get());
        return ResponseEntity.ok(true);
    }

    @PostMapping("/restock")
    public ResponseEntity<Map<String, Object>> restock(@RequestBody Map<String, Integer> body) {
        int quantity = body.getOrDefault("quantity", 100);
        int newLevel = stockLevel.addAndGet(quantity);
        log.info("Stock replenished quantity={} newTotalStock={}", quantity, newLevel);
        return ResponseEntity.ok(Map.of("stockLevel", newLevel, "restocked", quantity));
    }

    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> getStatus() {
        int level = stockLevel.get();
        String healthStatus = level > 100 ? "HEALTHY" : level > 20 ? "LOW" : "CRITICAL";
        if ("CRITICAL".equals(healthStatus)) {
            log.error("Inventory CRITICAL - stock level at {} units", level);
        } else if ("LOW".equals(healthStatus)) {
            log.warn("Inventory LOW - stock level at {} units", level);
        } else {
            log.info("Inventory status check - level={} status={}", level, healthStatus);
        }
        return ResponseEntity.ok(Map.of("stockLevel", level, "status", healthStatus));
    }
}
