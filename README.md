# VidFlow

> 面向长视频内容理解的 Video Agent：将视频解析为带时间戳证据的结构化知识，并支持继续追问。

<p align="center">
  <a href="README.en.md">English</a> | <a href="README.md">简体中文</a>
</p>

<p align="center">
  <a href="server/pom.xml"><img src="https://img.shields.io/badge/Java-21-ED8B00?style=flat-square" alt="Java 21"></a>
  <a href="server/pom.xml"><img src="https://img.shields.io/badge/Spring_Boot-3.5.9-6DB33F?style=flat-square" alt="Spring Boot 3.5.9"></a>
  <a href="client/package.json"><img src="https://img.shields.io/badge/Vue-3-42B883?style=flat-square&amp;logo=vue.js&amp;logoColor=ffffff" alt="Vue 3"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-3DA639?style=flat-square" alt="MIT License"></a>
</p>

<p align="center">
  <a href="#项目预览">项目预览</a> ·
  <a href="#核心功能">核心功能</a> ·
  <a href="#本地运行">本地运行</a> ·
  <a href="#常见问题">常见问题</a>
</p>

## 简介

VidFlow 是一个长视频解析与智能总结平台。用户上传视频并填写分析目标后，系统异步完成语音识别、画面文字提取、关键帧抽取和时序上下文构建，再由 Agent 生成结论、证据、计划与质量评估。

工作台支持手动选择分析模式或让 Agent 自动判断，并可在同一视频上继续追问。前端提供独立的 Demo 模式，可直接查看示例数据。

## 项目预览

**视频工作台**

<img src="assets/readme/workbench.png" width="1100" alt="VidFlow 视频工作台">

**Agent 分析结果**

<img src="assets/readme/agent-analysis.png" width="1100" alt="VidFlow Agent 分析结果">

<details>
<summary>更多界面截图</summary>

**登录与注册**

<img src="assets/readme/login.png" width="960" alt="VidFlow 登录与注册" loading="lazy">

**Agent 目标输入**

<img src="assets/readme/agent-input.png" width="960" alt="VidFlow Agent 目标输入" loading="lazy">

**分析结果与追问**

<img src="assets/readme/followup.png" width="960" alt="VidFlow 分析结果与追问" loading="lazy">

</details>

## 核心功能

| 能力 | 说明 |
|---|---|
| 分片上传与异步任务 | 前端按 5 MB 分片，Redis 记录已完成分片，MinIO 保存合并视频；RocketMQ 将耗时解析移出请求线程，提交后返回任务 ID |
| 时序多模态 VideoContext | FFmpeg 按 60 秒切分音频，结合场景检测与 30 秒保底采样抽取关键帧；ASR、OCR 并行处理并融合为统一 `VideoSegment` |
| 有证据约束的 AgentLoop | Planner 拆解目标，Executor 生成结构化结果，Critic 检查目标覆盖、结构完整性与时间戳证据；不通过时定向补充检索 |
| 长视频混合检索 | 每 5 分钟生成片段摘要、关键词与 Embedding，结合关键词匹配和 Qdrant 语义召回选择 TopK 原始证据 |
| 断点恢复与可观测性 | MySQL 保存 Checkpoint 真源，Redis 作为热缓存；SSE 推送任务阶段，失败任务进入独立主题与台账并支持重投 |

### 分析模式

| 模式 | 主要产物 |
|---|---|
| 通用 | 结论与建议 |
| 学习 | 大纲、自测题与易错点 |
| 审查 | 逻辑漏洞与存疑结论 |
| 创作 | 爆点、标题与口播脚本 |

AgentLoop 默认最多执行两轮，通过轮次、时长与 Token 预算约束调用成本。Qdrant 或 Embedding 不可用时，检索会退化到本地关键词与已有向量排序。

### VideoContext 示例

```text
[02:00 - 03:00]
ASR      接下来讲解二叉树的前序遍历
OCR      前序遍历：根节点、左子树、右子树
Evidence frame_000125.jpg
```

## 系统流程

```mermaid
sequenceDiagram
    autonumber
    actor User as 用户
    participant Web as Vue 工作台
    participant API as Spring Boot API
    participant MQ as RocketMQ
    participant Worker as 分析消费者
    participant Context as VideoContext
    participant Search as Qdrant 检索
    participant Agent as AgentLoop
    participant State as MySQL + Redis

    User->>Web: 上传视频并填写分析目标
    Web->>API: 分片上传与合并
    API->>MQ: 投递视频分析任务
    API-->>Web: 返回 202 Accepted
    MQ->>Worker: 异步消费
    Worker->>State: 查询幂等结果与 Checkpoint

    alt 已存在可恢复结果
        State-->>Worker: 返回最近成功阶段
    else 首次解析
        par 语音分支
            Worker->>Context: FFmpeg 分段 + ASR
        and 视觉分支
            Worker->>Context: 关键帧抽取 + OCR
        end
        Context->>State: 保存时序多模态上下文
    end

    Worker->>Search: 摘要、关键词与 Embedding 混合检索
    Search-->>Agent: 返回相关原始证据
    loop Critic 未通过且未达到两轮
        Agent->>Agent: Planner -> Executor -> Critic
        Agent->>Search: 按反馈定向补充证据
    end
    Agent->>State: 保存结构化结果与 Checkpoint
    Worker-->>Web: SSE 推送阶段与最终结果
    Web-->>User: 展示结论、证据与后续追问
```

## 技术栈

| 层次 | 技术 | 用途 |
|---|---|---|
| Web | Vue 3、Vite、SSE、Marked | 上传、Agent 工作台、实时进度与 Markdown 展示 |
| API | Java 21、Spring Boot 3.5.9、Undertow、MyBatis-Plus | 鉴权、媒体管理、任务编排与 REST API |
| 异步与缓存 | RocketMQ 5.3.4、Redis 7.4、Redisson | 异步削峰、状态缓存、限流、锁与消费幂等 |
| 数据与存储 | MySQL 8、MinIO、Qdrant | 业务数据、视频对象、Checkpoint 与向量检索 |
| 视频与 AI | FFmpeg、Tesseract、LangChain4j、DeepSeek、TeleSpeechASR、BGE-M3 | 音视频处理、多模态解析、Agent 推理与 Embedding |
| 部署 | Docker Compose | 本地中间件编排 |

## 本地运行

以下命令以 Bash 为例；Windows 可使用 Git Bash 执行。

### 环境要求

| 组件 | 要求 | 说明 |
|---|---|---|
| JDK | 21+ | 后端运行环境 |
| Node.js | 22+ | Vue 与 Vite 构建环境 |
| Docker | Compose v2 | 启动 MySQL、Redis、MinIO、Qdrant 与 RocketMQ |
| FFmpeg | 可在终端调用 | 音频切分与关键帧抽取 |
| Tesseract | 安装 `chi_sim` 与 `eng` | 中英文关键帧 OCR |
| curl | 可在终端调用 | 中间件健康检查 |
| yt-dlp | 可选 | 仅解析在线视频链接时需要 |

先确认命令均可用：

```bash
java -version
node --version
docker compose version
ffmpeg -version
tesseract --version
curl --version
```

### 1. 准备配置

```bash
cp .env.example .env
```

编辑 `.env`，至少完成以下配置：

| 配置 | 说明 |
|---|---|
| `DB_USERNAME` / `MYSQL_APP_USER` | 全新数据库中两者应保持一致 |
| `DB_PASSWORD` / `MYSQL_ROOT_PASSWORD` | 替换示例密码；根密码仅供数据库初始化 |
| `REDIS_PASSWORD` / `MINIO_ACCESS_KEY` / `MINIO_SECRET_KEY` / `QDRANT_API_KEY` | 替换示例值 |
| `LLM_BASE_URL` / `LLM_API_KEY` / `LLM_MODEL` | 指向任意 OpenAI 兼容端点；默认模型为 `deepseek-ai/DeepSeek-V4-Flash` |
| `LLM_TIMEOUT_SECONDS` | 默认 `300`，修改后需重启后端 |
| `YTDLP_COOKIES` / `YTDLP_COOKIES_FROM_BROWSER` | 可选：解析 B 站等需要登录态的在线视频时提供 cookie 文件或浏览器名，二者互斥 |
| `VITE_DEV_PROXY_TARGET` / `VITE_API_BASE_URL` | 开发代理目标与前后端分离部署时的 API 地址 |

旧变量名 `SILICONFLOW_API_KEY` 与 `SILICONFLOW_BASE_URL` 仍兼容。密钥只保存在本地 `.env`，不要提交到仓库。

### 2. 启动中间件

```bash
./scripts/dev-up.sh
```

脚本会检查命令与版本、校验 Compose 配置，并等待 MySQL、Redis、MinIO、Qdrant 和 RocketMQ 启动。中间件默认只监听 `127.0.0.1`；远程部署时需显式修改 `SERVER_ADDRESS` 并配置反向代理。

### 3. 启动后端

```bash
set -a
source .env
set +a

cd server
./mvnw spring-boot:run
```

后端默认地址为 `http://localhost:9090`，启动时会初始化项目所需数据表。另开终端确认服务可用：

```bash
curl http://localhost:9090/health
```

成功时返回：

```json
{"code":0,"message":"success","data":"UP"}
```

### 4. 启动前端

```bash
set -a
source .env
set +a

cd client
npm ci
npm run dev
```

浏览器访问 `http://localhost:5173`。开发环境默认通过 Vite 代理访问后端；后端地址不同时修改 `VITE_DEV_PROXY_TARGET`，前后端分开部署时再设置 `VITE_API_BASE_URL`。

只查看前端 Agent 工作台时，可打开 `http://localhost:5173/?demo`。Demo 模式使用内置示例数据，不依赖后端服务。

## 常见问题

| 现象 | 处理方式 |
|---|---|
| 后端无法连接 MySQL 或 Redis | 运行 `docker compose --env-file .env ps`，确认服务健康且 `.env` 密码一致 |
| 页面提示无法连接后端 | 先访问 `/health`，再检查 `VITE_DEV_PROXY_TARGET` 或 `VITE_API_BASE_URL` |
| 视频解析提示命令不存在 | 确认 `ffmpeg`、`tesseract` 可在终端执行，必要时配置 `FFMPEG_DIR`、`OCR_COMMAND` |
| AI 接口返回 401 或模型不可用 | 检查 `LLM_API_KEY`、`LLM_BASE_URL` 与 `LLM_MODEL`，更换为账号可用模型后重启后端 |
| Maven 提示 `maven-default-http-blocker` | 在 `server` 目录执行 `./mvnw -s .mvn/central-settings.xml spring-boot:run` |

停止本地中间件：

```bash
docker compose --env-file .env down
```

该命令不会删除 `mysql/data`、`redis/data`、`minio/data`、`qdrant/data` 或 RocketMQ 命名卷。需要完全重置时请先备份，再使用 `docker compose --env-file .env down --volumes` 并手动清理这些数据目录。

## 目录结构

```text
VidFlow/
├── client/              # Vue 3 工作台
├── server/              # Spring Boot API 与 Video Agent
├── rocketmq/            # Broker 配置
├── scripts/             # 本地中间件启动脚本
├── docker-compose.yml   # 中间件编排
└── .env.example         # 本地配置模板
```

## 致谢

- [DOVideo-AI](https://github.com/Xiaoc7r/DOVideo-AI)：本项目早期设计与实现参考并改编自该项目，目前正在进行二开重构中......

## 许可证

本项目基于 [MIT License](LICENSE) 开源。
