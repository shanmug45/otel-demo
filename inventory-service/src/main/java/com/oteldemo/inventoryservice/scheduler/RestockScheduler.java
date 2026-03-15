package com.oteldemo.inventoryservice.scheduler;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.Map;

@Component
public class RestockScheduler {

    private static final Logger log = LoggerFactory.getLogger(RestockScheduler.class);
    private final RestTemplate restTemplate = new RestTemplate();

    @Scheduled(fixedDelay = 60000) // Restock every 60 seconds
    public void scheduledRestock() {
        try {
            log.info("Scheduled restock job starting");
            restTemplate.postForObject("http://localhost:8081/api/inventory/restock",
                    Map.of("quantity", 200), Map.class);
            log.info("Scheduled restock completed successfully quantity=200");
        } catch (Exception e) {
            log.error("Scheduled restock failed: {}", e.getMessage());
        }
    }
}
