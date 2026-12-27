# <span style="color:hsl(47,80%,50%)">Travel Service — `mcp-server-travel-service`</span>

An MCP server that exposes flight-availability lookups via the **Amadeus** self-service API. Runs on **`:8087`**
(locally and in the root compose stack) (see [`docker-compose.yml`](../docker-compose.yml#L142)), MCP
protocol **STATELESS**, no datasource — Spring app name `mcp-travel-service`.

---

<a id="mcp-tools"></a>
## <span style="color:hsl(185,80%,58%)"><a name="h-00-mcp-tools"><img src="images/icons/heading/README/00-mcp-tools.svg" height="36" align="middle" alt="MCP Tools"></a></span>

Defined in `FlightMcpTools` as `@McpTool`-annotated methods, auto-registered by Spring AI's MCP annotation scanner
(`McpServerAnnotationScannerAutoConfiguration`) — there is no `McpToolConfig` bean and no
`MethodToolCallbackProvider`:

<img src="images/tables/README/mcp-tools.webp" width="700" alt="Table: MCP Tools (searchFlights, getAirportInfo)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: MCP Tools -->
| Tool name        | Type | Description                                                                                                                                                                                                                                                |
|------------------|------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `searchFlights`  | READ | Search flights between two IATA airport codes for a date — returns airline, times, duration, stops, price, seat availability. Args: `originCode`, `destinationCode`, `departureDate` (yyyy-MM-dd), `adults` (1–9), `maxResults` (1–20, capped server-side) |
| `getAirportInfo` | READ | Static lookup of common city/airport names → IATA codes (Dublin=DUB, Munich=MUC, …) to help the model pick the right code before calling `searchFlights`                                                                                                   |

</details>

---

<a id="best-practices-applied"></a>
## <span style="color:hsl(322,80%,58%)"><a name="h-00-best-practices-applied"><img src="images/icons/heading/README/00-best-practices-applied.svg" height="36" align="middle" alt="Best Practices Applied"></a></span>

<img src="images/tables/README/best-practices-applied.webp" width="671" alt="Table: Best Practices Applied (Centralised error handling, Meaningful 404s, Input validation, Bearer token auth, Acting-user propagation, Rate limiting, Audit logging, Output truncation, OAuth2 token caching, HTTP …)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Best Practices Applied -->
| Practice                     | Status | Notes                                                                                                                                                                      |                                  |
|------------------------------|--------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------|----------------------------------|
| Centralised error handling   | ✅      | `GlobalExceptionHandler` (`@RestControllerAdvice`) — uniform `{status, error, message, details, timestamp}` body                                                           |                                  |
| Meaningful 404s              | ✅      | `ResourceNotFoundException` for unresolvable routes/dates from the Amadeus API                                                                                             |                                  |
| Input validation             | ✅      | Blank/date-format/range checks (`adults` 1–9, `maxResults` clamped 1–20) → `IllegalArgumentException` → HTTP 400                                                           |                                  |
| Bearer token auth            | ✅      | `McpAuthFilter` validates `Authorization: Bearer <mcp.security.token>`; logs `WARN` and runs in insecure dev mode if unset                                                 |                                  |
| Acting-user propagation      | ✅      | `X-Acting-User` header → `ActingUserContext` thread-local, defaults to `mcp.security.default-user`                                                                         |                                  |
| Rate limiting                | ✅      | In-memory per-user fixed-window limiter (`RateLimiter`, default 120 req/min) → HTTP 429                                                                                    |                                  |
| Audit logging                | ✅      | `[AUDIT] tool=searchFlights actingUser=… origin=… destination=… date=… adults=… outcome=success                                                                            | failure:<Exception> latencyMs=…` |
| Output truncation            | ✅      | `ToolOutputUtil.cap` truncates flight-offer JSON beyond `mcp.output.max-chars` (`McpOutputProperties`, default 8 000)                                                      |                                  |
| OAuth2 token caching         | ✅      | `AmadeusTokenService` caches the Amadeus client-credentials token and refreshes it 60 s before expiry under a `ReentrantLock`, avoiding a token round-trip on every search |                                  |
| HTTP client timeouts         | ✅      | `amadeus.timeout-seconds` (default 10s) bounds connect+read time on `RestClientConfig`'s `amadeusRestClient`                                                               |                                  |
| Graceful shutdown            | ✅      | `server.shutdown: graceful` + `spring.lifecycle.timeout-per-shutdown-phase: 30s`                                                                                           |                                  |
| Externalised config          | ✅      | `AmadeusProperties` / `SecurityProperties` / `McpOutputProperties` (`@ConfigurationProperties`) — base URL, credentials, timeouts, tokens, limits all env-overridable      |                                  |
| Structured logging           | ✅      | SLF4J/Lombok `@Slf4j`, application-tagged via `spring.application.name`                                                                                                    |                                  |
| Distributed tracing          | ✅      | Micrometer Tracing → OTLP (`OTEL_EXPORTER_OTLP_ENDPOINT`) → Grafana Tempo                                                                                                  |                                  |
| Prometheus metrics + SLOs    | ✅      | `micrometer-registry-prometheus` with `http.server.requests` percentile histograms and explicit SLO buckets (50ms…5s)                                                      |                                  |
| Liveness/readiness probes    | ✅      | `management.endpoint.health.probes.enabled: true`                                                                                                                          |                                  |
| Health/auth allow-list       | ✅      | `/actuator/health` and `/actuator/info` are exempt from auth + rate limiting                                                                                               |                                  |
| Non-root container           | ✅      | Multi-stage Dockerfile runs as a dedicated system user on a `jre`-only runtime image                                                                                       |                                  |
| Write-operation gating       | ➖      | N/A — both tools are read-only (no `enforceWriteGate` needed)                                                                                                              |                                  |
| Circuit breaker / resilience | ❌      | No Resilience4j — Amadeus API failures (including rate limits / sandbox quotas) surface directly as tool errors                                                            |                                  |

</details>

---

<a id="design-patterns-gof"></a>
## <span style="color:hsl(100,80%,58%)"><a name="h-00-design-patterns-gof"><img src="images/icons/heading/README/00-design-patterns-gof.svg" height="36" align="middle" alt="Design Patterns (GoF)"></a></span>

<img src="images/tables/README/design-patterns-gof.webp" width="860" alt="Table: Design Patterns (GoF) (Adapter, Proxy (caching), Facade, Factory Method, Builder, Singleton, Template Method, Chain of Responsibility, Command)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Design Patterns (GoF) -->
| Pattern                     | Where                                                                                                                                             | Role                                                                                                    |
|-----------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------|
| **Adapter**                 | `AmadeusFlightClient` + `amadeus.model` DTOs                                                                                                      | Adapts the Amadeus v2 flight-offers wire format to the domain types the tools consume                   |
| **Proxy (caching)**         | `AmadeusTokenService`                                                                                                                             | Stands in for the OAuth2 token endpoint; caches the token and refreshes 60 s before expiry under a lock |
| **Facade**                  | `FlightSearchService`                                                                                                                             | Single entry point coordinating token acquisition, search, and result shaping                           |
| **Factory Method**          | `@Bean` methods in `RestClientConfig`; `McpServerAnnotationScannerAutoConfiguration` builds each `@McpTool` method into a `SyncToolSpecification` | Container/framework builds the qualified `RestClient`s and tool registrations                           |
| **Builder**                 | `RestClient.builder()`                                                                                                                            | Stepwise construction of configured HTTP clients                                                        |
| **Singleton**               | All Spring beans                                                                                                                                  | One shared instance per container (token cache is deliberately shared)                                  |
| **Template Method**         | `McpAuthFilter extends OncePerRequestFilter`                                                                                                      | Framework skeleton calls `doFilterInternal` hooks                                                       |
| **Chain of Responsibility** | Servlet `FilterChain`                                                                                                                             | Auth → rate-limit → tools, each link handles or passes on                                               |
| **Command**                 | `@McpTool` methods in `FlightMcpTools` reified as MCP tool callbacks                                                                              | Tool invocations dispatched by name+arguments through the MCP runtime                                   |

</details>

<a id="configuration"></a>
## <span style="color:hsl(237,80%,58%)"><a name="h-00-configuration"><img src="images/icons/heading/README/00-configuration.svg" height="36" align="middle" alt="Configuration"></a></span>

<img src="images/tables/README/configuration.webp" width="860" alt="Table: Configuration (SERVER_PORT, AMADEUS_CLIENT_ID (amadeus.client-id), AMADEUS_CLIENT_SECRET (amadeus.client-secret), AMADEUS_BASE_URL (amadeus.base-url), AMADEUS_TIMEOUT_SECONDS (amadeus.timeout-seconds), …)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Configuration -->
| Property / Env Var                                    | Default                        | Description                                         |
|-------------------------------------------------------|--------------------------------|-----------------------------------------------------|
| `SERVER_PORT`                                         | `8087`                         | HTTP port                                           |
| `AMADEUS_CLIENT_ID` (`amadeus.client-id`)             | *(empty → 401 from Amadeus)*   | Amadeus self-service API client id                  |
| `AMADEUS_CLIENT_SECRET` (`amadeus.client-secret`)     | *(empty)*                      | Amadeus self-service API client secret              |
| `AMADEUS_BASE_URL` (`amadeus.base-url`)               | `https://test.api.amadeus.com` | Amadeus API base URL (test vs production)           |
| `AMADEUS_TIMEOUT_SECONDS` (`amadeus.timeout-seconds`) | `10`                           | Connect+read timeout for Amadeus HTTP calls         |
| `MCP_AUTH_TOKEN` (`mcp.security.token`)               | *(empty → insecure dev mode)*  | Shared bearer token required from MCP clients       |
| `mcp.security.default-user`                           | `system`                       | Fallback acting user when `X-Acting-User` is absent |
| `mcp.security.rate-limit-per-minute`                  | `120`                          | Per-user fixed-window request cap                   |
| `mcp.output.max-chars`                                | `8000`                         | Max characters returned per tool before truncation  |
| `OTEL_EXPORTER_OTLP_ENDPOINT`                         | `http://localhost:4318`        | OTLP traces endpoint (Tempo)                        |
| `TRACING_SAMPLING`                                    | `1.0`                          | Trace sampling probability                          |

</details>

---

<a id="running-in-isolation"></a>
## <span style="color:hsl(15,80%,58%)"><a name="h-00-running-in-isolation"><img src="images/icons/heading/README/00-running-in-isolation.svg" height="36" align="middle" alt="Running in Isolation"></a></span>

```bash
cd mcp-server-travel-service
export AMADEUS_CLIENT_ID=xxxx
export AMADEUS_CLIENT_SECRET=xxxx
export MCP_AUTH_TOKEN=$(uuidgen)
./mvnw spring-boot:run                         # :8087
```

Or via the bundled `docker-compose.yml` (single-service + healthcheck + resource limits):

```bash
AMADEUS_CLIENT_ID=xxxx AMADEUS_CLIENT_SECRET=xxxx docker compose up
```

> Get free sandbox credentials at the [Amadeus for Developers](https://developers.amadeus.com) self-service portal —
> the default `AMADEUS_BASE_URL` points at the `test.api.amadeus.com` sandbox.

---

<a id="curl-commands"></a>
## <span style="color:hsl(152,80%,58%)"><a name="h-00-curl-commands"><img src="images/icons/heading/README/00-curl-commands.svg" height="36" align="middle" alt="curl Commands"></a></span>

> MCP requests are JSON-RPC 2.0 over the streamable-HTTP endpoint `/mcp`. Replace `$TOKEN` with your
> `MCP_AUTH_TOKEN`.

### <span style="color:hsl(290,80%,58%)">List available tools</span>

```bash
curl -s http://localhost:8087/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list"}'
```

### <span style="color:hsl(67,80%,50%)">Look up an airport code</span>

```bash
curl -s http://localhost:8087/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -d '{
        "jsonrpc":"2.0","id":2,"method":"tools/call",
        "params":{"name":"getAirportInfo","arguments":{"cityOrAirport":"Dublin"}}
      }'
```

### <span style="color:hsl(205,80%,58%)">Search flights</span>

```bash
curl -s http://localhost:8087/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -d '{
        "jsonrpc":"2.0","id":3,"method":"tools/call",
        "params":{"name":"searchFlights","arguments":{
          "originCode":"DUB","destinationCode":"MUC",
          "departureDate":"2026-08-15","adults":1,"maxResults":5
        }}
      }'
```

### <span style="color:hsl(342,80%,58%)">Actuator</span>

```bash
curl -s http://localhost:8087/actuator/health | jq
curl -s http://localhost:8087/actuator/prometheus | head -40
```
