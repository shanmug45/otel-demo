# OTel Demo — OpenSearch Observability Platform

A complete demo showing how OpenTelemetry (Logs, Metrics, Traces) flows from Java microservices into OpenSearch Dashboards.

```
Java Services
  ├── order-service    (port 8080)
  ├── inventory-service (port 8081)
  └── payment-service  (port 8082)
       │
       ▼  OTLP (HTTP 4318 / gRPC 4317)
  OTel Collector
       │
       ▼  OTLP HTTP
  Data Prepper
  ├── Port 21891 → otel-v1-apm-span-* (traces)
  ├── Port 21892 → otel-logs-*         (logs)
  └── Port 21893 → otel-metrics-*      (metrics)
       │
       ▼
  OpenSearch (port 9200)
       │
       ▼
  OpenSearch Dashboards (port 5601)
```

---

## Prerequisites

- Docker Desktop (with at least **4 GB RAM** allocated)
- Docker Compose v2

---

## Quick Start

```bash
# 1. Clone / enter the project directory
cd otel-demo

# 2. Start everything (first run downloads images + compiles Java, ~5-10 min)
docker compose up --build -d

# 3. Watch logs to confirm startup
docker compose logs -f otel-collector data-prepper opensearch-bootstrap
```

Once all services are healthy, open **OpenSearch Dashboards**:

```
http://localhost:5601
Username: admin
Password: Str0ngP@ss!
```

---

## Dashboards

Two pre-built dashboards are automatically imported on startup.

### 1. Application Logs Dashboard

**Menu → Dashboards → Application Logs Dashboard**

| Panel | Description |
|-------|-------------|
| Total Log Events | Count of all log records ingested |
| Total ERROR Count | Count of ERROR-level records |
| Total WARN Count | Count of WARN-level records |
| Log Levels Over Time | Stacked histogram split by INFO/WARN/ERROR/DEBUG |
| Log Level Distribution | Donut chart of severity mix |
| Logs by Service (Component) | Bar chart grouped by service, stacked by severity |

**Filter by log level** — use the search bar with KQL:
```
severityText: ERROR
severityText: WARN
severityText: INFO
```

**Filter by component/service:**
```
serviceName: "order-service"
serviceName: "inventory-service"
serviceName: "payment-service"
```

**Combine filters:**
```
severityText: ERROR AND serviceName: "payment-service"
```

### 2. Application Health Dashboard

**Menu → Dashboards → Application Health Dashboard**

| Panel | Description |
|-------|-------------|
| Errors by Service | Pie chart showing which services generate errors |
| Logs by Service | Activity volume per service |

---

## Explore Logs with Discover

1. Go to **Discover** and select the `otel-logs-*` index pattern.
2. Add these columns for a log-viewer experience:
   - `time`
   - `severityText`
   - `serviceName`
   - `body`
3. Use the filter bar to narrow by level or service.

**Useful fields in `otel-logs-*`:**

| Field | Description |
|-------|-------------|
| `time` | Timestamp of the log record |
| `severityText` | Log level: `INFO`, `WARN`, `ERROR`, `DEBUG` |
| `severityNumber` | Numeric severity (9=INFO, 13=WARN, 17=ERROR) |
| `body` | Log message text |
| `serviceName` | Service that produced the log |
| `resource.attributes.deployment.environment` | Always `demo` |
| `traceId` | Correlate with traces |
| `spanId` | Span within the trace |
| `attributes.code.namespace` | Java class name |
| `attributes.code.function` | Java method name |

---

## Trace Analytics

Data Prepper writes traces to the `otel-v1-apm-span-*` index. To view them:

1. Go to **Observability → Traces** in the left menu (requires the Trace Analytics plugin).
2. Or explore raw data in **Discover** using the `otel-v1-apm-span-*` index pattern.

---

## Metrics

Metrics land in `otel-metrics-*`. Explore them in **Discover** or build your own visualisations:

- JVM metrics: `jvm.memory.*`, `jvm.gc.*`, `jvm.threads.*`
- HTTP server metrics: `http.server.request.duration`, `http.server.active_requests`
- Process metrics: `process.cpu.usage`, `process.runtime.*`

---

## API Reference — Generate Traffic Manually

The services automatically simulate traffic every 5 seconds. You can also trigger events manually:

```bash
# Create an order
curl -s -X POST http://localhost:8080/api/orders \
  -H "Content-Type: application/json" \
  -d '{"customerId":"CUST-001","itemCount":3,"totalAmount":99.99}' | jq

# List all orders
curl -s http://localhost:8080/api/orders | jq

# Check inventory
curl -s "http://localhost:8081/api/inventory/check?items=5"

# Get inventory status
curl -s http://localhost:8081/api/inventory/status | jq

# Restock inventory
curl -s -X POST http://localhost:8081/api/inventory/restock \
  -H "Content-Type: application/json" \
  -d '{"quantity":100}' | jq

# Payment stats
curl -s http://localhost:8082/api/payments/stats | jq

# Payment health
curl -s http://localhost:8082/api/payments/health | jq
```

---

## How Logs Flow from Java to OpenSearch

```
1. Application code calls:
   log.info("Order created orderId={}", id);
   log.error("Payment declined orderId={}", id);

2. Log4j2 routes to TWO appenders:
   - Console (for docker compose logs)
   - OpenTelemetryAppender (OTel Log4j2 appender)

3. OTel Log4j2 appender converts the log to an OTLP LogRecord
   and sends to OTel Collector at grpc://otel-collector:4317

4. OTel Collector passes through the batch processor and forwards
   to Data Prepper at data-prepper:21892 (gRPC)

5. Data Prepper's otel_logs_source receives the LogRecord,
   transforms it, and writes to OpenSearch index: otel-logs-YYYY.MM.DD

6. OpenSearch Dashboards queries the otel-logs-* index
   for Discover views and visualisations.
```

---

## Troubleshooting

### No data in dashboards

```bash
# Check OTel Collector is receiving data
docker logs otel-collector --tail 50

# Check Data Prepper is processing
docker logs data-prepper --tail 50

# Verify indices exist
curl -sk -u admin:'Str0ngP@ss!' https://localhost:9200/_cat/indices/otel-* | sort

# Check bootstrap ran
docker logs opensearch-bootstrap
```

### Bootstrap or dashboard import failed

Re-run the bootstrap after dashboards are healthy:
```bash
docker compose run --rm opensearch-bootstrap
```

### OpenSearch not starting (vm.max_map_count)

```bash
# macOS with Docker Desktop: increase in Docker Desktop settings
# or from terminal (takes effect until reboot):
sudo sysctl -w vm.max_map_count=262144
```

### Services can't reach each other

Ensure all containers are on the `otel-network` and healthy:
```bash
docker compose ps
docker network inspect otel-demo_otel-network
```

---

## Stop / Cleanup

```bash
# Stop all containers
docker compose down

# Stop and remove all data (full reset)
docker compose down -v
```

---

## Architecture Decisions

| Component | Image | Why |
|-----------|-------|-----|
| OTel Collector | `otel/opentelemetry-collector-contrib` | Vendor-neutral receiver; contrib variant has all exporters |
| Data Prepper | `opensearchproject/data-prepper` | Official bridge from OTLP → OpenSearch index formats |
| OpenSearch | `opensearchproject/opensearch:2.13.0` | Vanilla, no Elastic license restrictions |
| OpenSearch Dashboards | `opensearchproject/opensearch-dashboards:2.13.0` | Kibana fork that works with OpenSearch |
| Java Agent | `opentelemetry-javaagent.jar` | Zero-code HTTP span instrumentation |
| Log4j2 Appender | `opentelemetry-log4j-appender-2.17` | Connects Log4j2 logs to OTel SDK; forwards as OTLP LogRecords |
