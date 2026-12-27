# <span style="color:hsl(359,80%,58%)">Observability Setup — Metrics & Distributed Tracing</span>

Every service is instrumented for **metrics** (Micrometer → Prometheus) and **distributed tracing** (Micrometer
Tracing → OTLP → Grafana Tempo). The `docker-compose.yml` at the repo root provides the full
observability backend, and `docker-compose.postgres.yml` the PostgreSQL that all my projects share.

<a id="stack"></a>
## <span style="color:hsl(137,80%,58%)"><a name="h-00-stack"><img src="images/icons/heading/OBSERVABILITY/00-stack.svg" height="36" align="middle" alt="Stack"></a></span>

<img src="images/tables/OBSERVABILITY/stack.webp" width="700" alt="Table: Stack (PostgreSQL, Prometheus, Tempo, Grafana)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Stack -->
| Component  | Purpose                                    | URL                                 |
|------------|--------------------------------------------|-------------------------------------|
| PostgreSQL | App databases (auto-created on first run)  | `localhost:5432`                    |
| Prometheus | Scrapes `/actuator/prometheus` per service | http://localhost:9090               |
| Tempo      | Receives OTLP traces (HTTP `:4318`)        | http://localhost:3200               |
| Grafana    | Dashboards + Tempo/Prometheus datasources  | http://localhost:3000 (admin/admin) |

</details>

<a id="quick-start"></a>
## <span style="color:hsl(274,80%,58%)"><a name="h-00-quick-start"><img src="images/icons/heading/OBSERVABILITY/00-quick-start.svg" height="36" align="middle" alt="Quick start"></a></span>

```bash
# 1. Start Postgres + observability backend
docker compose -f docker-compose.postgres.yml up -d --wait
docker compose up -d

# 2. Run each service (separate terminals)
cd ticket-service     && ./mvnw spring-boot:run   # :8081
cd deployment-service && ./mvnw spring-boot:run   # :8082
cd notification-service && ./mvnw spring-boot:run # :8083
cd hr-service         && ./mvnw spring-boot:run   # :8084
cd ai-assistant-mcp            && OPENAI_API_KEY=sk-... ./mvnw spring-boot:run  # :8080
```

<a id="how-tracing-is-wired"></a>
## <span style="color:hsl(52,80%,50%)"><a name="h-00-how-tracing-is-wired"><img src="images/icons/heading/OBSERVABILITY/00-how-tracing-is-wired.svg" height="36" align="middle" alt="How tracing is wired"></a></span>

Each service's `application.yaml`:

```yaml
management:
  tracing:
    sampling:
      probability: ${TRACING_SAMPLING:1.0}        # sample 100% in dev
  otlp:
    tracing:
      endpoint: ${OTEL_EXPORTER_OTLP_ENDPOINT:http://localhost:4318}/v1/traces
```

Spans are exported over OTLP/HTTP to Tempo (`:4318`). A request that flows from
`ai-assistant-mcp` into an MCP server propagates the same trace ID, so you can
follow a single chat turn across services in Grafana → Explore → **Tempo**.

Metrics are exposed at `/actuator/prometheus` and scraped per
`observability/prometheus.yml`. View them in Grafana → Explore → **Prometheus**,
or browse targets at http://localhost:9090/targets.

<a id="endpoints-exposed-per-service"></a>
## <span style="color:hsl(189,80%,58%)"><a name="h-00-endpoints-exposed-per-service"><img src="images/icons/heading/OBSERVABILITY/00-endpoints-exposed-per-service.svg" height="36" align="middle" alt="Endpoints exposed per service"></a></span>

`health`, `info`, `metrics`, `prometheus`, `loggers`, `env` — e.g.
`GET http://localhost:8082/actuator/health`.

<a id="overriding-for-a-real-collector"></a>
## <span style="color:hsl(327,80%,58%)"><a name="h-00-overriding-for-a-real-collector"><img src="images/icons/heading/OBSERVABILITY/00-overriding-for-a-real-collector.svg" height="36" align="middle" alt="Overriding for a real collector"></a></span>

Point every service at a shared collector without editing YAML:

```bash
export OTEL_EXPORTER_OTLP_ENDPOINT=http://otel-collector:4318
export TRACING_SAMPLING=0.1     # sample 10% in production
```
