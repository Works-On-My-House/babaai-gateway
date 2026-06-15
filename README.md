# BabaAI Gateway

Spring Cloud Gateway — single public API entry for the BabaAI stack.

Routes `/api/v1/*` to **core** (auth, pantry, recipes) or **ai** (LLM/RAG).

## Prerequisites

- Docker, or Java 25 + Gradle 9.1+ for local dev
- **core** on `:8081` and **ai** on `:8082` running (or reachable via `host.docker.internal`)

## Quick start (Docker)

```bash
cp .env.example .env
docker compose up --build
```

Gateway listens on http://localhost:8000

## Local dev (without Docker)

```bash
cp .env.example .env
# Export variables from .env into your shell, then:
./gradlew bootRun
```

Spring Boot does not load `.env` automatically — use Docker, or export the variables before `bootRun`.

## Full stack startup order

1. **babaai-core**
2. **babaai-ai**
3. **babaai-gateway** (this repo)
4. **babaai-frontend**

## Routes

| Path | Upstream |
|------|----------|
| `/api/v1/auth/**`, `/ingredients/**`, `/recipes/**`, `/config/**`, `/notifications/**` | core |
| `/api/v1/ai/**` | ai |
| `/.well-known/jwks.json` | core |

## Environment

Copy `.env.example` to `.env`. **CORE_HOST, CORE_PORT, AI_HOST, AI_PORT, and CORS_ORIGINS are required** — the gateway fails at startup if any are missing.

| Variable | Description |
|----------|-------------|
| `GATEWAY_PORT` | Host port published by Docker (`host:8000` mapping) |
| `CORE_HOST` / `CORE_PORT` | Core service address |
| `AI_HOST` / `AI_PORT` | AI service address |
| `CORS_ORIGINS` | Comma-separated browser origins allowed by the gateway |

## Tests

Route smoke tests use WireMock upstream stubs (no real core/ai required).

```bash
./gradlew test
```

### CI checks

On every push to `main` and on pull requests, GitHub Actions runs:

- `./gradlew bootJar test` — compile and gateway route smoke tests
