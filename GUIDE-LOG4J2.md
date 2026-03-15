# The Idiot's Guide to Log4j2 + OTel

> **Who this is for:** You know Java, you've used `log.info()` and `log.error()`. You've read [GUIDE.md](GUIDE.md) which explained the full pipeline. This guide zooms into one specific change: why we swapped **Logback** for **Log4j2**, what that means, and exactly what every line of the new config does.

---

## First — What Is Logback and Why Does Spring Boot Use It by Default?

When you add `spring-boot-starter-web` to your `pom.xml`, you get **Logback** automatically as a transitive dependency:

```
spring-boot-starter-web
  └── spring-boot-starter
        └── spring-boot-starter-logging   ← pulls in Logback
              ├── logback-classic
              ├── logback-core
              └── slf4j-api
```

Logback has been the Spring Boot default since 2014. It's mature and fast. But Log4j2 is its successor with a richer feature set — and that's what this project now uses.

---

## What Is Log4j2?

**Log4j2** is the second major version of Apache Log4j, rewritten from scratch. Despite the name similarity to the original Log4j (which had the notorious Log4Shell vulnerability in 2021), **Log4j2 is a completely different codebase** and was not affected by that vulnerability.

Key advantages over Logback:
- **Async logging by default** — Log4j2 can log asynchronously to a ring buffer (LMAX Disruptor), which is dramatically faster under load
- **Plugin system** — you can add new appenders, layouts, and filters just by putting a JAR on the classpath (no XML class attribute needed)
- **Richer filter system** — filter by any combination of level, marker, thread, regex, etc.
- **Garbage-free** — sophisticated message objects avoid String allocation in hot paths

---

## What We Changed — The Four Files

### 1. `pom.xml` — Swap the JARs

**Before (Logback):**
```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-web</artifactId>
</dependency>

<dependency>
    <groupId>io.opentelemetry.instrumentation</groupId>
    <artifactId>opentelemetry-logback-appender-1.0</artifactId>
    <version>2.3.0-alpha</version>
    <scope>runtime</scope>
</dependency>
```

**After (Log4j2):**
```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-web</artifactId>
    <exclusions>
        <exclusion>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-logging</artifactId>  <!-- remove Logback -->
        </exclusion>
    </exclusions>
</dependency>

<!-- Log4j2 replaces Logback -->
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-log4j2</artifactId>
</dependency>

<!-- OTel Log4j2 appender replaces OTel Logback appender -->
<dependency>
    <groupId>io.opentelemetry.instrumentation</groupId>
    <artifactId>opentelemetry-log4j-appender-2.17</artifactId>
    <version>2.3.0-alpha</version>
    <scope>runtime</scope>
</dependency>
```

**Why the exclusion?**
Maven's dependency resolution includes `spring-boot-starter-logging` transitively. Without explicitly excluding it, both Logback and Log4j2 end up on the classpath, and they fight for the SLF4J binding. You'd see startup errors like `Multiple SLF4J bindings`.

**What `spring-boot-starter-log4j2` pulls in:**
```
spring-boot-starter-log4j2
  ├── log4j-core           ← the engine
  ├── log4j-api            ← the API classes
  ├── log4j-slf4j2-impl    ← bridges SLF4J calls → Log4j2
  └── log4j-jul            ← bridges java.util.logging → Log4j2
```

The SLF4J bridge is the key piece. Your Java code calls `LoggerFactory.getLogger()` — that's SLF4J API. The bridge translates those calls into Log4j2 calls at runtime.

**What `scope: runtime` means on the OTel appender:**
It means the JAR is on the classpath at runtime (when the app runs) but not at compile time. Your Java code never imports any OTel appender class directly; it's only needed when Log4j2 starts up and looks for appender plugins.

---

### 2. `log4j2-spring.xml` — The New Config File

**File name matters.** Spring Boot looks for these files in order:

| File name | Behaviour |
|---|---|
| `log4j2.xml` | Plain Log4j2 config, loaded before Spring context |
| `log4j2-spring.xml` | Loaded by Spring Boot, **allows `<SpringProfile>` tags** |

Always use `log4j2-spring.xml` in Spring Boot — it lets you define environment-specific logging (e.g., verbose in `dev`, structured JSON in `prod`).

**The full config explained line by line:**

```xml
<?xml version="1.0" encoding="UTF-8"?>
<Configuration status="WARN"
               packages="io.opentelemetry.instrumentation.log4j.appender.v2_17">
```

- `status="WARN"` — Log4j2's own internal log level (for debugging Log4j2 itself). `WARN` means Log4j2 only prints its own warnings/errors, not its internal DEBUG output.
- `packages="..."` — tells Log4j2 where to scan for plugin classes. Log4j2 uses an annotation-based plugin system (`@Plugin`). By naming this package, Log4j2 finds the `OpenTelemetryAppender` class and registers it so you can use `<OpenTelemetry>` in the XML below.

---

```xml
    <Appenders>
        <Console name="Console" target="SYSTEM_OUT">
            <PatternLayout pattern="%d{yyyy-MM-dd HH:mm:ss.SSS} [%t] %-5level %logger{36} - %msg%n"/>
        </Console>
```

**Appenders** are the destinations for log events. `Console` sends to `stdout` (what you see in `docker compose logs`).

**PatternLayout** controls the format. Breaking it down:

| Token | Meaning | Example output |
|---|---|---|
| `%d{yyyy-MM-dd HH:mm:ss.SSS}` | Timestamp | `2026-03-13 14:40:07.323` |
| `[%t]` | Thread name | `[scheduling-1]` |
| `%-5level` | Log level, left-padded to 5 chars | `INFO `, `ERROR`, `WARN ` |
| `%logger{36}` | Logger name truncated to 36 chars | `c.o.orderservice.service.OrderService` |
| `%msg` | The log message | `Order created orderId=ORD-001` |
| `%n` | Newline | |

---

```xml
        <OpenTelemetry name="OpenTelemetryAppender"
                       captureExperimentalAttributes="true"
                       captureMarkerAttribute="true"
                       captureMapMessageAttributes="true"
                       captureContextDataAttributes="*"/>
```

This is the OTel appender — it converts every Log4j2 `LogEvent` into an OTLP `LogRecord` and sends it to the OTel Collector.

**How it connects:** The appender reads `OTEL_EXPORTER_OTLP_ENDPOINT` from the environment (set in `docker-compose.yml`) at startup. No URL is hardcoded in the config file.

**Attribute options explained:**

| Attribute | What it captures | Example in OpenSearch |
|---|---|---|
| `captureExperimentalAttributes` | Thread name, thread ID | `log.attributes.thread@name: scheduling-1` |
| `captureMarkerAttribute` | Log4j2 Marker name (if used) | `log.attributes.log4j@marker: PERFORMANCE` |
| `captureMapMessageAttributes` | Key-value pairs from `MapMessage` | `log.attributes.orderId: ORD-001` |
| `captureContextDataAttributes="*"` | Everything in `ThreadContext` (Log4j2's MDC) | All key-value pairs put via `ThreadContext.put()` |

> **What's `captureCodeAttributes`?** The Logback appender has this option to capture the Java class name and method. Log4j2 captures location info (class, method, file, line) **automatically** through its `LocationAware` interface — no config attribute needed.

---

```xml
    <Loggers>
        <Logger name="com.oteldemo" level="DEBUG" additivity="false">
            <AppenderRef ref="Console"/>
            <AppenderRef ref="OpenTelemetryAppender"/>
        </Logger>

        <Root level="INFO">
            <AppenderRef ref="Console"/>
            <AppenderRef ref="OpenTelemetryAppender"/>
        </Root>
    </Loggers>
```

**Loggers** define which packages log at which level.

- **`<Logger name="com.oteldemo">`** — any class inside `com.oteldemo.*` logs at `DEBUG` and above
- **`<Root level="INFO">`** — everything else (Spring framework, Netty, etc.) logs at `INFO` and above
- **`additivity="false"`** — prevents double-logging. Without this, a `com.oteldemo` log event would bubble up to the Root logger AND the `com.oteldemo` logger, printing twice

**The `AppenderRef` wires** each logger to both appenders: every log event goes to Console AND OpenTelemetryAppender simultaneously.

---

### 3. `application.yml` — Point to the Config File

```yaml
# REMOVED — only works with Logback:
logging:
  pattern:
    console: "%d{yyyy-MM-dd HH:mm:ss.SSS} ..."

# REMOVED — redundant since levels are defined in log4j2-spring.xml:
# logging:
#   level:
#     root: INFO
#     com.oteldemo: DEBUG

# REPLACED WITH — explicit config file reference:
logging:
  config: classpath:log4j2-spring.xml
```

**Why `logging.config` instead of `logging.level`?**

Spring Boot offers two ways to configure Log4j2:

| Approach | How it works | When to use |
|---|---|---|
| `logging.level.*` in yml | Spring Boot translates the yml values into Log4j2 level calls at runtime | You want to override levels per-environment without changing the XML |
| `logging.config: classpath:log4j2-spring.xml` | Spring Boot hands off entirely to Log4j2 to load the XML file | Levels are defined once in the XML; yml is not involved |

Both approaches work, but `logging.config` is cleaner when all your level config already lives in `log4j2-spring.xml`. It makes the ownership explicit: Log4j2 owns everything, Spring Boot just points at the file.

> **Note:** Spring Boot already auto-detects `log4j2-spring.xml` from the classpath without `logging.config`. The line is therefore optional — it's good documentation rather than strictly necessary.

`logging.pattern.console` was removed because it is a Spring Boot shorthand that only works with Logback. With Log4j2, the format is defined via `PatternLayout` inside `log4j2-spring.xml`.

---

### 4. Java Source Code — Zero Changes

Your Java files still use:

```java
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

private static final Logger log = LoggerFactory.getLogger(OrderService.class);

log.info("Order created orderId={}", orderId);
log.error("Payment declined orderId={}", orderId);
```

This is **SLF4J API** — a facade (interface) that sits above the actual logging framework. Swapping Logback for Log4j2 only changes the *implementation behind* the facade. Your code never needs to know.

```
Your Code  →  SLF4J API  →  log4j-slf4j2-impl (bridge)  →  Log4j2 Engine  →  Appenders
```

This is the whole point of SLF4J: framework independence.

---

## Log4j2 Plugin System — Why the `packages` Attribute Is Needed

Log4j2 discovers appenders, layouts, and filters through a **plugin registry**. When Log4j2 starts, it:

1. Reads its own bundled plugin manifest (from `META-INF/` inside the `log4j-core` JAR)
2. Scans any additional packages you specify via the `packages` attribute

The OTel appender JAR (`opentelemetry-log4j-appender-2.17`) contains:

```java
@Plugin(name = "OpenTelemetry", category = Node.CATEGORY, elementType = Appender.ELEMENT_TYPE)
public class OpenTelemetryAppender extends AbstractAppender {
    ...
}
```

The `@Plugin(name = "OpenTelemetry")` annotation is what lets you write `<OpenTelemetry .../>` in your XML. Log4j2 maps the XML element name to the class through this annotation.

**Why isn't it auto-discovered?**
Newer versions of `log4j-core` expect plugin manifests to be pre-generated at build time (via the Log4j2 Maven plugin). The OTel appender JAR doesn't include this pre-generated manifest, so Log4j2 falls back to scanning the package at runtime — which works, but triggers a deprecation warning:

```
WARN StatusConsoleListener The use of package scanning to locate plugins is deprecated
```

This warning is harmless. It will go away in a future release of the OTel appender when it generates the plugin manifest at build time.

---

## Log4j2's ThreadContext vs Logback's MDC

In Logback you have **MDC** (Mapped Diagnostic Context):
```java
MDC.put("orderId", orderId);
log.info("Processing...");
MDC.remove("orderId");
```

In Log4j2 the equivalent is **ThreadContext**:
```java
ThreadContext.put("orderId", orderId);
log.info("Processing...");
ThreadContext.clearAll();
```

With `captureContextDataAttributes="*"` in the OTel appender, **everything in ThreadContext is automatically attached** to every OTLP LogRecord as attributes, making them searchable and filterable in OpenSearch.

---

## How a `log.info()` Flows Now (Log4j2 Edition)

```java
log.info("Simulated order confirmed orderId={}", orderId);
```

1. SLF4J API receives the call
2. `log4j-slf4j2-impl` forwards it to Log4j2 engine
3. Log4j2 checks: does `com.oteldemo.orderservice.service.OrderService` match any logger?
   - Yes → `<Logger name="com.oteldemo">` at level DEBUG
   - INFO >= DEBUG → **log event is accepted**
4. Log4j2 routes the event to both `AppenderRef`s in parallel:

   **→ Console appender:**
   - PatternLayout formats it: `2026-03-13 22:15:30.253 [scheduling-1] INFO  c.o.o.s.OrderService - Simulated order confirmed orderId=ORD-001`
   - Writes to `stdout`

   **→ OpenTelemetryAppender:**
   - Reads `ThreadContext` (any values put there)
   - Reads the log event: message, level, logger name, thread
   - Reads active OTel span context (traceId, spanId) from the OTel SDK in memory
   - Creates an OTLP `LogRecord`
   - Sends it via the OTel SDK's export pipeline → batched → gRPC → OTel Collector

5. OTel Collector batches, enriches, forwards to Data Prepper
6. Data Prepper writes to OpenSearch index `otel-logs-YYYY.MM.DD` (one index per calendar day)
7. Document is searchable in OpenSearch Dashboards via the `otel-logs-*` wildcard index pattern

---

## OpenSearch Field Types — What to Expect

The index template (created by the bootstrap script) defines the key log fields as follows:

| Field | OpenSearch type | What this means |
|---|---|---|
| `severityText` | `keyword` | Exact-match only; use as-is in KQL: `severityText: ERROR` |
| `serviceName` | `keyword` | Exact-match only; use as-is in KQL: `serviceName: "order-service"` |
| `body` | `text` + `.keyword` sub-field | Full-text searchable; use `body.keyword` for aggregations |
| `time` | `date` | Used as the time field for all histogram and time-range queries |
| `traceId`, `spanId` | `keyword` | Exact-match, for trace correlation |

> **Why does this matter?** OpenSearch aggregations (used by bar charts, pie charts, terms buckets) require a `keyword` field. Since `serviceName` and `severityText` are already `keyword`, you use them **directly** — no `.keyword` suffix needed. If you ever see an aggregation returning no data, check that the field type is `keyword` (not `text`) under **Stack Management → Index Patterns → otel-logs-***.

---

## Summary of Changes

| What | Before (Logback) | After (Log4j2) |
|---|---|---|
| Spring Boot starter | `spring-boot-starter-web` (default) | `spring-boot-starter-web` + exclusion + `spring-boot-starter-log4j2` |
| OTel appender JAR | `opentelemetry-logback-appender-1.0` | `opentelemetry-log4j-appender-2.17` |
| OTel appender class | `io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender` | `io.opentelemetry.instrumentation.log4j.appender.v2_17.OpenTelemetryAppender` |
| Config file | `logback-spring.xml` | `log4j2-spring.xml` |
| Plugin discovery | Logback uses `ServiceLoader` (auto) | Log4j2 uses `@Plugin` + package scan |
| Code attribute capture | `captureCodeAttributes="true"` in XML | Automatic via `LocationAware` |
| MDC equivalent | `MDC.put(key, value)` | `ThreadContext.put(key, value)` |
| Java source code | SLF4J API | SLF4J API (unchanged) |
