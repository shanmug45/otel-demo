package com.oteldemo.paymentservice.controller;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;

@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    private static final Logger log = LoggerFactory.getLogger(PaymentController.class);
    private static final Random RANDOM = new Random();

    private final AtomicLong totalRevenue = new AtomicLong(0);
    private final AtomicLong transactionCount = new AtomicLong(0);
    private final AtomicLong failedTransactions = new AtomicLong(0);

    @PostMapping("/process")
    public ResponseEntity<Boolean> processPayment(@RequestBody Map<String, Object> payload) {
        String orderId = (String) payload.getOrDefault("orderId", "UNKNOWN");
        double amount = ((Number) payload.getOrDefault("amount", 0.0)).doubleValue();

        log.info("Processing payment orderId={} amount={}", orderId, amount);

        // Simulate different failure scenarios
        int scenario = RANDOM.nextInt(20);

        if (scenario == 0) {
            failedTransactions.incrementAndGet();
            log.error("Payment DECLINED - insufficient funds orderId={} amount={}", orderId, amount);
            return ResponseEntity.ok(false);
        }

        if (scenario == 1) {
            failedTransactions.incrementAndGet();
            log.error("Payment gateway TIMEOUT orderId={} amount={} gateway=STRIPE", orderId, amount);
            return ResponseEntity.internalServerError().build();
        }

        if (scenario == 2) {
            log.warn("Payment fraud check triggered orderId={} amount={} - manual review required", orderId, amount);
        }

        // Successful payment
        transactionCount.incrementAndGet();
        totalRevenue.addAndGet((long) amount);
        log.info("Payment APPROVED orderId={} amount={} transactionId=TXN-{} totalRevenue={}",
                orderId, amount, System.currentTimeMillis() % 100000, totalRevenue.get());
        return ResponseEntity.ok(true);
    }

    @GetMapping("/stats")
    public ResponseEntity<Map<String, Object>> getStats() {
        long failed = failedTransactions.get();
        long total = transactionCount.get();
        double successRate = total + failed > 0 ? (double) total / (total + failed) * 100 : 100.0;

        log.info("Payment stats requested - total={} failed={} successRate={:.1f}%", total, failed, successRate);
        return ResponseEntity.ok(Map.of(
                "totalTransactions", total,
                "failedTransactions", failed,
                "successRate", Math.round(successRate * 10.0) / 10.0,
                "totalRevenue", totalRevenue.get()
        ));
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        long failed = failedTransactions.get();
        long total = transactionCount.get();
        double failRate = total + failed > 0 ? (double) failed / (total + failed) * 100 : 0;

        if (failRate > 20) {
            log.error("Payment service UNHEALTHY - failure rate={:.1f}%", failRate);
            return ResponseEntity.ok(Map.of("status", "UNHEALTHY", "failureRate", String.format("%.1f%%", failRate)));
        }
        log.info("Payment service health check - status=HEALTHY failureRate={:.1f}%", failRate);
        return ResponseEntity.ok(Map.of("status", "HEALTHY", "failureRate", String.format("%.1f%%", failRate)));
    }
}
