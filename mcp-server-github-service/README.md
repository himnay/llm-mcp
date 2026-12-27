# <span style="color:hsl(241,80%,58%)">GitHub Service — `mcp-server-github-service`</span>

An MCP server that exposes GitHub repository intelligence (commits, PRs, issues, releases, workflow runs, …) as
tools for the `mcp-client` assistant, backed by the GitHub REST API. Runs on **`:8085`**, MCP protocol
**STREAMABLE**, no datasource — it is a thin, stateless proxy over `api.github.com`.

---

<a id="mcp-tools"></a>
## <span style="color:hsl(19,80%,58%)"><a name="h-00-mcp-tools"><img src="images/icons/heading/README/00-mcp-tools.svg" height="36" align="middle" alt="MCP Tools"></a></span>

Twelve plain tools are defined in `GitHubMcpTools` as `@McpTool`-annotated methods, auto-registered by Spring AI's
MCP annotation scanner (`McpServerAnnotationScannerAutoConfiguration`) — there is no `McpToolConfig` bean and no
`MethodToolCallbackProvider`:

<img src="images/tables/README/mcp-tools.webp" width="860" alt="Table: MCP Tools (getRepository, getCommitHistory, getCommitMetrics, listBranches, getPullRequests, getIssues, getContributors, getWorkflowRuns, getReleases, searchRepositories, getCodeFrequency, createIssue)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: MCP Tools -->
| Tool name            | Type  | Description                                                                |
|----------------------|-------|----------------------------------------------------------------------------|
| `getRepository`      | READ  | Repository metadata — stars, forks, language, default branch, visibility   |
| `getCommitHistory`   | READ  | Paginated commit log for a branch (sha, message, author, date)             |
| `getCommitMetrics`   | READ  | Commit count / author / frequency stats over a `since`–`until` window      |
| `listBranches`       | READ  | Branches for a repository                                                  |
| `getPullRequests`    | READ  | Pull requests filtered by state (`open` / `closed` / `all`)                |
| `getIssues`          | READ  | Issues filtered by state and (optionally) labels                           |
| `getContributors`    | READ  | Top contributors for a repository                                          |
| `getWorkflowRuns`    | READ  | GitHub Actions workflow runs, optionally scoped to one workflow id         |
| `getReleases`        | READ  | Release listing for a repository                                           |
| `searchRepositories` | READ  | Repository search by query, sort and order                                 |
| `getCodeFrequency`   | READ  | Weekly additions/deletions ("code frequency") stats                        |
| `createIssue`        | WRITE | Create an issue (title, body, labels) — gated by `require-user-for-writes` |

</details>

A thirteenth tool, `summarizeRepositoryHealth`, is defined separately in `GitHubAiInsightsTools` (split out because
it injects `McpSyncRequestContext`, which only plain-tool-free classes can do cleanly). Instead of calling
`api.github.com` itself, it calls `ctx.sample(...)` — **MCP sampling** — asking the *connected client's* LLM to
write a narrative health summary from data the tool gathers, so the server never needs its own model API key:

<img src="images/tables/README/tool-name-type-description.webp" width="700" alt="Table: Tool name, Type, Description (summarizeRepositoryHealth)">

<details><summary>Table as text (to search, copy and use the links)</summary>

| Tool name                   | Type | Description                                                                                                                                                   |
|-----------------------------|------|---------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `summarizeRepositoryHealth` | READ | Gathers repo metadata, recent commits, open PR/issue counts, then uses MCP sampling (`ctx.sample(...)`) to have the client's LLM write a prose health summary |

</details>

On the client, `McpSamplingHandler` (`@McpSampling(clients = "github")`) receives the resulting
`McpSchema.CreateMessageRequest`, runs it through the same `ChatModel` that powers `/chat`, and returns a
`McpSchema.CreateMessageResult` — the completion happens on the client's model, not a second one configured on the
server. Because this requires a stateful session, it only works because this server is **STREAMABLE**.

### <span style="color:hsl(156,80%,58%)">MCP sampling flow for `summarizeRepositoryHealth`</span>

<img src="images/diagrams/readme-01-mcp-sampling-flow-for-summarizerepositoryhealth.jpg" width="1000" alt="MCP sampling flow for summarizeRepositoryHealth">

---

<a id="best-practices-applied"></a>
## <span style="color:hsl(294,80%,58%)"><a name="h-00-best-practices-applied"><img src="images/icons/heading/README/00-best-practices-applied.svg" height="36" align="middle" alt="Best Practices Applied"></a></span>

<img src="images/tables/README/best-practices-applied.webp" width="671" alt="Table: Best Practices Applied (Centralised error handling, Meaningful 404s, Input validation, Bearer token auth, Acting-user propagation, Write-operation gating, Rate limiting, Audit logging, Output truncation, …)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Best Practices Applied -->
| Practice                     | Status | Notes                                                                                                                                                                                                                                                     |                                                                  |
|------------------------------|--------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------|
| Centralised error handling   | ✅      | `GlobalExceptionHandler` (`@RestControllerAdvice`) — uniform `{status, error, message, details, timestamp}` body                                                                                                                                          |                                                                  |
| Meaningful 404s              | ✅      | `ResourceNotFoundException` thrown from `GitHubService` on `HttpClientErrorException.NotFound` from the GitHub API                                                                                                                                        |                                                                  |
| Input validation             | ✅      | `requireNonBlank` guards on every tool (`owner`, `repo`, `since`, `until`, …) → `IllegalArgumentException` → HTTP 400                                                                                                                                     |                                                                  |
| Bearer token auth            | ✅      | `McpAuthFilter` validates `Authorization: Bearer <mcp.security.token>`; logs a `WARN` and runs in insecure dev mode if unset                                                                                                                              |                                                                  |
| Acting-user propagation      | ✅      | `X-Acting-User` header → `ActingUserContext` thread-local, defaults to `mcp.security.default-user`                                                                                                                                                        |                                                                  |
| Write-operation gating       | ✅      | `enforceWriteGate` rejects mutating tools (`createIssue`) from the default user when `mcp.security.require-user-for-writes=true`                                                                                                                          |                                                                  |
| Rate limiting                | ✅      | In-memory per-user fixed-window limiter (`RateLimiter`, default 120 req/min) → HTTP 429                                                                                                                                                                   |                                                                  |
| Audit logging                | ✅      | Every tool call logs `TOOL <name>                                                                                                                                                                                                                         | user=… owner=… repo=… latencyMs=…` with outcome on success/error |
| Output truncation            | ✅      | `OutputSizeCapUtil.cap` truncates GitHub API responses beyond `mcp.output.max-chars` (default 8 000)                                                                                                                                                      |                                                                  |
| Externalised config          | ✅      | `GitHubProperties` / `SecurityProperties` (`@ConfigurationProperties`) — token, base URL, page size, security all env-overridable                                                                                                                         |                                                                  |
| GitHub API hygiene           | ✅      | `RestClient` sends `Accept: application/vnd.github+json` and `X-GitHub-Api-Version` per GitHub's versioning guidance; warns at startup if no token is configured (lower anonymous rate limits)                                                            |                                                                  |
| Structured logging           | ✅      | SLF4J/Lombok `@Slf4j`, application-tagged via `spring.application.name`                                                                                                                                                                                   |                                                                  |
| Distributed tracing          | ✅      | Micrometer Tracing → OTLP (`OTEL_EXPORTER_OTLP_ENDPOINT`) → Grafana Tempo                                                                                                                                                                                 |                                                                  |
| Prometheus metrics           | ✅      | `micrometer-registry-prometheus`, scraped at `/actuator/prometheus`, visualised in the `github-service-overview` Grafana dashboard                                                                                                                        |                                                                  |
| Liveness/readiness probes    | ✅      | `management.endpoint.health.probes.enabled: true`                                                                                                                                                                                                         |                                                                  |
| Health/auth allow-list       | ✅      | `/actuator/health` and `/actuator/info` are exempt from auth + rate limiting so orchestrators can probe the service                                                                                                                                       |                                                                  |
| Non-root container           | ✅      | Multi-stage Dockerfile runs as a dedicated `spring:spring` system user on a `jre`-only runtime image                                                                                                                                                      |                                                                  |
| Circuit breaker / resilience | ❌      | No Resilience4j *in this server*; the client-side `ResilientToolCallbackProvider` wraps every tool call to this server from the caller's side (circuit breaker `mcp-github`)                                                                              |                                                                  |
| Caching                      | ✅      | Every `GitHubService` method is `@Cacheable(value = "github", key = "...")`; `GitHubClientConfig` is `@EnableCaching` with a `RedisCacheManager` — repeated queries for the same repo/params are served from Redis instead of re-hitting `api.github.com` |                                                                  |

</details>

---

<a id="design-patterns-gof"></a>
## <span style="color:hsl(71,80%,58%)"><a name="h-00-design-patterns-gof"><img src="images/icons/heading/README/00-design-patterns-gof.svg" height="36" align="middle" alt="Design Patterns (GoF)"></a></span>

<img src="images/tables/README/design-patterns-gof.webp" width="738" alt="Table: Design Patterns (GoF) (Template Method, Command, Proxy, Facade, Builder, Factory Method, Observer, Singleton, Template Method (framework), Chain of Responsibility)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Design Patterns (GoF) -->
| Pattern                         | Where                                                                                                                                                                                   | Role                                                                                                                                                                          |
|---------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **Template Method**             | `ToolExecutionTemplate` (`executeRead` / `executeWrite`)                                                                                                                                | The invariant tool-execution skeleton — resolve acting user, enforce write gate, audit log, cap output — is defined once; each `@Tool` method supplies only the business call |
| **Command**                     | `Supplier<String>` actions passed to `ToolExecutionTemplate`; `@Tool` methods wrapped as `ToolCallback` objects                                                                         | The varying step is reified as an object the template executes                                                                                                                |
| **Proxy**                       | `@Cacheable` on `GitHubService` (Redis-backed AOP proxy); JPA-style dynamic proxying by Spring                                                                                          | Caching proxy intercepts calls and serves repeated GitHub queries from Redis                                                                                                  |
| **Facade**                      | `GitHubService`                                                                                                                                                                         | Hides GitHub REST API details (URIs, headers, 202-retry for async stats, error translation) behind simple methods                                                             |
| **Builder**                     | `RestClient.builder()`, `RedisCacheManager.builder()` in `GitHubClientConfig`                                                                                                           | Stepwise construction of configured clients                                                                                                                                   |
| **Factory Method**              | `@Bean` methods in `GitHubClientConfig` (`RestClient`, `RedisCacheManager`); `McpServerAnnotationScannerAutoConfiguration` builds each `@McpTool` method into a `SyncToolSpecification` | Container/framework builds and wires the REST client, cache manager, and tool registrations                                                                                   |
| **Observer**                    | `@EventListener(ContextRefreshedEvent)` (`warnIfNoToken`)                                                                                                                               | Startup event subscription warns when no GitHub token is configured                                                                                                           |
| **Singleton**                   | All Spring beans                                                                                                                                                                        | One shared, stateless instance per container                                                                                                                                  |
| **Template Method** (framework) | `McpAuthFilter extends OncePerRequestFilter`                                                                                                                                            | Framework skeleton calls `doFilterInternal` hooks                                                                                                                             |
| **Chain of Responsibility**     | Servlet `FilterChain`                                                                                                                                                                   | Auth → rate-limit → tools, each link handles or passes on                                                                                                                     |

</details>

<a id="configuration"></a>
## <span style="color:hsl(209,80%,58%)"><a name="h-00-configuration"><img src="images/icons/heading/README/00-configuration.svg" height="36" align="middle" alt="Configuration"></a></span>

<img src="images/tables/README/configuration.webp" width="860" alt="Table: Configuration (SERVER_PORT, GITHUB_TOKEN (github.token), github.api-base-url, github.default-page-size, MCP_AUTH_TOKEN (mcp.security.token), mcp.security.default-user, mcp.security.require-user-for-writes, …)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Configuration -->
| Property / Env Var                      | Default                       | Description                                                                       |
|-----------------------------------------|-------------------------------|-----------------------------------------------------------------------------------|
| `SERVER_PORT`                           | `8085`                        | HTTP port                                                                         |
| `GITHUB_TOKEN` (`github.token`)         | *(empty → unauthenticated)*   | PAT / fine-grained token forwarded as `Authorization: Bearer` to `api.github.com` |
| `github.api-base-url`                   | `https://api.github.com`      | GitHub REST API base URL                                                          |
| `github.default-page-size`              | `30`                          | `per_page` for paginated list endpoints                                           |
| `MCP_AUTH_TOKEN` (`mcp.security.token`) | *(empty → insecure dev mode)* | Shared bearer token required from MCP clients (compared in constant time)         |
| `mcp.security.default-user`             | `system`                      | Fallback acting user when `X-Acting-User` is absent                               |
| `mcp.security.require-user-for-writes`  | `false`                       | Reject `createIssue` from the default user when `true`                            |
| `mcp.security.rate-limit-per-minute`    | `120`                         | Per-user fixed-window request cap                                                 |
| `mcp.output.max-chars`                  | `8000`                        | Max characters returned per read tool before truncation (`OutputSizeCapUtil`)     |
| `OTEL_EXPORTER_OTLP_ENDPOINT`           | `http://localhost:4318`       | OTLP traces endpoint (Tempo)                                                      |
| `TRACING_SAMPLING`                      | `1.0`                         | Trace sampling probability                                                        |

</details>

---

<a id="running-in-isolation"></a>
## <span style="color:hsl(346,80%,58%)"><a name="h-00-running-in-isolation"><img src="images/icons/heading/README/00-running-in-isolation.svg" height="36" align="middle" alt="Running in Isolation"></a></span>

```bash
cd mcp-server-github-service
GITHUB_TOKEN=ghp_xxx MCP_AUTH_TOKEN=019ea153-01b5-73a3-9db1-ee5d05381838 docker compose up redis prometheus grafana github-service
```

This resolves the root compose file and brings up `redis` (`:6379`), `prometheus` (`:9090`) and `grafana`
(`:3000`, admin/admin, auto-loads the `github-service-overview` dashboard) alongside the service on `:8085`.
Or run it directly:

```bash
export GITHUB_TOKEN=ghp_xxx
./mvnw spring-boot:run
```

An Insomnia collection covering MCP discovery and every tool call for all services is provided at the repo root:
[`insomnia-collection.json`](../insomnia-collection.json).

---

<a id="curl-commands"></a>
## <span style="color:hsl(124,80%,58%)"><a name="h-00-curl-commands"><img src="images/icons/heading/README/00-curl-commands.svg" height="36" align="middle" alt="curl Commands"></a></span>

> MCP requests are JSON-RPC 2.0 over the streamable-HTTP endpoint `/mcp`. Replace `$TOKEN` with your
> `MCP_AUTH_TOKEN` (defaults to `019ea153-01b5-73a3-9db1-ee5d05381838` per `application.yaml`).

### <span style="color:hsl(261,80%,58%)">List available tools</span>

```bash
curl -s http://localhost:8085/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list"}'
```

### <span style="color:hsl(39,80%,58%)">Repository metadata</span>

```bash
curl -s http://localhost:8085/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -d '{
        "jsonrpc":"2.0","id":2,"method":"tools/call",
        "params":{"name":"getRepository","arguments":{"owner":"spring-projects","repo":"spring-boot"}}
      }'
```

### <span style="color:hsl(176,80%,58%)">Commit history</span>

```bash
curl -s http://localhost:8085/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -d '{
        "jsonrpc":"2.0","id":3,"method":"tools/call",
        "params":{"name":"getCommitHistory","arguments":{"owner":"spring-projects","repo":"spring-boot","branch":"main","page":1}}
      }'
```

### <span style="color:hsl(314,80%,58%)">Commit metrics over a date range</span>

```bash
curl -s http://localhost:8085/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -d '{
        "jsonrpc":"2.0","id":4,"method":"tools/call",
        "params":{"name":"getCommitMetrics","arguments":{"owner":"spring-projects","repo":"spring-boot","since":"2026-05-01","until":"2026-06-01"}}
      }'
```

### <span style="color:hsl(91,80%,58%)">Branches</span>

```bash
curl -s http://localhost:8085/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -d '{
        "jsonrpc":"2.0","id":5,"method":"tools/call",
        "params":{"name":"listBranches","arguments":{"owner":"spring-projects","repo":"spring-boot"}}
      }'
```

### <span style="color:hsl(229,80%,58%)">Open pull requests</span>

```bash
curl -s http://localhost:8085/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -d '{
        "jsonrpc":"2.0","id":6,"method":"tools/call",
        "params":{"name":"getPullRequests","arguments":{"owner":"spring-projects","repo":"spring-ai","state":"open"}}
      }'
```

### <span style="color:hsl(6,80%,58%)">Issues by label</span>

```bash
curl -s http://localhost:8085/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -d '{
        "jsonrpc":"2.0","id":7,"method":"tools/call",
        "params":{"name":"getIssues","arguments":{"owner":"spring-projects","repo":"spring-ai","state":"open","labels":"documentation"}}
      }'
```

### <span style="color:hsl(144,80%,58%)">Contributors</span>

```bash
curl -s http://localhost:8085/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -d '{
        "jsonrpc":"2.0","id":8,"method":"tools/call",
        "params":{"name":"getContributors","arguments":{"owner":"spring-projects","repo":"spring-boot"}}
      }'
```

### <span style="color:hsl(281,80%,58%)">Workflow runs</span>

```bash
curl -s http://localhost:8085/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -d '{
        "jsonrpc":"2.0","id":9,"method":"tools/call",
        "params":{"name":"getWorkflowRuns","arguments":{"owner":"spring-projects","repo":"spring-boot","workflowId":""}}
      }'
```

### <span style="color:hsl(59,80%,50%)">Releases</span>

```bash
curl -s http://localhost:8085/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -d '{
        "jsonrpc":"2.0","id":10,"method":"tools/call",
        "params":{"name":"getReleases","arguments":{"owner":"spring-projects","repo":"spring-boot"}}
      }'
```

### <span style="color:hsl(196,80%,58%)">Search repositories</span>

```bash
curl -s http://localhost:8085/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -d '{
        "jsonrpc":"2.0","id":11,"method":"tools/call",
        "params":{"name":"searchRepositories","arguments":{"query":"spring ai mcp","sort":"stars","order":"desc"}}
      }'
```

### <span style="color:hsl(334,80%,58%)">Code frequency</span>

```bash
curl -s http://localhost:8085/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -d '{
        "jsonrpc":"2.0","id":12,"method":"tools/call",
        "params":{"name":"getCodeFrequency","arguments":{"owner":"spring-projects","repo":"spring-boot"}}
      }'
```

### <span style="color:hsl(111,80%,58%)">Create an issue (write — pass `X-Acting-User` if `require-user-for-writes` is enabled)</span>

```bash
curl -s http://localhost:8085/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -H 'X-Acting-User: jane.doe' \
  -d '{
        "jsonrpc":"2.0","id":13,"method":"tools/call",
        "params":{"name":"createIssue","arguments":{
          "owner":"your-org","repo":"scratch-repo",
          "title":"MCP isolation test issue",
          "body":"Created via the github-service MCP tool while testing in isolation.",
          "labels":"test"
        }}
      }'
```

### <span style="color:hsl(249,80%,58%)">Summarize repository health (MCP sampling — requires a client that implements `sampling/createMessage`)</span>

```bash
curl -s http://localhost:8085/mcp \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $TOKEN" \
  -d '{
        "jsonrpc":"2.0","id":14,"method":"tools/call",
        "params":{"name":"summarizeRepositoryHealth","arguments":{"owner":"spring-projects","repo":"spring-boot"}}
      }'
```

> Calling this tool directly with `curl` will only succeed if the caller also implements the client side of MCP
> sampling; in this repo that role is played by `mcp-client`'s `McpSamplingHandler`, not a plain HTTP client.

### <span style="color:hsl(26,80%,58%)">Actuator</span>

```bash
curl -s http://localhost:8085/actuator/health | jq
curl -s http://localhost:8085/actuator/prometheus | head -40
```
