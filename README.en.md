# VidFlow

> A Video Agent for long-video understanding: it turns videos into structured knowledge with timestamped evidence and supports follow-up questions.

<p align="center">
  <a href="README.md">简体中文</a> | <a href="README.en.md">English</a>
</p>

<p align="center">
  <a href="server/pom.xml"><img src="https://img.shields.io/badge/Java-21-ED8B00?style=flat-square" alt="Java 21"></a>
  <a href="server/pom.xml"><img src="https://img.shields.io/badge/Spring_Boot-3.5.9-6DB33F?style=flat-square" alt="Spring Boot 3.5.9"></a>
  <a href="client/package.json"><img src="https://img.shields.io/badge/Vue-3-42B883?style=flat-square&amp;logo=vue.js&amp;logoColor=ffffff" alt="Vue 3"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-3DA639?style=flat-square" alt="MIT License"></a>
</p>

<p align="center">
  <a href="#project-preview">Project preview</a> ·
  <a href="#core-features">Core features</a> ·
  <a href="#local-development">Local development</a> ·
  <a href="#faq">FAQ</a>
</p>

## Overview

VidFlow is a long-video analysis and smart summarization platform. After a user uploads a video and enters an analysis goal, the system asynchronously performs speech recognition, on-screen text extraction, keyframe extraction, and temporal context construction; an Agent then generates conclusions, evidence, a plan, and a quality assessment.

The workbench lets users choose an analysis mode manually or let the Agent decide automatically, and ask follow-up questions about the same video. The frontend includes a standalone Demo mode that displays sample data directly.

## Project preview

**Video workbench**

<img src="assets/readme/workbench.png" width="1100" alt="VidFlow video workbench">

**Agent analysis result**

<img src="assets/readme/agent-analysis.png" width="1100" alt="VidFlow Agent analysis result">

<details>
<summary>More screenshots</summary>

**Sign in and sign up**

<img src="assets/readme/login.png" width="960" alt="VidFlow sign in and sign up" loading="lazy">

**Agent goal input**

<img src="assets/readme/agent-input.png" width="960" alt="VidFlow Agent goal input" loading="lazy">

**Analysis result and follow-up**

<img src="assets/readme/followup.png" width="960" alt="VidFlow analysis result and follow-up" loading="lazy">

</details>

## Core features

| Capability | Description |
|---|---|
| Chunked upload and async jobs | The frontend uploads in 5 MB chunks; Redis records completed chunks, MinIO stores the merged video; RocketMQ moves time-consuming parsing off the request thread and returns a task ID after submission |
| Temporal multimodal VideoContext | FFmpeg splits audio into 60-second segments; scene detection plus 30-second fallback sampling extracts keyframes; ASR and OCR run in parallel and are fused into a unified `VideoSegment` |
| Evidence-constrained AgentLoop | The Planner decomposes the goal, the Executor produces structured results, and the Critic checks goal coverage, structural completeness, and timestamp evidence; failed checks trigger targeted retrieval |
| Long-video hybrid retrieval | Every 5 minutes, segment summaries, keywords, and embeddings are generated; keyword matching and Qdrant semantic recall select the TopK original evidence |
| Resume and observability | MySQL stores the checkpoint source of truth, Redis serves as a hot cache; SSE pushes task stages; failed tasks go to a dedicated topic and ledger and support redelivery |

### Analysis modes

| Mode | Main output |
|---|---|
| General | Conclusions and suggestions |
| Learning | Outline, self-test questions, and common pitfalls |
| Review | Logical flaws and questionable conclusions |
| Creation | Hooks, titles, and spoken scripts |

AgentLoop runs at most two rounds by default, bounding cost through round, duration, and token budgets. When Qdrant or embeddings are unavailable, retrieval degrades to local keyword matching and ranking over existing vectors.

### VideoContext example

```text
[02:00 - 03:00]
ASR      Next, the preorder traversal of a binary tree
OCR      Preorder: root, left subtree, right subtree
Evidence frame_000125.jpg
```

## System flow

```mermaid
sequenceDiagram
    autonumber
    actor User as User
    participant Web as Vue Workbench
    participant API as Spring Boot API
    participant MQ as RocketMQ
    participant Worker as Analysis Consumer
    participant Context as VideoContext
    participant Search as Qdrant Retrieval
    participant Agent as AgentLoop
    participant State as MySQL + Redis

    User->>Web: Upload a video and enter an analysis goal
    Web->>API: Chunked upload and merge
    API->>MQ: Publish video analysis job
    API-->>Web: Return 202 Accepted
    MQ->>Worker: Consume asynchronously
    Worker->>State: Look up idempotent result and checkpoint

    alt Resumable result exists
        State-->>Worker: Return the latest successful stage
    else First-time parsing
        par Audio branch
            Worker->>Context: FFmpeg segmentation + ASR
        and Vision branch
            Worker->>Context: Keyframe extraction + OCR
        end
        Context->>State: Save temporal multimodal context
    end

    Worker->>Search: Hybrid retrieval over summaries, keywords, and embeddings
    Search-->>Agent: Return relevant original evidence
    loop Critic failed and fewer than two rounds
        Agent->>Agent: Planner -> Executor -> Critic
        Agent->>Search: Targeted evidence retrieval based on feedback
    end
    Agent->>State: Save structured results and checkpoint
    Worker-->>Web: Push stages and final result via SSE
    Web-->>User: Show conclusions, evidence, and follow-up questions
```

## Tech stack

| Layer | Technology | Purpose |
|---|---|---|
| Web | Vue 3, Vite, SSE, Marked | Upload, Agent workbench, real-time progress, and Markdown rendering |
| API | Java 21, Spring Boot 3.5.9, Undertow, MyBatis-Plus | Authentication, media management, task orchestration, and REST API |
| Async and cache | RocketMQ 5.3.4, Redis 7.4, Redisson | Async load shedding, state caching, rate limiting, locks, and consumer idempotency |
| Data and storage | MySQL 8, MinIO, Qdrant | Business data, video objects, checkpoints, and vector retrieval |
| Video and AI | FFmpeg, Tesseract, LangChain4j, DeepSeek, TeleSpeechASR, BGE-M3 | Audio/video processing, multimodal parsing, Agent reasoning, and embeddings |
| Deployment | Docker Compose | Local middleware orchestration |

## Local development

The commands below use Bash; on Windows, run them in Git Bash.

### Requirements

| Component | Requirement | Notes |
|---|---|---|
| JDK | 21+ | Backend runtime |
| Node.js | 22+ | Vue and Vite build environment |
| Docker | Compose v2 | Starts MySQL, Redis, MinIO, Qdrant, and RocketMQ |
| FFmpeg | Callable from the terminal | Audio segmentation and keyframe extraction |
| Tesseract | Install `chi_sim` and `eng` | OCR for Chinese and English keyframes |
| curl | Callable from the terminal | Middleware health checks |
| yt-dlp | Optional | Only needed for parsing online video links |

First, confirm the commands are available:

```bash
java -version
node --version
docker compose version
ffmpeg -version
tesseract --version
curl --version
```

### 1. Prepare configuration

```bash
cp .env.example .env
```

Edit `.env` and configure at least the following:

| Setting | Description |
|---|---|
| `DB_USERNAME` / `MYSQL_APP_USER` | They should match in a fresh database |
| `DB_PASSWORD` / `MYSQL_ROOT_PASSWORD` | Replace the sample passwords; the root password is only used for database initialization |
| `REDIS_PASSWORD` / `MINIO_ACCESS_KEY` / `MINIO_SECRET_KEY` / `QDRANT_API_KEY` | Replace the sample values |
| `LLM_BASE_URL` / `LLM_API_KEY` / `LLM_MODEL` | Point to any OpenAI-compatible endpoint; the default model is `deepseek-ai/DeepSeek-V4-Flash` |
| `LLM_TIMEOUT_SECONDS` | Defaults to `300`; restart the backend after changing it |
| `YTDLP_COOKIES` / `YTDLP_COOKIES_FROM_BROWSER` | Optional: cookie file or browser name for online video sites that require a login session, such as Bilibili (mutually exclusive) |
| `VITE_DEV_PROXY_TARGET` / `VITE_API_BASE_URL` | Dev proxy target and API address for split frontend/backend deployments |

The legacy variable names `SILICONFLOW_API_KEY` and `SILICONFLOW_BASE_URL` remain compatible. Secrets live only in the local `.env`; do not commit them.

### 2. Start middleware

```bash
./scripts/dev-up.sh
```

The script checks commands and versions, validates the Compose configuration, and waits for MySQL, Redis, MinIO, Qdrant, and RocketMQ to start. Middleware listens only on `127.0.0.1` by default; for remote deployments, explicitly change `SERVER_ADDRESS` and configure a reverse proxy.

### 3. Start the backend

```bash
set -a
source .env
set +a

cd server
./mvnw spring-boot:run
```

The backend listens on `http://localhost:9090` by default and initializes the required tables at startup. In another terminal, confirm the service is available:

```bash
curl http://localhost:9090/health
```

A successful response:

```json
{"code":0,"message":"success","data":"UP"}
```

### 4. Start the frontend

```bash
set -a
source .env
set +a

cd client
npm ci
npm run dev
```

Open `http://localhost:5173` in a browser. In development, requests reach the backend through the Vite proxy by default; if the backend address differs, change `VITE_DEV_PROXY_TARGET`, and set `VITE_API_BASE_URL` only when the frontend and backend are deployed separately.

To view only the frontend Agent workbench, open `http://localhost:5173/?demo`. Demo mode uses built-in sample data and does not require the backend.

## FAQ

| Symptom | Fix |
|---|---|
| The backend cannot connect to MySQL or Redis | Run `docker compose --env-file .env ps`, confirm the services are healthy, and that the `.env` passwords match |
| The page reports that it cannot reach the backend | Visit `/health` first, then check `VITE_DEV_PROXY_TARGET` or `VITE_API_BASE_URL` |
| Video parsing reports a missing command | Confirm `ffmpeg` and `tesseract` run from the terminal; configure `FFMPEG_DIR` or `OCR_COMMAND` if needed |
| The AI API returns 401 or the model is unavailable | Check `LLM_API_KEY`, `LLM_BASE_URL`, and `LLM_MODEL`, switch to a model available to the account, and restart the backend |
| Maven reports `maven-default-http-blocker` | Run `./mvnw -s .mvn/central-settings.xml spring-boot:run` in the `server` directory |

Stop local middleware:

```bash
docker compose --env-file .env down
```

This command does not delete `mysql/data`, `redis/data`, `minio/data`, `qdrant/data`, or the RocketMQ named volumes. For a full reset, back up first, then use `docker compose --env-file .env down --volumes` and manually clean these data directories.

## Directory structure

```text
VidFlow/
├── client/              # Vue 3 workbench
├── server/              # Spring Boot API and Video Agent
├── rocketmq/            # Broker configuration
├── scripts/             # Local middleware startup scripts
├── docker-compose.yml   # Middleware orchestration
└── .env.example         # Local configuration template
```

## Acknowledgements

- [DOVideo-AI](https://github.com/Xiaoc7r/DOVideo-AI): an independent project whose early design and implementation were used as a reference and adapted for VidFlow.

## License

This project is open source under the [MIT License](LICENSE).
