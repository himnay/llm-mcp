# <span style="color:hsl(114,80%,58%)">Ticket Service — `mcp-server-ticket-service`</span>

An MCP server that manages support tickets, backed by PostgreSQL (Flyway-migrated). Runs on **`:8081`**, MCP
protocol **STATELESS**.

> **Note on MCP surface:** unlike the other servers in this repo, this module does **not** currently register
> any `@Tool`-annotated methods. It exposes a plain REST API (`TicketController`) plus one **MCP prompt**
> (`analyze-tickets`). The `mcp-client` therefore cannot call ticket operations as MCP tools yet — only the
> prompt is reachable over MCP. If tool exposure is desired, wrap `TicketService` (or the controller methods)
> in `@Tool`-annotated methods and register them via a `ToolCallbackProvider`, mirroring `GitHubMcpTools` /
> `HrMcpTools` in the sibling services.

---

<a id="rest-api"></a>
## <span style="color:hsl(252,80%,58%)"><a name="h-00-rest-api"><img src="images/icons/heading/README/00-rest-api.svg" height="36" align="middle" alt="REST API"></a></span>

<img src="images/tables/README/rest-api.webp" width="700" alt="Table: REST API (POST, GET, GET, PUT, PUT)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: REST API -->
| Method | Path                   | Params                                   | Description                      |
|--------|------------------------|------------------------------------------|----------------------------------|
| `POST` | `/tickets`             | `title, description, priority, assignee` | Create a ticket (WRITE)          |
| `GET`  | `/tickets`             | —                                        | List all tickets                 |
| `GET`  | `/tickets/{id}`        | —                                        | Get a ticket by id               |
| `PUT`  | `/tickets/{id}/status` | `status`                                 | Update a ticket's status (WRITE) |
| `PUT`  | `/tickets/{id}/assign` | `assignee`                               | Assign a ticket (WRITE)          |

</details>

`priority` ∈ `TicketPriority`, `status` ∈ `TicketStatus` (see `model/`).

<a id="mcp-prompts"></a>
## <span style="color:hsl(29,80%,58%)"><a name="h-00-mcp-prompts"><img src="images/icons/heading/README/00-mcp-prompts.svg" height="36" align="middle" alt="MCP Prompts"></a></span>

<img src="images/tables/README/mcp-prompts.webp" width="700" alt="Table: MCP Prompts (analyze-tickets)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: MCP Prompts -->
| Name              | Description                                                                                                                                                                                                                    |
|-------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `analyze-tickets` | Builds an LLM prompt summarising the current ticket backlog (id, title, priority, status — capped via `OutputSizeCapUtil`) and asks for situation analysis, high-priority call-outs, operational risks and recommended actions |

</details>

---

<a id="best-practices-applied"></a>
## <span style="color:hsl(167,80%,58%)"><a name="h-00-best-practices-applied"><img src="images/icons/heading/README/00-best-practices-applied.svg" height="36" align="middle" alt="Best Practices Applied"></a></span>

<img src="images/tables/README/best-practices-applied.webp" width="671" alt="Table: Best Practices Applied (Centralised error handling, Meaningful 404s, Input validation, Bearer token auth, Acting-user propagation, Write-operation gating, Rate limiting, Audit logging, Output truncation, …)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Best Practices Applied -->
| Practice                     | Status | Notes                                                                                                                                                                    |                                       |                                               |
|------------------------------|--------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------|---------------------------------------|-----------------------------------------------|
| Centralised error handling   | ✅      | `GlobalExceptionHandler` (`@RestControllerAdvice`) — uniform `{status, error, message, details, timestamp}` body                                                         |                                       |                                               |
| Meaningful 404s              | ✅      | `ResourceNotFoundException` → HTTP 404 for unknown ticket ids                                                                                                            |                                       |                                               |
| Input validation             | ✅      | Jakarta Bean Validation (`@NotBlank`, `@NotNull`, `@Positive`, `@Validated`) on every controller param → HTTP 400                                                        |                                       |                                               |
| Bearer token auth            | ✅      | `McpAuthFilter` validates `Authorization: Bearer <mcp.security.token>`; logs `WARN` and runs in insecure dev mode if unset                                               |                                       |                                               |
| Acting-user propagation      | ✅      | `X-Acting-User` header → `ActingUserContext` thread-local, defaults to `mcp.security.default-user`                                                                       |                                       |                                               |
| Write-operation gating       | ✅      | `enforceWriteGate` in `TicketController` rejects `createTicket` / `updateStatus` / `assignTicket` from the default user when `mcp.security.require-user-for-writes=true` |                                       |                                               |
| Rate limiting                | ✅      | In-memory per-user fixed-window limiter (`RateLimiter`, default 120 req/min) → HTTP 429                                                                                  |                                       |                                               |
| Audit logging                | ✅      | `AUDIT <op>                                                                                                                                                              | user=… …args… newId=… outcome=SUCCESS | ERROR latencyMs=…` on every mutating endpoint |
| Output truncation            | ✅      | `OutputSizeCapUtil.cap` bounds the ticket summary embedded in the `analyze-tickets` prompt so a large backlog can't flood the LLM context                                |                                       |                                               |
| Database migrations          | ✅      | Flyway with a dedicated history table (`flyway_schema_history_ticket`) so multiple services can share one DB safely                                                      |                                       |                                               |
| MCP prompts                  | ✅      | `analyze-tickets` registered via `@McpPrompt` (`TicketPromptProvider`)                                                                                                   |                                       |                                               |
| Externalised config          | ✅      | `SecurityProperties` (`@ConfigurationProperties`) — DB creds, tokens, limits all env-overridable                                                                         |                                       |                                               |
| Structured logging           | ✅      | SLF4J/Lombok `@Slf4j`, application-tagged via `spring.application.name`                                                                                                  |                                       |                                               |
| Distributed tracing          | ✅      | Micrometer Tracing → OTLP (`OTEL_EXPORTER_OTLP_ENDPOINT`) → Grafana Tempo                                                                                                |                                       |                                               |
| Prometheus metrics           | ✅      | `micrometer-registry-prometheus`, scraped at `/actuator/prometheus`                                                                                                      |                                       |                                               |
| Health/auth allow-list       | ✅      | `/actuator/health` and `/actuator/info` are exempt from auth + rate limiting                                                                                             |                                       |                                               |
| Non-root container           | ✅      | Multi-stage Dockerfile runs as a dedicated system user on a `jre`-only runtime image                                                                                     |                                       |                                               |
| MCP tool exposure            | ❌      | No `@Tool`-annotated methods registered — only reachable via REST and the `analyze-tickets` prompt (see note above)                                                      |                                       |                                               |
| Liveness/readiness probes    | ❌      | `management.endpoint.health.probes.enabled` not set (unlike HR/Gmail/GitHub)                                                                                             |                                       |                                               |
| Circuit breaker / resilience | ❌      | No Resilience4j — DB failures surface directly as REST/tool errors                                                                                                       |                                       |                                               |

</details>

---

<a id="design-patterns-gof"></a>
## <span style="color:hsl(304,80%,58%)"><a name="h-00-design-patterns-gof"><img src="images/icons/heading/README/00-design-patterns-gof.svg" height="36" align="middle" alt="Design Patterns (GoF)"></a></span>

<img src="images/tables/README/design-patterns-gof.webp" width="860" alt="Table: Design Patterns (GoF) (State, Singleton, Facade, Factory Method, Builder, Proxy, Template Method, Chain of Responsibility, Command)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Design Patterns (GoF) -->
| Pattern                     | Where                                                                                   | Role                                                                                                                             |
|-----------------------------|-----------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------|
| **State**                   | `TicketStatus` enum (`canTransitionTo`, `allowedTransitions`)                           | Each status owns its legal transitions (OPEN → IN_PROGRESS → CLOSED, reopen); `TicketService.updateStatus` rejects illegal moves |
| **Singleton**               | All Spring beans (`TicketService`, `McpAuthFilter`, `RateLimiter`)                      | One shared, stateless instance per container                                                                                     |
| **Facade**                  | `TicketService`                                                                         | Single entry point hiding repository access and lifecycle rules                                                                  |
| **Factory Method**          | `@Bean` methods in configuration classes                                                | Container builds and wires collaborating beans                                                                                   |
| **Builder**                 | Lombok `@Builder` on `Ticket`                                                           | Readable construction of multi-field entities                                                                                    |
| **Proxy**                   | Spring Data JPA repositories, `@Transactional` AOP                                      | Dynamic proxies add persistence/transaction behaviour                                                                            |
| **Template Method**         | `McpAuthFilter extends OncePerRequestFilter`                                            | Framework skeleton calls `doFilterInternal` / `shouldNotFilter` hooks                                                            |
| **Chain of Responsibility** | Servlet `FilterChain`                                                                   | Auth → rate-limit → controller, each link handles or passes on                                                                   |
| **Command**                 | `@McpPrompt` provider (`TicketPromptProvider`) registered as an invokable MCP primitive | Prompt generation reified as a dispatchable object                                                                               |

</details>

<a id="configuration"></a>
## <span style="color:hsl(82,80%,58%)"><a name="h-00-configuration"><img src="images/icons/heading/README/00-configuration.svg" height="36" align="middle" alt="Configuration"></a></span>

<img src="images/tables/README/configuration.webp" width="860" alt="Table: Configuration (SERVER_PORT, POSTGRES_HOST, POSTGRES_PORT, POSTGRES_DB, POSTGRES_USER, POSTGRES_PASSWORD, MCP_AUTH_TOKEN (mcp.security.token), mcp.security.default-user, mcp.security.require-user-for-writes, mcp.security.rate-limit-per-minute, …)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Configuration -->
| Property / Env Var                      | Default                                      | Description                                                 |
|-----------------------------------------|----------------------------------------------|-------------------------------------------------------------|
| `SERVER_PORT`                           | `8081`                                       | HTTP port                                                   |
| `POSTGRES_HOST`                         | `localhost`                                  | PostgreSQL host                                             |
| `POSTGRES_PORT`                         | `5432`                                       | PostgreSQL port                                             |
| `POSTGRES_DB`                           | `postgres`                                   | Database name                                               |
| `POSTGRES_USER`                         | `admin`                                      | DB username                                                 |
| `POSTGRES_PASSWORD`                     | `admin`                                      | DB password                                                 |
| `MCP_AUTH_TOKEN` (`mcp.security.token`) | *(empty → insecure dev mode)*                | Shared bearer token required from MCP/REST clients          |
| `mcp.security.default-user`             | `system`                                     | Fallback acting user when `X-Acting-User` is absent         |
| `mcp.security.require-user-for-writes`  | `false`                                      | Reject mutating endpoints from the default user when `true` |
| `mcp.security.rate-limit-per-minute`    | `120`                                        | Per-user fixed-window request cap                           |
| `OTEL_EXPORTER_OTLP_ENDPOINT`           | `http://localhost:4318`                      | OTLP traces endpoint (Tempo)                                |
| `TRACING_SAMPLING`                      | `1.0`                                        | Trace sampling probability                                  |

</details>

---

<a id="running-in-isolation"></a>
## <span style="color:hsl(219,80%,58%)"><a name="h-00-running-in-isolation"><img src="images/icons/heading/README/00-running-in-isolation.svg" height="36" align="middle" alt="Running in Isolation"></a></span>

```bash
cd mcp-server-ticket-service
docker compose up -d postgres   # PostgreSQL only (resolves the root compose file) — ticket-service has no MCP-server dependency
export MCP_AUTH_TOKEN=$(uuidgen)
./mvnw spring-boot:run       # :8081
```

---

<a id="curl-commands"></a>
## <span style="color:hsl(357,80%,58%)"><a name="h-00-curl-commands"><img src="images/icons/heading/README/00-curl-commands.svg" height="36" align="middle" alt="curl Commands"></a></span>

### <span style="color:hsl(134,80%,58%)">REST API</span>

```bash
TOKEN=<your MCP_AUTH_TOKEN>

# Create a ticket
curl -s -X POST "http://localhost:8081/tickets" \
  -H "Authorization: Bearer $TOKEN" -H 'X-Acting-User: jane.doe' \
  --data-urlencode "title=Redis cluster not responding" \
  --data-urlencode "description=Cluster nodes flapping since 14:00 UTC" \
  --data-urlencode "priority=HIGH" \
  --data-urlencode "assignee=sarah.dev"

# List all tickets
curl -s "http://localhost:8081/tickets" -H "Authorization: Bearer $TOKEN"

# Get a ticket by id
curl -s "http://localhost:8081/tickets/1" -H "Authorization: Bearer $TOKEN"

# Update status
curl -s -X PUT "http://localhost:8081/tickets/1/status?status=RESOLVED" \
  -H "Authorization: Bearer $TOKEN" -H 'X-Acting-User: jane.doe'

# Reassign
curl -s -X PUT "http://localhost:8081/tickets/1/assign?assignee=mark.ops" \
  -H "Authorization: Bearer $TOKEN" -H 'X-Acting-User: jane.doe'
```

### <span style="color:hsl(272,80%,58%)">MCP — discovery & prompt</span>

```bash
# List tools (expect an empty/near-empty list — see note above)
curl -s http://localhost:8081/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list"}'

# List prompts
curl -s http://localhost:8081/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"jsonrpc":"2.0","id":2,"method":"prompts/list"}'

# Fetch the analyze-tickets prompt
curl -s http://localhost:8081/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"jsonrpc":"2.0","id":3,"method":"prompts/get","params":{"name":"analyze-tickets"}}'
```

### <span style="color:hsl(49,80%,50%)">Actuator</span>

```bash
curl -s http://localhost:8081/actuator/health | jq
curl -s http://localhost:8081/actuator/prometheus | head -40
```
