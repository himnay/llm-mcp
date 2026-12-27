# <span style="color:hsl(275,80%,58%)">Deployment Service — `mcp-server-deployment-service`</span>

An MCP server that manages deployment scheduling, backed by PostgreSQL (Flyway-migrated). Runs on **`:8082`**,
MCP protocol **STREAMABLE** (shared with `mcp-server-github-service` and `mcp-server-gmail-service`; HR, ticket,
notification, and travel use STATELESS instead). STREAMABLE is required here because `executeDeployment` injects
`McpSyncRequestContext` for progress notifications and elicitation, both of which need a stateful session.

---

<a id="mcp-tools"></a>
## <span style="color:hsl(53,80%,50%)"><a name="h-00-mcp-tools"><img src="images/icons/heading/README/00-mcp-tools.svg" height="36" align="middle" alt="MCP Tools"></a></span>

Six of the seven tools are defined in `DeploymentMcpTools` as `@McpTool`-annotated methods, auto-registered by Spring
AI's MCP annotation scanner (`McpServerAnnotationScannerAutoConfiguration`) — there is no `McpToolConfig` bean and no
`MethodToolCallbackProvider`; the scanner finds `@McpTool` methods on any `@Component` directly. The seventh,
`executeDeployment`, lives in a separate class, `DeploymentInteractiveTools`, because it additionally injects an
`McpSyncRequestContext` parameter (used for elicitation and progress notifications) that the plain CRUD tools don't
need:

<img src="images/tables/README/mcp-tools.webp" width="700" alt="Table: MCP Tools (getDeployments, getDeployment, createDeployment, assignOwner, rescheduleDeployment, cancelDeployment, executeDeployment)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: MCP Tools -->
| Tool name              | Type  | Description                                                                                                                                                                                                                                                                                                                                                         |
|------------------------|-------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `getDeployments`       | READ  | Get all deployments                                                                                                                                                                                                                                                                                                                                                 |
| `getDeployment`        | READ  | Get a deployment by its id                                                                                                                                                                                                                                                                                                                                          |
| `createDeployment`     | WRITE | Schedule a deployment — `serviceName`, `environment` (`DEV`/`QA`/`PROD`), `scheduledTime` (ISO datetime), `owner`                                                                                                                                                                                                                                                   |
| `assignOwner`          | WRITE | Assign a new owner to an existing deployment                                                                                                                                                                                                                                                                                                                        |
| `rescheduleDeployment` | WRITE | Reschedule a deployment to a new ISO datetime (`yyyy-MM-ddTHH:mm:ss`)                                                                                                                                                                                                                                                                                               |
| `cancelDeployment`     | WRITE | Cancel a deployment by id                                                                                                                                                                                                                                                                                                                                           |
| `executeDeployment`    | WRITE | Execute (simulate) a scheduled deployment now. Walks validate → deploy → verify stages, emitting an MCP progress notification (`ctx.progress(...)`) after each one. If the deployment's environment is `PROD`, it first calls `ctx.elicit(...)` to ask the connected client for structured confirmation (`{confirm, reason}`) and aborts if declined or unsupported |

</details>

### <span style="color:hsl(190,80%,58%)">MCP tool call flow for `executeDeployment`</span>

<img src="images/diagrams/readme-01-mcp-tool-call-flow-for-executedeployment.jpg" width="1000" alt="MCP tool call flow for executeDeployment">

On the client, `McpElicitationHandler` answers the `elicitation/create` request by policy (no human is attached
mid-`/chat`-call): DECLINE by default, ACCEPT when `assistant.elicitation.auto-confirm=true`. `McpProgressHandler`
logs each `notifications/progress` event and tracks the last-known percentage per progress token.

---

<a id="best-practices-applied"></a>
## <span style="color:hsl(328,80%,58%)"><a name="h-00-best-practices-applied"><img src="images/icons/heading/README/00-best-practices-applied.svg" height="36" align="middle" alt="Best Practices Applied"></a></span>

<img src="images/tables/README/best-practices-applied.webp" width="671" alt="Table: Best Practices Applied (Centralised error handling, Meaningful 404s, Input validation, Bearer token auth, Acting-user propagation, Write-operation gating, Rate limiting, Audit logging, Output truncation, …)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Best Practices Applied -->
| Practice                     | Status | Notes                                                                                                                                                                              |                                      |
|------------------------------|--------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------|
| Centralised error handling   | ✅      | `GlobalExceptionHandler` (`@RestControllerAdvice`) — uniform `{status, error, message, details, timestamp}` body                                                                   |                                      |
| Meaningful 404s              | ✅      | `ResourceNotFoundException` → HTTP 404 for unknown deployment ids                                                                                                                  |                                      |
| Input validation             | ✅      | Blank/null + enum/datetime-format guards on every tool argument → `IllegalArgumentException` → HTTP 400                                                                            |                                      |
| Bearer token auth            | ✅      | `McpAuthFilter` validates `Authorization: Bearer <mcp.security.token>`; logs `WARN` and runs in insecure dev mode if unset                                                         |                                      |
| Acting-user propagation      | ✅      | `X-Acting-User` header → `ActingUserContext` thread-local, defaults to `mcp.security.default-user`                                                                                 |                                      |
| Write-operation gating       | ✅      | `enforceWriteGate` rejects `createDeployment` / `assignOwner` / `rescheduleDeployment` / `cancelDeployment` from the default user when `mcp.security.require-user-for-writes=true` |                                      |
| Rate limiting                | ✅      | In-memory per-user fixed-window limiter (`RateLimiter`, default 120 req/min) → HTTP 429                                                                                            |                                      |
| Audit logging                | ✅      | Every tool call logs `TOOL <name>                                                                                                                                                  | user=… …args… outcome=… latencyMs=…` |
| Output truncation            | ✅      | `OutputSizeCapUtil.cap` truncates tool responses beyond `mcp.output.max-chars`                                                                                                     |                                      |
| Database migrations          | ✅      | Flyway with a dedicated history table (`flyway_schema_history_deployment`) so multiple services can share one DB safely                                                            |                                      |
| Query timeouts               | ✅      | `jpa.properties.jakarta.persistence.query.timeout: 5000` — bounds slow queries                                                                                                     |                                      |
| Connection pool tuning       | ✅      | HikariCP `connection-timeout: 10000`                                                                                                                                               |                                      |
| Externalised config          | ✅      | `SecurityProperties` (`@ConfigurationProperties`) — DB creds, tokens, limits all env-overridable                                                                                   |                                      |
| Structured logging           | ✅      | SLF4J/Lombok `@Slf4j`, application-tagged via `spring.application.name`                                                                                                            |                                      |
| Distributed tracing          | ✅      | Micrometer Tracing → OTLP (`OTEL_EXPORTER_OTLP_ENDPOINT`) → Grafana Tempo                                                                                                          |                                      |
| Prometheus metrics           | ✅      | `micrometer-registry-prometheus`, scraped at `/actuator/prometheus`                                                                                                                |                                      |
| Liveness/readiness probes    | ✅      | `management.endpoint.health.probes.enabled: true`                                                                                                                                  |                                      |
| Health/auth allow-list       | ✅      | `/actuator/health` and `/actuator/info` are exempt from auth + rate limiting                                                                                                       |                                      |
| Non-root container           | ✅      | Multi-stage Dockerfile runs as a dedicated system user on a `jre`-only runtime image                                                                                               |                                      |
| Circuit breaker / resilience | ❌      | No Resilience4j — DB failures surface directly as tool errors                                                                                                                      |                                      |

</details>

---

<a id="design-patterns-gof"></a>
## <span style="color:hsl(105,80%,58%)"><a name="h-00-design-patterns-gof"><img src="images/icons/heading/README/00-design-patterns-gof.svg" height="36" align="middle" alt="Design Patterns (GoF)"></a></span>

<img src="images/tables/README/design-patterns-gof.webp" width="860" alt="Table: Design Patterns (GoF) (Singleton, Facade, Factory Method, Builder, Proxy, Template Method, Chain of Responsibility, Command)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Design Patterns (GoF) -->
| Pattern                     | Where                                                                                                                                           | Role                                                                  |
|-----------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------|-----------------------------------------------------------------------|
| **Singleton**               | All Spring beans (`DeploymentService`, `McpAuthFilter`, `RateLimiter`)                                                                          | One shared, stateless instance per container                          |
| **Facade**                  | `DeploymentService`                                                                                                                             | Single entry point hiding repository access and scheduling rules      |
| **Factory Method**          | `@Bean` methods in `SecurityConfig`; `McpServerAnnotationScannerAutoConfiguration` builds each `@McpTool` method into a `SyncToolSpecification` | Container/framework builds and wires collaborating objects            |
| **Builder**                 | Lombok `@Builder` on `Deployment`                                                                                                               | Readable construction of entities                                     |
| **Proxy**                   | Spring Data JPA repositories, `@Transactional` AOP                                                                                              | Dynamic proxies add persistence/transaction behaviour                 |
| **Template Method**         | `McpAuthFilter extends OncePerRequestFilter`                                                                                                    | Framework skeleton calls `doFilterInternal` / `shouldNotFilter` hooks |
| **Chain of Responsibility** | Servlet `FilterChain`                                                                                                                           | Auth → rate-limit → tools, each link handles or passes on             |
| **Command**                 | `@McpTool` methods (`createDeployment`, `cancelDeployment`, `executeDeployment`, …) reified as MCP tool callbacks                               | Tool invocations dispatched by name+arguments through the MCP runtime |

</details>

<a id="configuration"></a>
## <span style="color:hsl(243,80%,58%)"><a name="h-00-configuration"><img src="images/icons/heading/README/00-configuration.svg" height="36" align="middle" alt="Configuration"></a></span>

<img src="images/tables/README/configuration.webp" width="860" alt="Table: Configuration (SERVER_PORT, POSTGRES_HOST, POSTGRES_PORT, POSTGRES_DB, POSTGRES_USER, POSTGRES_PASSWORD, MCP_AUTH_TOKEN (mcp.security.token), mcp.security.default-user, mcp.security.require-user-for-writes, mcp.security.rate-limit-per-minute, …)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Configuration -->
| Property / Env Var                      | Default                                      | Description                                          |
|-----------------------------------------|----------------------------------------------|------------------------------------------------------|
| `SERVER_PORT`                           | `8082`                                       | HTTP port                                            |
| `POSTGRES_HOST`                         | `localhost`                                  | PostgreSQL host                                      |
| `POSTGRES_PORT`                         | `5432`                                       | PostgreSQL port                                      |
| `POSTGRES_DB`                           | `postgres`                                   | Database name                                        |
| `POSTGRES_USER`                         | `admin`                                      | DB username                                          |
| `POSTGRES_PASSWORD`                     | `admin`                                      | DB password                                          |
| `MCP_AUTH_TOKEN` (`mcp.security.token`) | *(empty → insecure dev mode)*                | Shared bearer token required from MCP clients        |
| `mcp.security.default-user`             | `system`                                     | Fallback acting user when `X-Acting-User` is absent  |
| `mcp.security.require-user-for-writes`  | `false`                                      | Reject write tools from the default user when `true` |
| `mcp.security.rate-limit-per-minute`    | `120`                                        | Per-user fixed-window request cap                    |
| `OTEL_EXPORTER_OTLP_ENDPOINT`           | `http://localhost:4318`                      | OTLP traces endpoint (Tempo)                         |
| `TRACING_SAMPLING`                      | `1.0`                                        | Trace sampling probability                           |

</details>

---

<a id="running-in-isolation"></a>
## <span style="color:hsl(20,80%,58%)"><a name="h-00-running-in-isolation"><img src="images/icons/heading/README/00-running-in-isolation.svg" height="36" align="middle" alt="Running in Isolation"></a></span>

```bash
cd mcp-server-deployment-service
docker compose up -d postgres   # PostgreSQL only (resolves the root compose file) — no other MCP-server dependency
export MCP_AUTH_TOKEN=$(uuidgen)
./mvnw spring-boot:run       # :8082
```

---

<a id="curl-commands"></a>
## <span style="color:hsl(158,80%,58%)"><a name="h-00-curl-commands"><img src="images/icons/heading/README/00-curl-commands.svg" height="36" align="middle" alt="curl Commands"></a></span>

> MCP requests are JSON-RPC 2.0 over the streamable-HTTP endpoint `/mcp`. Replace `$TOKEN` with your
> `MCP_AUTH_TOKEN`.

### <span style="color:hsl(295,80%,58%)">List available tools</span>

```bash
curl -s http://localhost:8082/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list"}'
```

### <span style="color:hsl(73,80%,58%)">List / get deployments</span>

```bash
curl -s http://localhost:8082/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"getDeployments","arguments":{}}}'

curl -s http://localhost:8082/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"getDeployment","arguments":{"id":1}}}'
```

### <span style="color:hsl(210,80%,58%)">Create a deployment (write — pass `X-Acting-User` if `require-user-for-writes` is enabled)</span>

```bash
curl -s http://localhost:8082/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -H 'X-Acting-User: jane.doe' \
  -d '{
        "jsonrpc":"2.0","id":4,"method":"tools/call",
        "params":{"name":"createDeployment","arguments":{
          "serviceName":"billing-api","environment":"PROD",
          "scheduledTime":"2026-06-10T14:00:00","owner":"jane.doe"
        }}
      }'
```

### <span style="color:hsl(348,80%,58%)">Reassign owner</span>

```bash
curl -s http://localhost:8082/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -H 'X-Acting-User: jane.doe' \
  -d '{"jsonrpc":"2.0","id":5,"method":"tools/call","params":{"name":"assignOwner","arguments":{"id":1,"newOwner":"mark.ops"}}}'
```

### <span style="color:hsl(125,80%,58%)">Reschedule</span>

```bash
curl -s http://localhost:8082/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -H 'X-Acting-User: jane.doe' \
  -d '{"jsonrpc":"2.0","id":6,"method":"tools/call","params":{"name":"rescheduleDeployment","arguments":{"id":1,"newTime":"2026-06-11T09:00:00"}}}'
```

### <span style="color:hsl(263,80%,58%)">Cancel</span>

```bash
curl -s http://localhost:8082/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -H 'X-Acting-User: jane.doe' \
  -d '{"jsonrpc":"2.0","id":7,"method":"tools/call","params":{"name":"cancelDeployment","arguments":{"id":1}}}'
```

### <span style="color:hsl(40,80%,58%)">Actuator</span>

```bash
curl -s http://localhost:8082/actuator/health | jq
curl -s http://localhost:8082/actuator/prometheus | head -40
```
