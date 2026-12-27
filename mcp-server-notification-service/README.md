# <span style="color:hsl(292,80%,58%)">Notification Service — `mcp-server-notification-service`</span>

An MCP server that sends and lists notifications across channels (INTERNAL, EMAIL, SLACK), backed by PostgreSQL
(Flyway-migrated). Runs on **`:8083`**, MCP protocol **STATELESS**.

---

<a id="mcp-tools"></a>
## <span style="color:hsl(70,80%,50%)"><a name="h-00-mcp-tools"><img src="images/icons/heading/README/00-mcp-tools.svg" height="36" align="middle" alt="MCP Tools"></a></span>

Defined in `NotificationTools` as `@McpTool`-annotated methods, auto-registered by Spring AI's MCP annotation scanner
(`McpServerAnnotationScannerAutoConfiguration`) — there is no `McpToolConfig` bean and no
`MethodToolCallbackProvider`:

<img src="images/tables/README/mcp-tools.webp" width="700" alt="Table: MCP Tools (getNotifications, sendNotification)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: MCP Tools -->
| Tool name          | Type  | Description                                                                               |
|--------------------|-------|-------------------------------------------------------------------------------------------|
| `getNotifications` | READ  | Get all notifications                                                                     |
| `sendNotification` | WRITE | Send a notification — `channel` (`INTERNAL`/`EMAIL`/`SLACK`), `recipient` team, `message` |

</details>

---

<a id="best-practices-applied"></a>
## <span style="color:hsl(207,80%,58%)"><a name="h-00-best-practices-applied"><img src="images/icons/heading/README/00-best-practices-applied.svg" height="36" align="middle" alt="Best Practices Applied"></a></span>

<img src="images/tables/README/best-practices-applied.webp" width="671" alt="Table: Best Practices Applied (Centralised error handling, Meaningful 404s, Input validation, Bearer token auth, Acting-user propagation, Write-operation gating, Rate limiting, Audit logging, Output truncation, …)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Best Practices Applied -->
| Practice                          | Status | Notes                                                                                                                                                                                                                                                                                                           |                                                     |
|-----------------------------------|--------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|-----------------------------------------------------|
| Centralised error handling        | ✅      | `GlobalExceptionHandler` (`@RestControllerAdvice`) — uniform `{status, error, message, details, timestamp}` body                                                                                                                                                                                                |                                                     |
| Meaningful 404s                   | ✅      | `ResourceNotFoundException` → HTTP 404 for unknown notification ids                                                                                                                                                                                                                                             |                                                     |
| Input validation                  | ✅      | `@ToolParam` typed enum (`NotificationChannel`) + blank/null guards → `IllegalArgumentException` → HTTP 400                                                                                                                                                                                                     |                                                     |
| Bearer token auth                 | ✅      | `McpAuthFilter` validates `Authorization: Bearer <mcp.security.token>`; logs `WARN` and runs in insecure dev mode if unset                                                                                                                                                                                      |                                                     |
| Acting-user propagation           | ✅      | `X-Acting-User` header → `ActingUserContext` thread-local, defaults to `mcp.security.default-user`                                                                                                                                                                                                              |                                                     |
| Write-operation gating            | ✅      | `enforceWriteGate` rejects `sendNotification` from the default user when `mcp.security.require-user-for-writes=true`                                                                                                                                                                                            |                                                     |
| Rate limiting                     | ✅      | In-memory per-user fixed-window limiter (`RateLimiter`, default 120 req/min) → HTTP 429                                                                                                                                                                                                                         |                                                     |
| Audit logging                     | ✅      | Every tool call logs `TOOL <name>                                                                                                                                                                                                                                                                               | user=… channel=… recipient=… outcome=… latencyMs=…` |
| Output truncation                 | ✅      | `OutputSizeCapUtil.cap` truncates tool responses                                                                                                                                                                                                                                                                |                                                     |
| Database migrations               | ✅      | Flyway with a dedicated history table (`flyway_schema_history_notification`) so multiple services can share one DB safely                                                                                                                                                                                       |                                                     |
| Externalised config               | ✅      | `SecurityProperties` (`@ConfigurationProperties`) — DB creds, tokens, limits all env-overridable                                                                                                                                                                                                                |                                                     |
| Structured logging                | ✅      | SLF4J/Lombok `@Slf4j`, application-tagged via `spring.application.name`                                                                                                                                                                                                                                         |                                                     |
| Distributed tracing               | ✅      | Micrometer Tracing → OTLP (`OTEL_EXPORTER_OTLP_ENDPOINT`) → Grafana Tempo                                                                                                                                                                                                                                       |                                                     |
| Prometheus metrics                | ✅      | `micrometer-registry-prometheus`, scraped at `/actuator/prometheus`                                                                                                                                                                                                                                             |                                                     |
| Health/auth allow-list            | ✅      | `/actuator/health` and `/actuator/info` are exempt from auth + rate limiting                                                                                                                                                                                                                                    |                                                     |
| Non-root container                | ✅      | Multi-stage Dockerfile runs as a dedicated system user on a `jre`-only runtime image                                                                                                                                                                                                                            |                                                     |
| Auth wiring in `application.yaml` | ⚠️     | `SecurityProperties` documents `mcp.security.*`, but **no `mcp:` block is present in `application.yaml`** — the filter still binds via `@ConfigurationProperties` defaults, so set `MCP_AUTH_TOKEN` to enable auth (see root [README](../README.md#notification-service--mcp-server-notification-service-8083)) |                                                     |
| Liveness/readiness probes         | ❌      | `management.endpoint.health.probes.enabled` not set (unlike HR/Gmail/GitHub/Deployment)                                                                                                                                                                                                                         |                                                     |
| Circuit breaker / resilience      | ❌      | No Resilience4j — DB failures surface directly as tool errors                                                                                                                                                                                                                                                   |                                                     |

</details>

---

<a id="design-patterns-gof"></a>
## <span style="color:hsl(345,80%,58%)"><a name="h-00-design-patterns-gof"><img src="images/icons/heading/README/00-design-patterns-gof.svg" height="36" align="middle" alt="Design Patterns (GoF)"></a></span>

<img src="images/tables/README/design-patterns-gof.webp" width="860" alt="Table: Design Patterns (GoF) (Strategy, Factory (registry), Singleton, Facade, Factory Method, Builder, Proxy, Template Method, Chain of Responsibility, Command)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Design Patterns (GoF) -->
| Pattern                     | Where                                                                                                      | Role                                                                                                        |
|-----------------------------|------------------------------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------------------|
| **Strategy**                | `ChannelDeliveryStrategy` + `InternalDeliveryStrategy` / `EmailDeliveryStrategy` / `SlackDeliveryStrategy` | One delivery algorithm per channel; `NotificationService` is closed to modification when channels are added |
| **Factory (registry)**      | `DeliveryStrategyRegistry`                                                                                 | Spring injects every strategy bean; registry indexes by channel and fails fast at startup if one is missing |
| **Singleton**               | All Spring beans                                                                                           | One shared, stateless instance per container                                                                |
| **Facade**                  | `NotificationService`                                                                                      | Persists the notification, then dispatches via the right strategy                                           |
| **Factory Method**          | `McpServerAnnotationScannerAutoConfiguration` builds each `@McpTool` method into a `SyncToolSpecification` | Framework builds the MCP tool registrations — no `McpToolConfig` bean needed                                |
| **Builder**                 | Lombok `@Builder` on `Notification`                                                                        | Readable construction of multi-field entities                                                               |
| **Proxy**                   | Spring Data JPA repositories                                                                               | Dynamic proxies add persistence behaviour                                                                   |
| **Template Method**         | `McpAuthFilter extends OncePerRequestFilter`                                                               | Framework skeleton calls `doFilterInternal` hooks                                                           |
| **Chain of Responsibility** | Servlet `FilterChain`                                                                                      | Auth → rate-limit → tools, each link handles or passes on                                                   |
| **Command**                 | `@McpTool` methods (`getNotifications`, `sendNotification`) reified as MCP tool callbacks                  | Tool invocations dispatched by name+arguments through the MCP runtime                                       |

</details>

<a id="configuration"></a>
## <span style="color:hsl(122,80%,58%)"><a name="h-00-configuration"><img src="images/icons/heading/README/00-configuration.svg" height="36" align="middle" alt="Configuration"></a></span>

<img src="images/tables/README/configuration.webp" width="860" alt="Table: Configuration (SERVER_PORT, POSTGRES_HOST, POSTGRES_PORT, POSTGRES_DB, POSTGRES_USER, POSTGRES_PASSWORD, MCP_AUTH_TOKEN (mcp.security.token), mcp.security.default-user, mcp.security.require-user-for-writes, mcp.security.rate-limit-per-minute, …)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Configuration -->
| Property / Env Var                      | Default                                      | Description                                                 |
|-----------------------------------------|----------------------------------------------|-------------------------------------------------------------|
| `SERVER_PORT`                           | `8083`                                       | HTTP port                                                   |
| `POSTGRES_HOST`                         | `localhost`                                  | PostgreSQL host                                             |
| `POSTGRES_PORT`                         | `5432`                                       | PostgreSQL port                                             |
| `POSTGRES_DB`                           | `postgres`                                   | Database name                                               |
| `POSTGRES_USER`                         | `admin`                                      | DB username                                                 |
| `POSTGRES_PASSWORD`                     | `admin`                                      | DB password                                                 |
| `MCP_AUTH_TOKEN` (`mcp.security.token`) | *(empty → insecure dev mode)*                | Shared bearer token required from MCP clients               |
| `mcp.security.default-user`             | `system`                                     | Fallback acting user when `X-Acting-User` is absent         |
| `mcp.security.require-user-for-writes`  | `false`                                      | Reject `sendNotification` from the default user when `true` |
| `mcp.security.rate-limit-per-minute`    | `120`                                        | Per-user fixed-window request cap                           |
| `OTEL_EXPORTER_OTLP_ENDPOINT`           | `http://localhost:4318`                      | OTLP traces endpoint (Tempo)                                |
| `TRACING_SAMPLING`                      | `1.0`                                        | Trace sampling probability                                  |

</details>

---

<a id="running-in-isolation"></a>
## <span style="color:hsl(260,80%,58%)"><a name="h-00-running-in-isolation"><img src="images/icons/heading/README/00-running-in-isolation.svg" height="36" align="middle" alt="Running in Isolation"></a></span>

```bash
cd mcp-server-notification-service
docker compose up -d postgres   # PostgreSQL only (resolves the root compose file) — no other MCP-server dependency
export MCP_AUTH_TOKEN=$(uuidgen)
./mvnw spring-boot:run       # :8083
```

---

<a id="curl-commands"></a>
## <span style="color:hsl(37,80%,58%)"><a name="h-00-curl-commands"><img src="images/icons/heading/README/00-curl-commands.svg" height="36" align="middle" alt="curl Commands"></a></span>

> MCP requests are JSON-RPC 2.0 over the streamable-HTTP endpoint `/mcp`. Replace `$TOKEN` with your
> `MCP_AUTH_TOKEN`.

### <span style="color:hsl(175,80%,58%)">List available tools</span>

```bash
curl -s http://localhost:8083/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list"}'
```

### <span style="color:hsl(312,80%,58%)">List notifications</span>

```bash
curl -s http://localhost:8083/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"getNotifications","arguments":{}}}'
```

### <span style="color:hsl(90,80%,58%)">Send a notification (write — pass `X-Acting-User` if `require-user-for-writes` is enabled)</span>

```bash
curl -s http://localhost:8083/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -H 'X-Acting-User: jane.doe' \
  -d '{
        "jsonrpc":"2.0","id":3,"method":"tools/call",
        "params":{"name":"sendNotification","arguments":{
          "channel":"SLACK","recipient":"dev-team",
          "message":"Deployment 4 has been cancelled — see #incidents for details"
        }}
      }'
```

### <span style="color:hsl(227,80%,58%)">Actuator</span>

```bash
curl -s http://localhost:8083/actuator/health | jq
curl -s http://localhost:8083/actuator/prometheus | head -40
```
