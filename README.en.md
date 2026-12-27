# ShiYu AI

> **A multi-platform AI agent platform** — graph-orchestrated agents on top of multiple LLM providers, built for rapid business-agent development.
> Current business extension: **Education (K12 intelligent tutoring)**. Frontend: [ShiRuYu/shiyu-ui](https://github.com/ShiRuYu/shiyu-ui) (Vue 3 + Naive UI).

[中文](README.md)

---

## Positioning

ShiYu AI is not a single-purpose AI app. It is an **agent platform that connects to multiple LLM providers, centers on user-defined agents, and extends into multiple business domains**:

- **Model layer** — unified access to OpenAI-compatible APIs, Ollama, and more; business code only knows "default provider / chosen model", never a vendor.
- **Agent layer** — agents are defined as visual graphs (nodes + edges JSON); change the graph, not the code. Versioned publishing, pause/resume, and human approval for tool calls are built in.
- **Capability layer** — knowledge-base RAG, MAGMA long-term memory, tools and plugins, conversation/generation lifecycle, and usage governance.
- **Business layer** — currently Education (learning, practice, exams, AI tutoring); new domains plug in without touching the platform core.
- **Tenancy** — shared-database/shared-table multi-tenancy with `tenant_id` isolation end to end, fail-closed.

```text
LLM providers ──> Model ──> Agent orchestration ──> Education (business)
                               │
                               ├─ Knowledge (RAG) / Memory (MAGMA) / Tooling (tools·plugins)
Conversation: sessions & generation    IAM: users·tenants·permissions    Governance: usage & quotas
```

## Architecture

The Maven reactor has **38 projects**: the root POM, 36 product modules, and 1 architecture-test module. **Nine domains** (agent, conversation, education, governance, iam, knowledge, memory, model, tooling) are each split into `-contract` (public interfaces and DTOs) and `-implementation`; domains depend only on contracts, never on implementations.

| Layer | Module | Responsibility |
|---|---|---|
| App | `shiyu-ai-bootstrap` | Entry point (`ShiyuBootstrapApplication`), profiles, data initialization |
| App | `shiyu-ai-web` | Web assembly, global error handling, API aggregation |
| App | `shiyu-platform-composition` | Platform module composition |
| App | `shiyu-runtime-console` | Runtime console (on by default; `SHIYU_CONSOLE_ENABLED=false` to disable, off by default in prod) |
| Domain | `shiyu-agent-*` | Agent graph orchestration, execution engine, checkpoints, pause/resume, tool approval |
| Domain | `shiyu-conversation-*` | Conversations, message trees, generation runs, SSE events |
| Domain | `shiyu-knowledge-*` | Knowledge spaces, document ingestion, hybrid-retrieval RAG, knowledge-graph relations |
| Domain | `shiyu-memory-*` | MAGMA long-term memory (Temporal/Semantic/Causal/Entity graphs) |
| Domain | `shiyu-model-*` | Provider access, routing, streaming calls, local embeddings |
| Domain | `shiyu-tooling-*` | Built-in tools, MCP, plugin market and loading |
| Domain | `shiyu-iam-*` | Users, tenants, roles, menus, permissions, registration/login |
| Domain | `shiyu-governance-*` | Usage records, quota reserve/settle, rate limiting |
| Business | `shiyu-education-*` | Learning, practice, exams, AI tutoring, learning analytics |
| Infra | `shiyu-common-foundation` | Base types, exceptions, utilities |
| Infra | `shiyu-common-web` | Web commons, unified responses, error codes |
| Infra | `shiyu-common-mybatis` | MyBatis-Flex setup, tenant-condition injection |
| Infra | `shiyu-common-vector` | Vector-store contract (SPI, model, config) |
| Infra | `shiyu-common-vector-jvector` | Default vector implementation (JVector / InMemory) |
| Infra | `shiyu-common-vector-pgvector` | pgvector implementation (takes precedence when present) |
| Infra | `shiyu-common-storage` | File-storage contract and local implementation, resumable upload, local fallback stores, embedded backup |
| Infra | `shiyu-common-storage-s3` | S3-compatible file storage (s3/minio/aliyun-oss/tencent-cos, wired by type when present) |
| Infra | `shiyu-common-storage-redis` | Redis lease/idempotency/rate-limit stores (wired when provider=redis) |
| Infra | `shiyu-common-event` | Domain event contracts (publisher API, event model, outbox/dedup contracts) |
| Infra | `shiyu-common-event-spring` | Default event implementation (in-process / JDBC outbox relay) |
| Infra | `shiyu-common-event-kafka` | Kafka event implementation (outbox relay to Kafka, takes precedence) |
| Infra | `shiyu-common-thread` | Thread pools and context propagation |
| Shared | `shiyu-shared-kernel` | Cross-domain shared kernel types |
| Test | `shiyu-architecture-tests` | ArchUnit architecture-boundary checks |

Each module carries its own `README.md` describing its responsibility, dependencies, and key classes.

## Core capabilities

### Agent orchestration, pause/resume, tool approval
- Graphs defined in the visual editor (LLM, tool, retrieval, intent, condition nodes + edges) are compiled and executed at runtime, with versioned snapshots and rollback.
- **Pause/resume**: state change only, no thread killing — cooperative stop at node boundaries, checkpoints (state snapshot + next node) persisted to DB, hot state kept in memory with TTL, resumable across requests.
- **Tool approval**: high-risk tool nodes are intercepted before execution; approval resumes from the checkpoint, rejection cancels the run; approved and executed payloads are bound by a hash envelope.
- Streaming execution pushes per-node trace events; synchronous execution returns the final `content` for app calls.

### Knowledge-base RAG (hybrid retrieval)
- Space membership authorization, file upload / URL import, async ingestion (parse → Chinese chunking → embedding → index publish), versioning and dedup.
- Modes: `KEYWORD` / `VECTOR` / `HYBRID` (default). Hybrid = vector + Lucene BM25 (SmartChineseAnalyzer) fused with RRF, optional rerank, results carry cited chunks.
- Local BGE-small-zh-v1.5 ONNX embeddings out of the box; missing index files degrade retrieval instead of breaking the agent chain.

### MAGMA memory
- Raw interaction (Conversation) and derived memory (Memory) are separate: memory references source messages instead of copying chats.
- One event-node model carries Temporal, Semantic, Causal, and Entity relations, with vector/keyword/time anchor recall and provenance paths.

### Model providers
- Multiple providers (OpenAI-compatible, Ollama, …), credentials encrypted at rest with AES-GCM; a single default provider + model is used whenever an agent does not specify one.
- True incremental streaming (reasoning deltas distinguished), unified usage events.
- SSRF guards on provider `baseUrl` and URL import (private addresses rejected by default, Ollama excepted).

### Education
- Learning paths, practice, exams (compose/publish/take/grade), AI tutoring (intent → RAG → LLM), learning analytics; Markdown + LaTeX rendering happens in the frontend.

### IAM and multi-tenancy
- Users, tenants, roles, menus, permission codes; shared-table `tenant_id` isolation, fail-closed tenant context, explicit cross-tenant read path.
- Registration: strict email verification when an email channel is configured; otherwise username + password + graphic captcha. Password recovery fails closed without a sender.

### Governance quotas
- Per-tenant quota reserve/settle (defaults: 1,000,000 tokens/day, concurrency 8, 120 RPM); usage updates pushed over WebSocket, broadcast scoped per tenant.

### Tools and plugins
- Built-in tools (calculator, …) plus MCP; the plugin market installs built-in plugins in one click, external JAR plugins require signature verification.

## Tech stack

| Technology | Version | Role | Docs |
|---|---|---|---|
| Java | 21 | Language and runtime platform | — |
| Spring Boot | 4.2.1 | Application framework, auto-configuration, web/validation/transactions | [docs/spring-boot/README.md](docs/spring-boot/README.md) |
| LangGraph4j | 1.9.15 | Agent state-graph orchestration, checkpoints, pause/resume | [docs/langgraph4j/README.md](docs/langgraph4j/README.md) |
| LangChain4j | 1.25.0 | LLM provider access, streaming calls, local embeddings | [docs/langchain4j/README.md](docs/langchain4j/README.md) |
| Sa-Token | 1.46.0 | Authentication, permission checks, sessions | [docs/sa-token/README.md](docs/sa-token/README.md) |
| MyBatis-Flex | 1.11.8 | ORM, tenant-condition injection (MyBatis 3.5.20 underneath) | [docs/mybatis-flex/README.md](docs/mybatis-flex/README.md) |
| Lucene | 10.6.1 | BM25 keyword retrieval (Chinese analysis) | [docs/lucene/README.md](docs/lucene/README.md) |
| JVector | 4.0.1 | Pure-Java HNSW vector index (default vector backend) | [docs/jvector/README.md](docs/jvector/README.md) |
| H2 | 2.6.260 | Default embedded database, zero-dependency startup | [docs/database/README.md](docs/database/README.md) |
| PostgreSQL | driver 42.7.15 | Optional production database (incl. pgvector backend) | [docs/postgresql/README.md](docs/postgresql/README.md) |
| MySQL | driver 26.10.0 | Optional production database (requires MySQL Server 8.4+) | [docs/database/README.md](docs/database/README.md) |
| Caffeine | 3.3.1 | Local cache (paused hot state, model routing, …) | [docs/caffeine/README.md](docs/caffeine/README.md) |
| springdoc-openapi | 3.3.0 | OpenAPI generation (Swagger UI on by default, off in prod) | [docs/spring-boot/README.md](docs/spring-boot/README.md) |
| Redis | Boot BOM | Optional distributed state: idempotency/leases/rate limits (off by default) | [docs/redis/README.md](docs/redis/README.md) |
| Kafka | Boot BOM | Optional event bus: reliable outbox delivery, async usage metering | [docs/kafka/README.md](docs/kafka/README.md) |
| S3 object storage | SDK 2.61.4 | Optional file storage: S3/MinIO/OSS/COS compatible | [docs/s3/README.md](docs/s3/README.md) |
| Reactor | Boot BOM | Streaming pipelines: LLM deltas, Agent event SSE | [docs/reactor/README.md](docs/reactor/README.md) |
| Observability | Boot BOM | Micrometer/Prometheus/OpenTelemetry/Actuator (profile-gated) | [docs/observability/README.md](docs/observability/README.md) |

> Note: the root POM imports the Spring AI 2.1.1 BOM for version management only — **no module actually uses Spring AI**. The model layer is implemented with LangChain4j + LangGraph4j.

## Quick start

Requires JDK 21 and Maven 3.9+. The default profile is `dev` (includes `ai,h2`) on embedded H2 — zero external dependencies:

```bash
mvn -Dmaven.test.skip=true package
java -jar modules/applications/shiyu-ai-bootstrap/target/*.jar
# Port 9000; OpenAPI: http://localhost:9000/v3/api-docs
```

- First startup runs schema + seed initialization; seed scripts re-run idempotently on every startup without overwriting existing data.
- The seeded admin must change password on first login.
- External database: `SPRING_PROFILES_ACTIVE=prod,postgresql` (or `mysql`), connection settings via environment variables.
- Swagger UI / H2 console are on by default (off under the prod profile) and can be disabled via environment switches.

## Deployment outline

- **Single-node minimum**: frontend static files + backend jar + H2/PostgreSQL; Redis off by default, Kafka optional. Without an email/SMS sender, password recovery and code login fail closed while registration uses the relaxed path.
- **Container**: one container where nginx serves the frontend and proxies `/api/` and `/ws/` to the backend on 9000, data directory on a persistent volume; disable proxy buffering for SSE so streaming renders incrementally.
- Secrets (credential-encryption key, provider API keys) come from environment variables / secret stores, never from the repository.

See [docs/usage.md](docs/usage.md) for detailed usage and deployment.

## Documentation index

- [docs/architecture.md](docs/architecture.md) — architecture overview: module dependencies, tenant isolation, events and context
- [docs/usage.md](docs/usage.md) — usage and deployment guide
- [docs/api.md](docs/api.md) — API reference entry point
- Technology docs (role / how to use / where referenced / what it enables), one directory per technology:
  - [Spring Boot](docs/spring-boot/README.md) · [LangGraph4j](docs/langgraph4j/README.md) · [LangChain4j](docs/langchain4j/README.md)
  - [Sa-Token](docs/sa-token/README.md) · [MyBatis-Flex](docs/mybatis-flex/README.md) · [Lucene](docs/lucene/README.md) · [JVector](docs/jvector/README.md)
  - [数据库 H2/PostgreSQL/MySQL](docs/database/README.md) · [Caffeine](docs/caffeine/README.md) · [Redis](docs/redis/README.md) · [PostgreSQL](docs/postgresql/README.md)
  - [Kafka](docs/kafka/README.md) · [S3](docs/s3/README.md) · [Reactor](docs/reactor/README.md) · [Observability](docs/observability/README.md)
