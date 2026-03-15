#!/bin/bash
# =============================================================================
# OpenSearch Bootstrap Script
# Runs once on startup to:
#   1. Create index templates for logs and metrics
#   2. Create index patterns
#   3. Import pre-built dashboards
# =============================================================================

set -e

OPENSEARCH_URL="https://opensearch-node:9200"
DASHBOARDS_URL="http://opensearch-dashboards:5601"
CREDENTIALS="admin:Str0ngP@ss!"

echo "Waiting for OpenSearch to be ready..."
until curl -sk -o /dev/null -w "%{http_code}" -u "$CREDENTIALS" "$OPENSEARCH_URL/_cluster/health" | grep -qE "^20"; do
  echo "  ...not ready yet, retrying in 5s"
  sleep 5
done
echo "OpenSearch is ready."

echo ""
echo "=== Creating OTel Logs Index Template ==="
curl -sk -X PUT "$OPENSEARCH_URL/_index_template/otel-logs" \
  -u "$CREDENTIALS" \
  -H "Content-Type: application/json" \
  -d '{
    "index_patterns": ["otel-logs-*"],
    "template": {
      "settings": {
        "number_of_shards": 1,
        "number_of_replicas": 0
      },
      "mappings": {
        "properties": {
          "time": { "type": "date" },
          "observedTime": { "type": "date" },
          "severityText": { "type": "keyword" },
          "severityNumber": { "type": "integer" },
          "body": { "type": "text", "fields": { "keyword": { "type": "keyword", "ignore_above": 2048 } } },
          "serviceName": { "type": "keyword" },
          "traceId": { "type": "keyword" },
          "spanId": { "type": "keyword" },
          "attributes.thread.name": { "type": "keyword" },
          "attributes.code.namespace": { "type": "keyword" },
          "attributes.code.function": { "type": "keyword" },
          "resource.attributes.service.name": { "type": "keyword" },
          "resource.attributes.deployment.environment": { "type": "keyword" }
        }
      }
    }
  }' && echo " [OK]"

echo ""
echo "=== Creating OTel Metrics Index Template ==="
curl -sk -X PUT "$OPENSEARCH_URL/_index_template/otel-metrics" \
  -u "$CREDENTIALS" \
  -H "Content-Type: application/json" \
  -d '{
    "index_patterns": ["otel-metrics-*"],
    "template": {
      "settings": {
        "number_of_shards": 1,
        "number_of_replicas": 0
      },
      "mappings": {
        "properties": {
          "startTime": { "type": "date" },
          "time": { "type": "date" },
          "name": { "type": "keyword" },
          "kind": { "type": "keyword" },
          "serviceName": { "type": "keyword" }
        }
      }
    }
  }' && echo " [OK]"

echo ""
echo "Waiting for OpenSearch Dashboards to be ready..."
until curl -sk -o /dev/null -w "%{http_code}" -u "$CREDENTIALS" "$DASHBOARDS_URL/api/status" | grep -qE "^20"; do
  echo "  ...Dashboards not ready yet, retrying in 5s"
  sleep 5
done
echo "OpenSearch Dashboards is ready."

echo ""
echo "=== Creating Index Patterns ==="

# Create otel-v1-apm-span-* index pattern for trace exploration in Discover
# (otel-logs-* and otel-metrics-* are created by the dashboard import below)
curl -sk -X POST "$DASHBOARDS_URL/api/saved_objects/index-pattern/otel-traces-index-pattern" \
  -u "$CREDENTIALS" \
  -H "Content-Type: application/json" \
  -H "osd-xsrf: true" \
  -d '{
    "attributes": {
      "title": "otel-v1-apm-span-*",
      "timeFieldName": "startTime"
    }
  }' && echo " [OK: otel-v1-apm-span-*]" || echo " [already exists or error - continuing]"

echo ""
echo "=== Importing Dashboards ==="
curl -sk -X POST "$DASHBOARDS_URL/api/saved_objects/_import?overwrite=true" \
  -u "$CREDENTIALS" \
  -H "osd-xsrf: true" \
  -F "file=@/usr/share/scripts/dashboards.ndjson" \
  && echo " [OK: dashboards imported]" || echo " [Dashboard import error - check manually]"

echo ""
echo "=== Bootstrap Complete ==="
echo "OpenSearch Dashboards: http://localhost:5601"
echo "Credentials: admin / Str0ngP@ss!"
