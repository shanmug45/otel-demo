# The Idiot's Guide to This OTel + OpenSearch Demo

> **Who this is for:** You know Java. You've used `log.info()` and `log.error()`. But you've never heard of OpenTelemetry, OTel Collector, Data Prepper, or OpenSearch. This guide explains exactly what every piece does, why it exists, and how your `log.info()` line ends up as a searchable, filterable, chartable record in a dashboard.

---

## The Problem We're Solving

When you write this in Java:

```java
log.info("Order created orderId={}", orderId);
log.error("Payment declined orderId={}", orderId);
```

Logback prints it to the **console**. That's fine when you have one service running locally. But what happens when you have:

- 3 microservices running in Docker
- Each producing hundreds of log lines per minute
- You need to find the one `ERROR` that happened 2 hours ago across all services
- You want to see *which service* has the most errors at a glance

You can't `grep` a dashboard. You need a **log aggregation platform**.

That's what this entire stack is: a pipeline that takes your `log.info()` and makes it searchable and visualisable in a browser.

---

## The Big Picture — The Pipeline

```
Your Java code
    │  log.info("Order created")
    │
    ▼
[Logback]                    ← Java's standard logging framework
    │
    │  OTel Logback Appender  (converts log to standard format)
    │
    ▼
[OTel Collector]             ← Receives, processes, forwards signals
    │
    │  gRPC (a fast network protocol)
    │
    ▼
[Data Prepper]               ← Transforms OTel format → OpenSearch format
    │
    │  HTTP to OpenSearch
    │
    ▼
[OpenSearch]                 ← Database that stores and indexes everything
    │
    ▼
[OpenSearch Dashboards]      ← The browser UI for searching and charting
```

Each arrow is a **network call**. Everything runs as a separate Docker container. Let's understand each piece.

---

## Piece 1 — OpenTelemetry (OTel): What Is It?

**OpenTelemetry** is an open standard (not a tool, not a company — a specification) for how applications should emit **observability data**.

There are 3 types of observability data, called **signals**:

### 1. Logs
The familiar `log.info(...)` output. In OTel format, a log is called a **LogRecord** and looks like this in JSON:

```json
{
  "timeUnixNano": "1710000000000000000",
  "severityText": "INFO",
  "severityNumber": 9,
  "body": { "stringValue": "Order created orderId=ORD-001" },
  "attributes": [...],
  "resource": {
    "attributes": [
      { "key": "service.name", "value": { "stringValue": "order-service" } }
    ]
  }
}
```

Notice it includes **which service** produced it, the **severity level**, and a **timestamp** — structured so machines can process it, not just humans.

### 2. Metrics
Numbers measured over time. For example: "How much JVM heap memory is used?" or "How many HTTP requests per second?"

In OTel, a metric looks like:

```json
{
  "name": "jvm.memory.used",
  "unit": "By",
  "gauge": {
    "dataPoints": [{ "asInt": 52428800, "timeUnixNano": "..." }]
  }
}
```

Your Spring Boot app automatically emits dozens of JVM metrics via the **OTel Java Agent** (more on that below).

### 3. Traces
A trace tracks a single request as it goes through multiple services. If a user places an order and that triggers inventory check + payment, all 3 operations become **spans** linked by a **traceId**.

```
Trace ID: abc123
├── Span: POST /api/orders       (order-service, 120ms)
│   ├── Span: checkInventory()   (inventory-service, 45ms)
│   └── Span: processPayment()   (payment-service, 60ms)
```

---

## Piece 2 — OTLP: The Language They Speak

All three signals (logs, metrics, traces) are sent using a protocol called **OTLP** — OpenTelemetry Protocol.

OTLP uses **gRPC** (Google Remote Procedure Call) — a fast binary protocol. Think of it like HTTP but faster and more efficient, using Protocol Buffers instead of JSON.

This is why Data Prepper listens on ports like `21892` and not simple HTTP: it's a gRPC server waiting to receive OTLP data.

**Why not just use HTTP/JSON directly?**  
gRPC is strongly typed, compact, and efficient. A single gRPC message can carry thousands of log records in a few kilobytes. HTTP/JSON with the same data would be 5-10x larger.

---

## Piece 3 — The OTel Java Agent: Zero-Code Instrumentation

In your `docker-compose.yml`, the Java services are started like this:

```yaml
environment:
  JAVA_TOOL_OPTIONS: "-javaagent:/app/opentelemetry-javaagent.jar"
```

The **Java Agent** is a `.jar` file that attaches to the JVM *before* your application starts. It uses Java's bytecode manipulation APIs to automatically instrument your code — **without you writing a single line of OTel code**.

It automatically captures:
- Every incoming HTTP request (method, URL, status code, duration)
- Every outgoing HTTP call
- JVM metrics: heap memory, garbage collection, thread count, CPU usage
- Database queries (if you used JDBC)

**Analogy:** It's like a transparent wrapper around your app that watches everything that goes in and out, measures it, and reports it.

The agent is configured with environment variables:

```yaml
OTEL_EXPORTER_OTLP_ENDPOINT: http://otel-collector:4318
OTEL_SERVICE_NAME: order-service
OTEL_RESOURCE_ATTRIBUTES: service.namespace=otel-demo,team=orders
```

- `OTEL_EXPORTER_OTLP_ENDPOINT` — where to send the data (the OTel Collector)
- `OTEL_SERVICE_NAME` — labels all data with the service name
- `OTEL_RESOURCE_ATTRIBUTES` — extra metadata attached to every record

---

## Piece 4 — The OTel Logback Appender: Connecting Your Logs

The Java Agent captures HTTP spans and JVM metrics automatically, but your **`log.info()`** calls are handled by **Logback** (the logging framework). Logback doesn't know about OTel by default.

Enter the **OTel Logback Appender** — a dependency you add to `pom.xml`:

```xml
<dependency>
    <groupId>io.opentelemetry.instrumentation</groupId>
    <artifactId>opentelemetry-logback-appender-1.0</artifactId>
    <version>2.3.0-alpha</version>
</dependency>
```

You configure it in `logback-spring.xml`:

```xml
<appender name="OpenTelemetry"
          class="io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender">
    <captureExperimentalAttributes>true</captureExperimentalAttributes>
    <captureCodeAttributes>true</captureCodeAttributes>
</appender>

<root level="INFO">
    <appender-ref ref="CONSOLE" />        <!-- still prints to console -->
    <appender-ref ref="OpenTelemetry" />  <!-- also sends to OTel Collector -->
</root>
```

So every `log.info()` now goes to **two places**:
1. The Docker console (visible with `docker compose logs`)
2. The OTel Collector (as a structured OTLP LogRecord)

**What `captureCodeAttributes` does:** It records exactly which Java class and method generated the log — so you can see `attributes.code.namespace = com.oteldemo.orderservice.service.OrderService` in your log record.

---

## Piece 5 — OTel Collector: The Central Hub

The **OTel Collector** is a standalone server (runs as `otel/opentelemetry-collector-contrib` Docker image) that:
1. **Receives** signals from apps via OTLP
2. **Processes** them (batching, adding attributes, memory limit)
3. **Exports** them to one or more destinations

Its config file (`otel-collector/otel-collector-config.yaml`) has three sections:

### Receivers — What it listens for
```yaml
receivers:
  otlp:
    protocols:
      grpc:
        endpoint: 0.0.0.0:4317   # Java Agent sends here
      http:
        endpoint: 0.0.0.0:4318   # Logback Appender sends here
```

### Processors — What it does to the data
```yaml
processors:
  batch:
    timeout: 5s              # collect for 5 seconds, then send in bulk
    send_batch_size: 512     # or when 512 items accumulate
  
  resource:
    attributes:
      - key: deployment.environment
        value: "demo"        # stamp every record with environment=demo
        action: upsert
  
  memory_limiter:
    limit_mib: 512           # don't use more than 512MB RAM
```

**Why batching?** Sending one log at a time is slow (one network round-trip per log). Batching groups 512 logs into a single network call — 512x more efficient.

### Exporters — Where it sends the data
```yaml
exporters:
  otlp/dataprepper_logs:
    endpoint: data-prepper:21892   # gRPC to Data Prepper
    tls:
      insecure: true               # no SSL (it's a closed Docker network)
  
  debug:
    verbosity: basic               # also prints to collector's own logs
```

### Pipelines — Wiring it together
```yaml
service:
  pipelines:
    logs:
      receivers: [otlp]
      processors: [memory_limiter, resource, batch]
      exporters: [otlp/dataprepper_logs, debug]

    traces:
      receivers: [otlp]
      processors: [memory_limiter, resource, batch]
      exporters: [otlp/dataprepper_traces, debug]

    metrics:
      receivers: [otlp]
      processors: [memory_limiter, resource, batch]
      exporters: [otlp/dataprepper_metrics, debug]
```

Each pipeline is independent. Logs, traces, and metrics go to separate Data Prepper ports.

---

## Piece 6 — Data Prepper: The Translator

**Data Prepper** is an OpenSearch project tool that bridges OTLP format to OpenSearch's native format.

**Why is it needed?**  
OTLP is a generic format. OpenSearch has specific expectations about how trace data should be structured (e.g., it wants span data in a very particular schema for its Trace Analytics UI). Data Prepper handles that translation.

Its config (`data-prepper/pipelines.yaml`) defines three pipelines:

```yaml
log-pipeline:
  source:
    otel_logs_source:
      port: 21892    # gRPC port — receives from OTel Collector
      ssl: false
  sink:
    - opensearch:
        hosts: ["https://opensearch-node:9200"]
        username: "admin"
        password: "Str0ngP@ss!"
        index: "otel-logs-%{yyyy.MM.dd}"   # creates a new index each day
```

The `%{yyyy.MM.dd}` pattern means today's logs go to `otel-logs-2026.03.13`, tomorrow's to `otel-logs-2026.03.14`, and so on. This is called **daily index rotation** — it makes it easy to delete old data and keeps index size manageable.

**What Data Prepper writes to OpenSearch:**  
It takes the OTLP LogRecord and flattens it into a simple JSON document:

```json
{
  "time": "2026-03-13T14:40:07.323Z",
  "severityText": "INFO",
  "severityNumber": 9,
  "body": "Order created orderId=ORD-001",
  "serviceName": "order-service",
  "traceId": "e8826bef5249c874190db8c1c07626e7",
  "spanId": "6bc56d787116b44b"
}
```

Each log line from your Java app becomes one JSON document.

---

## Piece 7 — OpenSearch: The Database

**OpenSearch** is a search-and-analytics database (a fork of Elasticsearch). It's different from a regular database like PostgreSQL in a few key ways:

### It indexes every word
In a regular SQL database, to search for "payment declined" in a `message` column, you'd do a slow `LIKE '%payment declined%'` full table scan.

In OpenSearch, every word is indexed. Searching across 10 million log records for `"payment declined"` takes **milliseconds**, not minutes.

### Documents, not rows
Data is stored as **JSON documents** in **indices** (plural of index). An index is roughly equivalent to a SQL table.

- `otel-logs-2026.03.13` = today's log index
- `otel-metrics-2026.03.13` = today's metrics index
- `otel-v1-apm-span-000001` = trace spans index

### Field types matter
When OpenSearch first sees a field, it decides its **type** based on the value:
- A string → `text` (full-text searchable, but not sortable/aggregatable)
- A number → `long` or `float`
- An ISO date string → `date`

For dashboards to group/count by a field (e.g., "count logs per service"), the field needs to be `keyword` type. That's why we defined an **index template** in our bootstrap:

```json
"serviceName": { "type": "keyword" }
```

This tells OpenSearch: before you receive any data, know that `serviceName` is a keyword — so it's aggregatable and sortable.

### KQL — Kibana/OpenSearch Query Language
When you type in the search bar on a dashboard, you're using KQL:

```
severityText: "ERROR"                              → exact match
body: "payment"                                    → full-text search
severityText: "ERROR" AND serviceName: "order-service"  → AND
severityText: "ERROR" OR severityText: "WARN"      → OR
```

KQL is translated by Dashboards into an OpenSearch query which looks like:

```json
{
  "query": {
    "bool": {
      "must": [
        { "term": { "severityText.keyword": "ERROR" } },
        { "term": { "serviceName": "order-service" } }
      ]
    }
  }
}
```

---

## Piece 8 — OpenSearch Dashboards: The UI

**OpenSearch Dashboards** is the browser UI for OpenSearch (it's a fork of Kibana). It provides:

### Discover
Raw log explorer. You select an index pattern (`otel-logs-*`), set a time range, and see every document. You can add columns, sort, and filter.

**Index pattern** is a wildcard that matches multiple indices. `otel-logs-*` matches `otel-logs-2026.03.13`, `otel-logs-2026.03.14`, etc., so you can query across multiple days with one search.

### Visualize
Build charts from aggregations. For example, a **Terms aggregation** on `severityText.keyword` counts how many documents have each value:

```
INFO  → 842
ERROR → 37
WARN  → 12
```

Display that as a pie chart and you get "Log Level Distribution".

A **Date Histogram** groups documents by time bucket (every minute, every hour) and counts them — that's the "Log Levels Over Time" bar chart.

### Dashboard
A collection of saved visualizations arranged on a page. You can:
- Set a global time range (top-right) that applies to all panels
- Type a KQL filter that applies to all panels
- Click a slice of a pie chart to filter the whole dashboard

---

## The Bootstrap Container: Automated Setup

When you run `docker compose up`, a special one-shot container called `opensearch-bootstrap` runs after OpenSearch and Dashboards are healthy. It:

1. **Creates index templates** — tells OpenSearch the field types before any data arrives
2. **Creates index patterns** — registers `otel-logs-*` as a known pattern in Dashboards
3. **Imports dashboards** — uploads the pre-built visualizations and dashboards from `dashboards.ndjson`

This is why the dashboards appear automatically on first start — the bootstrap script handles everything via the OpenSearch and Dashboards REST APIs.

---

## Tracing the Journey of One Log Line

Let's follow a single `log.info()` call from Java code to the dashboard:

```java
// OrderService.java
log.info("Order created orderId={} customerId={}", orderId, customerId);
```

**Step 1 — Logback receives it**  
Logback calls both appenders: CONSOLE and OpenTelemetryAppender.

**Step 2 — OTel Logback Appender converts it**  
Creates an OTLP LogRecord:
```
severity: INFO (9)
body: "Order created orderId=ORD-001 customerId=CUST-004"
resource.service.name: "order-service"
timestamp: 2026-03-13T14:40:07.323Z
traceId: e8826bef... (linked from the current active span, if any)
```

**Step 3 — Sent to OTel Collector**  
Over HTTP OTLP to `http://otel-collector:4318/v1/logs`

**Step 4 — Collector batches it**  
Waits up to 5 seconds, groups it with other log records, then sends the batch to Data Prepper.

**Step 5 — Collector sends to Data Prepper**  
Over gRPC OTLP to `data-prepper:21892`

**Step 6 — Data Prepper flattens and writes**  
Translates from OTLP format → flat JSON document, bulk-writes to:
```
https://opensearch-node:9200/otel-logs-2026.03.13/_bulk
```

**Step 7 — OpenSearch indexes it**  
The document is stored, every word indexed. Now searchable in milliseconds.

**Step 8 — Dashboard queries it**  
When you open a dashboard, Dashboards runs aggregation queries against OpenSearch:
```json
{ "aggs": { "by_level": { "terms": { "field": "severityText.keyword" } } } }
```
Gets back counts per level → renders the pie chart.

**Total time from `log.info()` to visible in dashboard: ~5-10 seconds** (dominated by the 5s batch timeout in the collector).

---

## Why Three Separate Ports on Data Prepper?

```
Port 21891 → trace-pipeline  (handles spans)
Port 21892 → log-pipeline    (handles log records)
Port 21893 → metrics-pipeline (handles metrics)
```

Each pipeline runs independently. This separation means:
- Log pipeline failure doesn't affect trace ingestion
- Each pipeline can be scaled or configured differently
- The OTel Collector can send each signal type to its own pipeline

---

## Why Not Send Logs Directly to OpenSearch?

You could — OpenSearch has an HTTP API and accepts JSON. But you'd lose:

- **Batching:** OTel Collector batches efficiently; raw HTTP would be one doc per request
- **Buffering:** Collector queues data in memory if OpenSearch is temporarily slow
- **Signal separation:** One endpoint for all signals, automatically routed
- **Enrichment:** Collector adds metadata (like `deployment.environment`) to all signals uniformly
- **Vendor independence:** By emitting OTLP from your app, you can switch from OpenSearch to another backend (Grafana, Jaeger, Datadog) just by changing the Collector config — no code changes

---

## What Each File in This Project Does

```
otel-demo/
├── docker-compose.yml                  # Wires all 8 containers + networks
│
├── otel-collector/
│   └── otel-collector-config.yaml      # Receivers, processors, exporters, pipelines
│
├── data-prepper/
│   └── pipelines.yaml                  # 3 pipelines: logs, traces, metrics → OpenSearch
│
├── opensearch/
│   ├── bootstrap.sh                    # Runs once: creates templates, imports dashboards
│   └── dashboards.ndjson               # Exported saved objects (index patterns + dashboards)
│
└── order-service/  (and inventory-service, payment-service)
    ├── pom.xml                         # OTel SDK + logback appender dependencies
    ├── src/main/resources/
    │   ├── logback-spring.xml          # Routes logs to OTel Appender
    │   └── application.properties      # OTEL_* env vars for the Java agent
    └── src/main/java/
        └── ...Service.java             # Business logic with log.info()/log.error()
```

---

## Quick Reference: What to Look At

| Goal | Where to go |
|------|------------|
| View all recent logs | Discover → `otel-logs-*` → Last 15 min |
| See only errors | Search bar: `severityText: ERROR` |
| See one service's logs | Search bar: `serviceName: "order-service"` |
| Chart of error counts | Dashboards → Application Health Dashboard |
| Chart of log levels over time | Dashboards → Application Logs Dashboard |
| Raw JVM metrics | Discover → `otel-metrics-*` |
| Check data is flowing | `docker logs otel-collector --tail 20` |
| Check pipeline health | `docker logs data-prepper --tail 20` |
| Count docs in OpenSearch | `curl -sk -u admin:'Str0ngP@ss!' 'https://localhost:9200/_cat/indices?v'` |
