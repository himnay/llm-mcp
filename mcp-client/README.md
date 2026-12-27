# <span style="color:hsl(39,80%,58%)">AI MCP Client — `mcp-client`</span>

The **MCP client / chat orchestrator** of the stack. Exposes `POST /chat` (and a streaming `GET /chat/stream`) backed
by a `ChatClient` (Ollama by default, OpenAI with `spring.ai.model.chat=openai`) that dispatches tool calls to the seven
downstream MCP servers (ticket, deployment, notification, hr, github, gmail, travel — all configured as named
connections, see the table below), persists conversation history in PostgreSQL, and wraps every outbound call with resilience, rate-limiting,
truncation and observability controls. Beyond plain tool calling, it also plays the *client* side of three optional
MCP capabilities that a connected STREAMABLE server can invoke mid-call: `McpSamplingHandler` (lets a server ask this
client's LLM to run a completion on its behalf — used by `mcp-server-github-service`'s `summarizeRepositoryHealth`),
`McpElicitationHandler` (answers a server's request for structured human confirmation by policy, since `/chat` has no
human attached mid-call — used by `mcp-server-deployment-service`'s `executeDeployment`), and `McpProgressHandler`
(logs `notifications/progress` events from a long-running tool call, also used by `executeDeployment`). Every inbound
message additionally passes through `PromptInjectionGuard` before the LLM or any tool is touched — see the root
[README's Prompt Injection Security section](../README.md#prompt-injection-security). Spring app name
`ai-mcp-server`, runs on **`:8080`** (default Spring Boot port — not overridden in `application.yaml`).

---

<a id="mcp-server-connections"></a>
## <span style="color:hsl(177,80%,58%)"><a name="h-00-mcp-server-connections"><img src="images/icons/heading/README/00-mcp-server-connections.svg" height="36" align="middle" alt="MCP Server Connections"></a></span>

Configured under `spring.ai.mcp.client.streamable-http.connections` in `application.yaml` — one `McpSyncClient` per
downstream server, each wrapped by `ResilientToolCallbackProvider` (per-server circuit breaker, retry for read tools
only, timeout, audit). `ResilienceConfig` pre-creates a circuit breaker for all seven servers so their metrics exist from
startup, and each tool is routed to its server's breaker from that server's own `tools/list` at boot:

<img src="images/tables/README/mcp-server-connections.webp" width="700" alt="Table: MCP Server Connections (ticket, deployment, notification, hr, github, gmail, travel)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: MCP Server Connections -->
| Connection name | URL                     | Downstream service                | Circuit breaker    |
|-----------------|-------------------------|-----------------------------------|--------------------|
| `ticket`        | `http://localhost:8081` | `mcp-server-ticket-service`       | `mcp-ticket`       |
| `deployment`    | `http://localhost:8082` | `mcp-server-deployment-service`   | `mcp-deployment`   |
| `notification`  | `http://localhost:8083` | `mcp-server-notification-service` | `mcp-notification` |
| `hr`            | `http://localhost:8084` | `mcp-server-hr-service`           | `mcp-hr`           |
| `github`        | `http://localhost:8085` | `mcp-server-github-service`       | `mcp-github`       |
| `gmail`         | `http://localhost:8086` | `mcp-server-gmail-service`        | `mcp-gmail`        |
| `travel`        | `http://localhost:8087` | `mcp-server-travel-service`       | `mcp-travel`       |

</details>

`AppConfig` initialises each client individually at startup and skips servers that are down, so the model only ever
sees tools from servers that are both configured *and* reachable at boot. The `ticket` connection currently exposes no
`@McpTool`s (see the [ticket-service README](../mcp-server-ticket-service/README.md)) — only its `analyze-tickets` MCP
prompt is reachable via `PromptLoader`.

---

<a id="chat-api"></a>
## <span style="color:hsl(314,80%,58%)"><a name="h-00-chat-api"><img src="images/icons/heading/README/00-chat-api.svg" height="36" align="middle" alt="Chat API"></a></span>

<img src="images/tables/README/chat-api.webp" width="700" alt="Table: Chat API (POST, GET)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Chat API -->
| Method | Path           | Body / params                               | Description                                                                                                                                                                             |
|--------|----------------|---------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `POST` | `/chat`        | `{"message": "<user text>"}`                | Send a message; returns `{"response": "<assistant text>"}`. Supports `/promptName arg1 arg2` shorthand to expand a downstream MCP prompt before sending to the LLM (see `PromptLoader`) |
| `GET`  | `/chat/stream` | `?conversationId=<id>&message=<user text>` | Server-sent events: one `token` event per chunk. The conversation is scoped to the acting user (`<user>:<conversationId>`), so one user cannot read another's memory                    |

</details>

Headers: `X-API-Key` is required (see [Security](#security) below). `X-User-Id` resolves the acting/conversation user
(defaults to `assistant.default-user`); it reaches the MCP servers as `X-Acting-User` — including from tool calls that
run on the worker thread used for the per-tool timeout, and from the streaming endpoint.

---

<a id="best-practices-applied"></a>
## <span style="color:hsl(92,80%,58%)"><a name="h-00-best-practices-applied"><img src="images/icons/heading/README/00-best-practices-applied.svg" height="36" align="middle" alt="Best Practices Applied"></a></span>

<img src="images/tables/README/best-practices-applied.webp" width="671" alt="Table: Best Practices Applied (Centralised error handling, Input validation, Bearer token auth (outbound), Acting-user propagation, Rate limiting, Bounded tool-calling loops, Output / context-stuffing guard, Circuit …)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Best Practices Applied -->
| Practice                        | Status | Notes                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |                                                                                                    |
|---------------------------------|--------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------|
| Centralised error handling      | ✅      | `GlobalExceptionHandler` (`@RestControllerAdvice`) — uniform `{status, error, message, details, timestamp}` body                                                                                                                                                                                                                                                                                                                                                                                                                                      |                                                                                                    |
| Input validation                | ✅      | `@Valid` on `ChatRequest` (Jakarta Bean Validation) → HTTP 400 with field-level details                                                                                                                                                                                                                                                                                                                                                                                                                                                               |                                                                                                    |
| Bearer token auth (outbound)    | ✅      | `McpClientSecurityConfig` installs an `McpSyncHttpClientRequestCustomizer` that attaches `Authorization: Bearer ${assistant.mcp-auth-token}` to every downstream MCP call                                                                                                                                                                                                                                                                                                                                                                             |                                                                                                    |
| Acting-user propagation         | ✅      | `RequestContextFilter` resolves the user from `X-User-Id` (or `assistant.default-user`) into `RequestContext` (thread-local), forwarded downstream as `X-Acting-User`                                                                                                                                                                                                                                                                                                                                                                                 |                                                                                                    |
| Rate limiting                   | ✅      | `RequestContextFilter` + `RateLimiter` (in-memory per-user fixed-window, `assistant.rate-limit-per-minute=30`) → HTTP 429 on `/chat*`                                                                                                                                                                                                                                                                                                                                                                                                                 |                                                                                                    |
| Bounded tool-calling loops      | ✅      | `BoundedToolCallingManager` wraps Spring AI's `ToolCallingManager` and caps tool-execution rounds per request at `assistant.max-tool-iterations=5`, throwing `ToolInvocationException` beyond that — guards against runaway agent loops                                                                                                                                                                                                                                                                                                                                                            |                                                                                                    |
| Output / context-stuffing guard | ✅      | `TruncatingToolCallback` caps each tool result at `assistant.max-tool-result-chars=8000` chars with a `…[truncated]` marker before it re-enters the model context                                                                                                                                                                                                                                                                                                                                                                                     |                                                                                                    |
| Circuit breaker / resilience    | ✅      | `ResilienceConfig` registers six named Resilience4j circuit breakers (`mcp-hr`, `mcp-ticket`, `mcp-deployment`, `mcp-notification`, `mcp-github`, `mcp-gmail`) — count-based sliding window (10 calls), 50% failure-rate / 80% slow-call-rate thresholds, 5 s slow-call duration, 30 s open-state wait, 3 permitted half-open calls, auto-transition; `ResilientToolCallbackProvider` wraps every tool callback per its owning server and returns a structured `{"error": "<server> is temporarily unavailable …"}` fallback when the circuit is open |                                                                                                    |
| Conversation memory             | ✅      | `PostgresConversationStore` persists each user/assistant exchange to `chat_message` (Flyway-migrated) and replays the last `assistant.memory-window=20` messages as history on each turn                                                                                                                                                                                                                                                                                                                                                              |                                                                                                    |
| Prompt templating               | ✅      | System prompt rendered from `prompts/system.st` via `PromptTemplate` with `{assistantName}`, `{currentUser}`, `{currentTime}` placeholders                                                                                                                                                                                                                                                                                                                                                                                                            |                                                                                                    |
| MCP prompt expansion            | ✅      | `PromptLoader` expands `/promptName arg1 arg2…` shorthand into a rendered downstream MCP prompt (via `McpSyncClient.getPrompt`) before the LLM call                                                                                                                                                                                                                                                                                                                                                                                                   |                                                                                                    |
| Token usage metering            | ✅      | `ChatService.recordTokenUsage` records `ai.tokens{type=prompt                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         | completion, user=…}` Micrometer counters from `ChatResponse` usage metadata, scraped by Prometheus |
| Database migrations             | ✅      | Flyway with a dedicated history table (`flyway_schema_history_chat`) — `V1__create_chat_history.sql` creates `chat_message` with a `(conversation_id, created_at)` index                                                                                                                                                                                                                                                                                                                                                                              |                                                                                                    |
| Query timeouts / pool tuning    | ✅      | HikariCP `connection-timeout: 10000`; `spring.jpa.hibernate.ddl-auto: validate` + `open-in-view: false`                                                                                                                                                                                                                                                                                                                                                                                                                                               |                                                                                                    |
| Downstream health aggregation   | ✅      | `McpClientHealthIndicator` pings every configured `McpSyncClient` and surfaces per-server reachability through `/actuator/health` (DOWN if any server is unreachable)                                                                                                                                                                                                                                                                                                                                                                                 |                                                                                                    |
| Structured logging              | ✅      | SLF4J/Lombok `@Slf4j`; `BoundedToolCallingManager` logs every tool-call round (`tool-call iteration=… user=… tool=…`) and its latency                                                                                                                                                                                                                                                                                                                                                                                                                 |                                                                                                    |
| Distributed tracing             | ✅      | Micrometer Tracing → OTLP (`OTEL_EXPORTER_OTLP_ENDPOINT`) → Grafana Tempo                                                                                                                                                                                                                                                                                                                                                                                                                                                                             |                                                                                                    |
| Prometheus metrics              | ✅      | `micrometer-registry-prometheus`, scraped at `/actuator/prometheus`, tagged with `application: ${spring.application.name}`                                                                                                                                                                                                                                                                                                                                                                                                                            |                                                                                                    |
| Externalised config             | ✅      | `AssistantProperties` (`@ConfigurationProperties(prefix = "assistant")`) — name, default user, auth token, memory window, iteration/result caps, rate limit, sensitive words, write-tool keywords all env/property overridable                                                                                                                                                                                                                                                                                                                        |                                                                                                    |
| Write-action awareness          | ⚠️     | `assistant.write-tool-keywords` (apply/create/update/delete/send/deploy/…) and `assistant.sensitive-words` are bound and available on `RequestContext.allowWriteTools()`, but enforcement of write-gating ultimately lives server-side (`enforceWriteGate` in each MCP server) — the client surfaces the signal rather than blocking centrally                                                                                                                                                                                                        |                                                                                                    |
| API-key auth (inbound)          | ✅      | `SecurityConfig` requires `X-API-Key` on everything except `/actuator/health` and `/actuator/info` (constant-time compare); the app refuses to start with auth on and no key. `X-User-Id` is trusted as-is, so put the service behind a gateway that sets it                                                                                                                                                                                                                                                                                                                                                                               |                                                                                                    |
| Non-root container / Dockerfile | ✅      | Multi-stage `Dockerfile`, runs as a non-root `spring` user — matches the MCP server modules                                                                                                                                                                                                                                                                                                                                                                                                                                                           |                                                                                                    |

</details>

---

<a id="design-patterns-gof"></a>
## <span style="color:hsl(229,80%,58%)"><a name="h-00-design-patterns-gof"><img src="images/icons/heading/README/00-design-patterns-gof.svg" height="36" align="middle" alt="Design Patterns (GoF)"></a></span>

<img src="images/tables/README/design-patterns-gof.webp" width="851" alt="Table: Design Patterns (GoF) (Decorator, Proxy (protection), Mediator, Memento, Adapter, Facade, Factory Method, Builder, Chain of Responsibility, Interpreter (framework), Singleton)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Design Patterns (GoF) -->
| Pattern                     | Where                                                                                           | Role                                                                                                                                    |
|-----------------------------|-------------------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------|
| **Decorator**               | `TruncatingToolCallback`, `CircuitBreakerToolCallback` (inside `ResilientToolCallbackProvider`) | Wrap a `ToolCallback` to add output truncation / circuit breaking without changing the wrapped tool                                     |
| **Proxy (protection)**      | `ResilientToolCallbackProvider`                                                                 | Stands in for downstream MCP servers; when a circuit is OPEN it short-circuits with a structured error instead of a doomed network call |
| **Mediator**                | `ChatService` (with `BoundedToolCallingManager`)                                                | Coordinates prompt template, conversation memory, OpenAI model and MCP tools so none of them reference each other                       |
| **Memento**                 | `PostgresConversationStore` + `ChatMessageEntity`                                               | Conversation state is externalised, persisted and restored per turn (capped by `assistant.memory-window`)                               |
| **Adapter**                 | `PostgresConversationStore`                                                                     | Adapts JPA rows to Spring AI `Message` objects; `SyncMcpToolCallbackProvider` adapts MCP clients to `ToolCallback`s                     |
| **Facade**                  | `ChatService.handleMessage`                                                                     | One call hides prompt rendering, history load, model call, persistence and token metering                                               |
| **Factory Method**          | `@Bean` methods in `AppConfig`, `ResilienceConfig`                                              | Container builds `ChatClient`, circuit-breaker registry, resilient tool provider                                                        |
| **Builder**                 | `ChatClient.builder(...)`, `SyncMcpToolCallbackProvider.builder()`                              | Stepwise construction of the chat pipeline                                                                                              |
| **Chain of Responsibility** | `RequestContextFilter` → rate limiter → controller                                              | Each link authenticates/limits or passes the request on                                                                                 |
| **Interpreter** (framework) | `PromptTemplate` rendering `prompts/system.st`                                                  | StringTemplate grammar is parsed and evaluated to produce the system prompt                                                             |
| **Singleton**               | All Spring beans                                                                                | One shared, stateless instance per container                                                                                            |

</details>

<a id="semantic-tool-selection-redis"></a>
## <span style="color:hsl(7,80%,58%)"><a name="h-00-semantic-tool-selection-redis"><img src="images/icons/heading/README/00-semantic-tool-selection-redis.svg" height="36" align="middle" alt="Semantic Tool Selection (Redis)"></a></span>

With many MCP servers each exposing dozens of tools, stuffing every tool definition into every LLM
call would blow past the context window and degrade response quality. Instead, `mcp-client` uses
a **vector-similarity search** to select only the tools most relevant to the user's current query:

```
Startup                                  Per request
───────────────────────────────────────  ───────────────────────────────────────────────────────
ToolCallbackProvider                     user query
        │                                       │
        │  all tool definitions                 │ embed (text-embedding-3-small)
        ▼                                       ▼
  ToolVectorIndex ──→ Redis vector store    Redis similarity search (HNSW / cosine, in-memory)
   (tool name + description + schema           │
    stored as documents, index tool_embeddings)│ top-K matching tool names
                                               ▼
                                       SemanticToolSelector
                                               │ filter full ToolCallback[] down to matched subset
                                               ▼
                                       ChatClient.toolCallbacks(selected)
                                               │
                                               ▼
                                           LLM call (only K tools in context)
```

> **Backend history:** this index was originally backed by pgvector (Postgres + the `vector`
> extension). It was switched to Redis so tool retrieval — which runs on *every* chat turn — is an
> in-memory lookup instead of a round-trip to Postgres. Postgres is still used by `mcp-client`,
> but only for `PostgresConversationStore` (chat-memory persistence), which is unrelated to tool
> selection. `ToolVectorIndex` and `SemanticToolSelector` depend only on the generic Spring AI
> `VectorStore`/`Document`/`SearchRequest` API, so swapping the backend required no code changes —
> only the Maven dependency and `application.yaml` config changed.

> **Java 25 / Spring Boot 4.1 boot fix:** the old `springdoc-openapi-starter-webmvc-ui:2.8.9` pin predated Spring
> Boot 4.1's Spring Data repackaging (`TypeInformation` moved from `...data.util` to `...data.core`) and crashed startup
> with `NoClassDefFoundError`. The version is no longer pinned here: it comes from `learning-bom` (currently 3.1.1).

### <span style="color:hsl(144,80%,58%)">Key components</span>

<img src="images/tables/README/key-components.webp" width="700" alt="Table: Key components (ToolVectorIndex, SemanticToolSelector, RedisVectorStore (auto-configured by spring-ai-starter-vector-store-redis))">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Key components -->
| Class                                                                          | Role                                                                                                                                                                                       |
|--------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `ToolVectorIndex`                                                              | `@EventListener(ApplicationReadyEvent)` — on startup, embeds every `ToolCallback`'s name + description + input schema as a `Document` in the `tool_embeddings` Redis index                 |
| `SemanticToolSelector`                                                         | Per-request: embeds the user query, calls `VectorStore.similaritySearch(topK)`, maps hit names back to `ToolCallback` objects; falls back to all tools if the vector store returns nothing |
| `RedisVectorStore` (auto-configured by `spring-ai-starter-vector-store-redis`) | HNSW index (RediSearch), 1536-dimension OpenAI `text-embedding-3-small` embeddings, index name `tool_embeddings`                                                                           |

</details>

### <span style="color:hsl(282,80%,58%)">Configuration</span>

<img src="images/tables/README/configuration.webp" width="700" alt="Table: Configuration (assistant.tool-selector.top-k, spring.ai.openai.embedding.options.model, spring.ai.vectorstore.redis.initialize-schema, spring.ai.vectorstore.redis.index-name, …)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Configuration -->
| Property                                        | Default                  | Description                                                          |
|-------------------------------------------------|--------------------------|----------------------------------------------------------------------|
| `assistant.tool-selector.top-k`                 | `10`                     | Number of tools retrieved per query                                  |
| `spring.ai.openai.embedding.options.model`      | `text-embedding-3-small` | Embedding model for tool + query vectors                             |
| `spring.ai.vectorstore.redis.initialize-schema` | `true`                   | Auto-creates the RediSearch index at startup                         |
| `spring.ai.vectorstore.redis.index-name`        | `tool_embeddings`        | Name of the RediSearch index (equivalent to pgvector's `table-name`) |
| `spring.ai.vectorstore.redis.prefix`            | `tool_embeddings:`       | Key prefix for documents stored in the index                         |
| `spring.data.redis.host` / `REDIS_HOST`         | `localhost`              | Redis connection host                                                |
| `spring.data.redis.port` / `REDIS_PORT`         | `6379`                   | Redis connection port                                                |

</details>

The Redis store's HNSW graph parameters (`spring.ai.vectorstore.redis.hnsw.m` /
`ef-construction` / `ef-runtime`) are available but left at their library defaults; there is no
direct Redis equivalent of pgvector's `dimensions`/`distance-type` properties — the embedding
dimension is inferred from the embedding model, and RediSearch's vector field defaults to cosine
distance, matching the previous pgvector configuration. The root `docker-compose.yml` provides a
`redis/redis-stack-server` service (`redis`, port 6379, AOF persistence, RediSearch included) for this purpose. Postgres
(`pgvector/pgvector:pg18`) is still used for chat-memory persistence. Its `vector` extension is no
longer needed by the (now Redis-backed) tool index; the existing
`V2__enable_pgvector_extension.sql` Flyway migration is a harmless no-op
(`CREATE EXTENSION IF NOT EXISTS vector`) against the chat-memory database and was not touched,
since rewriting applied Flyway history is out of scope for this change.

---

<a id="configuration-1"></a>
## <span style="color:hsl(59,80%,50%)"><a name="h-00-configuration"><img src="images/icons/heading/README/00-configuration.svg" height="36" align="middle" alt="Configuration"></a></span>

<img src="images/tables/README/property-env-var-default-description.webp" width="671" alt="Table: Property / Env Var, Default, Description (API_AUTH_ENABLED (assistant.security.enabled), API_KEY (assistant.security.api-key), DB_URL, DB_USERNAME, DB_PASSWORD, spring.ai.model.chat / .embedding, …)">

<details><summary>Table as text (to search, copy and use the links)</summary>

| Property / Env Var                                       | Default                                                                                                                        | Description                                                                            |
|----------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------|
| `API_AUTH_ENABLED` (`assistant.security.enabled`)        | `true`                                                                                                                         | Require `X-API-Key` on every non-health endpoint                                       |
| `API_KEY` (`assistant.security.api-key`)                 | *(none — required while auth is on)*                                                                                           | The key clients send in `X-API-Key`; startup fails if auth is on and this is empty     |
| `POSTGRES_HOST`                                          | `localhost`                                                                                                                    | PostgreSQL host                                                                        |
| `POSTGRES_PORT`                                          | `5432`                                                                                                                         | PostgreSQL port                                                                        |
| `POSTGRES_DB`                                            | `postgres`                                                                                                                     | Database name                                                                          |
| `POSTGRES_USER`                                          | `admin`                                                                                                                        | DB username                                                                            |
| `POSTGRES_PASSWORD`                                      | `admin`                                                                                                                        | DB password                                                                            |
| `spring.ai.model.chat` / `.embedding`                    | `ollama`                                                                                                                       | Chat/embedding provider: `ollama` (local, default) or `openai`                         |
| `OLLAMA_BASE_URL` (`spring.ai.ollama.base-url`)          | `http://localhost:11434`                                                                                                       | Ollama endpoint (models `qwen3:4b` and `nomic-embed-text`)                             |
| `OPENAI_API_KEY` (`spring.ai.openai.api-key`)            | *(empty)*                                                                                                                      | OpenAI API key — needed only with `spring.ai.model.chat=openai`                        |
| `MCP_AUTH_TOKEN` (`assistant.mcp-auth-token`)            | *(empty)*                                                                                                                      | Shared bearer token attached to every outbound MCP call                                |
| `assistant.name`                                         | `Enterprise AI Assistant`                                                                                                      | Assistant persona name, rendered into the system prompt                                |
| `DEFAULT_USER` (`assistant.default-user`)                | `anonymous`                                                                                                                    | Fallback acting/conversation user when `X-User-Id` is absent                           |
| `assistant.memory-window`                                | `20`                                                                                                                           | Number of past messages replayed as conversation history per turn                      |
| `assistant.max-tool-iterations`                          | `5`                                                                                                                            | Hard cap on tool-execution rounds per chat request                                     |
| `assistant.max-tool-result-chars`                        | `8000`                                                                                                                         | Max characters of a single tool result fed back into the model                         |
| `assistant.rate-limit-per-minute`                        | `30`                                                                                                                           | Per-user `/chat` requests allowed per minute                                           |
| `assistant.sensitive-words`                              | `[]`                                                                                                                           | Words that, if present in a prompt, should be blocked                                  |
| `assistant.write-tool-keywords`                          | `[apply, create, update, delete, send, deploy, execute, trigger, rollback, cancel, remove, approve, assign, reschedule, mark]` | Leading verbs of write tools (`createIssue` → `create`) — such tools are never retried |
| `assistant.tool-selector.top-k`                          | `10`                                                                                                                           | Number of semantically relevant tools retrieved from the Redis vector index per query  |
| `spring.ai.mcp.client.streamable-http.connections.*.url` | *(see table above)*                                                                                                            | Per-server downstream MCP base URLs                                                    |
| `OTEL_EXPORTER_OTLP_ENDPOINT`                            | `http://localhost:4318`                                                                                                        | OTLP traces endpoint (Tempo)                                                           |
| `TRACING_SAMPLING`                                       | `1.0`                                                                                                                          | Trace sampling probability                                                             |

</details>


<a id="security"></a>
## <span style="color:hsl(0,80%,58%)"><a name="h-00-security"><img src="images/icons/heading/README/00-security.svg" height="36" align="middle" alt="Security"></a></span>

<ul>

- **Inbound:** every endpoint except `/actuator/health` and `/actuator/info` needs `X-API-Key: <API_KEY>`. With
  `API_AUTH_ENABLED=true` (the default) and no `API_KEY`, the app refuses to start rather than silently accepting every
  caller; set `API_AUTH_ENABLED=false` only for local experiments.
- **Identity:** `X-User-Id` is trusted as sent — it names the chat-memory conversation and is forwarded to the MCP
  servers as `X-Acting-User`. Expose the service only behind something that sets that header for the real user.
- **Outbound:** each MCP call carries `Authorization: Bearer <MCP_AUTH_TOKEN>` (or a Keycloak client-credentials token
  for `deployment` when `MCP_OAUTH2_ENABLED=true`) plus `X-Acting-User`.
- **Tool safety:** tool rounds are capped per request, write tools are never retried, and every prompt passes the
  prompt-injection guard before any model or tool call.

</ul>

---

<a id="running-in-isolation"></a>
## <span style="color:hsl(197,80%,58%)"><a name="h-00-running-in-isolation"><img src="images/icons/heading/README/00-running-in-isolation.svg" height="36" align="middle" alt="Running in Isolation"></a></span>

This module depends only on **PostgreSQL** (for conversation memory) and the **OpenAI API** — none of the
downstream MCP servers are required to start the app, though tool calls will fail/circuit-break if they're
unreachable.

The root `docker-compose.postgres.yml` brings up **PostgreSQL**, and `docker-compose.yml` the other dependencies — **Redis**, **Prometheus**, and
**Grafana** (provisioned with the dashboards under `observability/`) — so you can run the app itself on the
host with hot reload (`./mvnw spring-boot:run`) while everything it needs lives in containers. Name the
services explicitly — a bare `docker compose up -d` resolves the root compose file and starts the whole stack:

```bash
cd mcp-client
docker compose -f ../docker-compose.postgres.yml up -d --wait   # :5432
docker compose up -d redis prometheus grafana   # :6379, :9090, :3000 (admin/admin)
export API_KEY=$(uuidgen)             # clients send it as X-API-Key
export MCP_AUTH_TOKEN=$(uuidgen)      # must match the token configured on the downstream MCP servers
ollama pull qwen3:4b && ollama pull nomic-embed-text   # default provider; or run with spring.ai.model.chat=openai + OPENAI_API_KEY
./mvnw spring-boot:run                # :8080
```

A multi-stage `Dockerfile` is also provided if you'd rather build and run the client itself as a container
(e.g. to add it as a service to this or the root `docker-compose.yml`).

To exercise the full flow, also start the downstream MCP servers (see each service's own README / the root
[`docker-compose.yml`](../docker-compose.yml)) on ports 8081–8086 with the same `MCP_AUTH_TOKEN`.

---

<a id="curl-commands"></a>
## <span style="color:hsl(334,80%,58%)"><a name="h-00-curl-commands"><img src="images/icons/heading/README/00-curl-commands.svg" height="36" align="middle" alt="curl Commands"></a></span>

### <span style="color:hsl(112,80%,58%)">Send a chat message</span>

```bash
curl -s -X POST http://localhost:8080/chat \
  -H 'Content-Type: application/json' \
  -H "X-API-Key: $API_KEY" \
  -H 'X-User-Id: jane.doe' \
  -d '{"message":"What deployments are scheduled for this week?"}'
```

### <span style="color:hsl(249,80%,58%)">Use an MCP-prompt shorthand (expanded by `PromptLoader` before the LLM call)</span>

```bash
curl -s -X POST http://localhost:8080/chat \
  -H 'Content-Type: application/json' \
  -H "X-API-Key: $API_KEY" \
  -H 'X-User-Id: jane.doe' \
  -d '{"message":"/analyze-tickets"}'
```

### <span style="color:hsl(27,80%,58%)">Actuator (health includes per-MCP-server reachability via `McpClientHealthIndicator`)</span>

```bash
curl -s http://localhost:8080/actuator/health | jq                        # open
curl -s -H "X-API-Key: $API_KEY" http://localhost:8080/actuator/prometheus | head -40
curl -s -H "X-API-Key: $API_KEY" http://localhost:8080/actuator/prometheus | grep ai_tokens
curl -s -H "X-API-Key: $API_KEY" http://localhost:8080/actuator/prometheus | grep resilience4j_circuitbreaker_state
```
