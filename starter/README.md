# Open Platform Starter

`com.yin:open-platform-starter` 是 Spring Boot 消费方的唯一入口。它聚合：

- `open-platform`、`open-platform-quickstart`、`open-platform-adapter`、`open-platform-server`；
- Spring Boot Web / WebFlux / Security / AOP / Actuator / JDBC；
- Spring AI OpenAI 客户端库、Redisson、MinIO、LangChain4j BGE/Elasticsearch；
- PDFBox、POI、Jsoup、Handlebars、Caffeine、Micrometer、OpenTelemetry 等平台常用运行依赖。

> 需要 **Java 21+**，不再需要 `--enable-preview`。平台已经移除对 `ScopedValue` / `StructuredTaskScope` 的依赖。

## 1. Maven 依赖

~~~xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>com.yin</groupId>
            <artifactId>open-platform-bom</artifactId>
            <version>0.1.0</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>

<dependencies>
    <dependency>
        <groupId>com.yin</groupId>
        <artifactId>open-platform-starter</artifactId>
    </dependency>
</dependencies>
~~~

BOM 管理所有平台模块及 Spring Boot / Spring Cloud / Spring AI 等基线版本；平台模块自身不写版本。
纯 Java 消费方可以使用 `com.yin:open-platform` +（可选）`com.yin:open-platform-quickstart`，由同一 BOM 管理版本。

### 从 GitHub Packages 拉取

`com.yin:*` 的发布制品托管在 GitHub Packages：`https://maven.pkg.github.com/whosayyy/open-platform`。
GitHub Packages 即使对公开包也要求认证，消费方需要在 `~/.m2/settings.xml` 配置带 `read:packages` 权限的 PAT：

~~~xml
<settings>
  <servers>
    <server>
      <id>github</id>
      <username>YOUR_GITHUB_USERNAME</username>
      <password>YOUR_GITHUB_TOKEN</password>
    </server>
  </servers>
</settings>
~~~

并在消费方 `pom.xml` 声明仓库（`id` 必须与 `settings.xml` 中的 `server.id` 一致）：

~~~xml
<repositories>
  <repository>
    <id>github</id>
    <url>https://maven.pkg.github.com/whosayyy/open-platform</url>
  </repository>
</repositories>
~~~

发布由 `v*` tag 触发 `.github/workflows/release.yml`：先跑全量验证，再发布到 GitHub Packages 并创建 GitHub Release。

## 2. 最小配置示例

完整示例见 [application-example.yml](application-example.yml)。

~~~yaml
spring:
  datasource:
    url: ${POSTGRES_URL:jdbc:postgresql://localhost:5432/open_platform}
    username: ${POSTGRES_USER:open_platform}
    password: ${POSTGRES_PASSWORD:}

ai:
  platform:
    model:
      enabled: true
      provider: deepseek
      base-url: ${DEEPSEEK_BASE_URL:https://api.deepseek.com}
      api-key: ${DEEPSEEK_API_KEY:}
      model: ${DEEPSEEK_MODEL:deepseek-flash}
    embedding:
      enabled: true
      provider: local-bge          # local-bge | openai-compatible
    vector-store:
      enabled: true
      type: pgvector               # pgvector | elasticsearch | none
      pgvector:
        table: ai_vector_store
    object-storage:
      enabled: false               # 需要时打开
    redis:
      enabled: false               # 需要时打开
~~~

`api-key`、`password`、`secret-key` 等字段没有默认值，也不应该写进版本库。推荐用环境变量或 Secret 注入：

- YAML 引用：`api-key: ${DEEPSEEK_API_KEY:}`；或
- Spring Boot relaxed binding：直接设置 `AI_PLATFORM_MODEL_API_KEY`、`AI_PLATFORM_REDIS_PASSWORD` 等环境变量；
- Kubernetes：通过 `spring.config.import=optional:configtree:/etc/secrets/` 挂载 Secret 文件后引用对应属性。

同目录的 `env.example` 给出了常用环境变量名。**不要把真实密钥提交到 Git。**

> Starter 会带入 `spring-boot-starter-jdbc` 和 PostgreSQL 驱动，因为 pgvector 复用应用的主数据源。
> 请提供 `spring.datasource.*`。如果暂不接数据库，可用
> `spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration`
> 并关闭 `ai.platform.vector-store.enabled` 或改用 elasticsearch。
> Starter 也带入了 Spring Security；应用需要提供自己的 `SecurityFilterChain`（否则使用 Spring Boot 默认安全配置）。

## 3. 连接属性

### 3.1 模型供应商 — `ai.platform.model.*`

| 属性 | 默认值 | 说明 |
| --- | --- | --- |
| `enabled` | `false` | 是否注册 Core `ModelClient`；默认关闭，避免没有 key 时误发请求 |
| `provider` | `deepseek` | 元数据标识；DeepSeek/OpenAI 均使用 OpenAI-compatible 协议 |
| `base-url` | `https://api.deepseek.com` | 也可写 `.../v1` 或完整 `.../chat/completions` |
| `api-key` | 空（Secret） | 从环境变量/Secret 注入；本平台不会写入日志 |
| `model` | `deepseek-flash` | 请求可通过 `ModelOptions.model` 覆盖 |
| `connect-timeout` | `10s` | HTTP 连接超时 |
| `request-timeout` | `90s` | 单次请求超时 |
| `max-retries` | `1` | 对 408/429/5xx/IO 超时进行重试的次数；0 表示不重试 |

这个 `ModelClient` 直接返回 `toolCalls` 给 Core AgentRuntime，由 ReAct/Plan 执行工具并回填 `role=tool`；不会像旧 Gateway 适配器那样在模型适配器内部执行工具。

`ModelRequest.toolDefinitions()` 中的工具 schema 会原样发送给模型。相关实现位于
`com.yin.ai.platform.adapter.model.OpenAiCompatibleModelClient`。

> 如果应用自己提供 `ModelClient` Bean，starter 的该 Bean 会退让（`@ConditionalOnMissingBean`）。

### 3.2 Embedding — `ai.platform.embedding.*`

| 属性 | 默认值 | 说明 |
| --- | --- | --- |
| `enabled` | `true` | 是否注册 `EmbeddingModel` |
| `provider` | `local-bge` | `local-bge`（本地 ONNX，512 维，无需 API key）或 `openai-compatible` |
| `api-url` | 空 | `openai-compatible` 的完整 `/embeddings` 地址，或 `/v1` 基址 |
| `api-key` | 空（Secret） | 兼容服务需要时注入；本地服务可空 |
| `model` | 空 | `openai-compatible` 必填 |
| `dimension` | `512` | 期望维度；默认 512 对应 BGE-small-zh，切换模型时必须改 |
| `connect-timeout` | `10s` | 连接超时 |
| `request-timeout` | `60s` | 请求超时 |

使用外部 Embedding 时示例：

~~~yaml
ai:
  platform:
    embedding:
      provider: openai-compatible
      api-url: ${EMBEDDING_API_URL:https://example.com/v1/embeddings}
      api-key: ${EMBEDDING_API_KEY:}
      model: ${EMBEDDING_MODEL:text-embedding-v3}
      dimension: ${EMBEDDING_DIMENSION:1536}
~~~

### 3.3 向量库 — `ai.platform.vector-store.*`

| 属性 | 默认值 | 说明 |
| --- | --- | --- |
| `enabled` | `true` | 是否注册 `EmbeddingStore` |
| `type` | `pgvector` | `pgvector`、`elasticsearch` 或 `none` |
| `pgvector.table` | `ai_vector_store` | 必须是 `[A-Za-z_][A-Za-z0-9_]*` 或 `schema.table` |
| `pgvector.initialize-schema` | `true` | 首次使用时创建表；受限数据库角色可关闭后手工建表 |
| `pgvector.create-extension` | `true` | 首次使用时执行 `CREATE EXTENSION IF NOT EXISTS vector`；DBA 已安装时可关闭 |
| `elasticsearch.hosts` | `localhost:9200` | 逗号分隔的主机列表 |
| `elasticsearch.username` | `elastic` | Basic Auth 用户名（仅配置密码时使用） |
| `elasticsearch.password` | 空（Secret） | 从环境变量/Secret 注入 |
| `elasticsearch.index` | `open-platform-vectors` | 向量索引名 |
| `elasticsearch.insecure` | `false` | 仅开发环境跳过 TLS 校验 |

**pgvector** 复用 `spring.datasource.*` 配置的主 PostgreSQL DataSource，不另建连接池。首次调用时会：

1. `CREATE EXTENSION IF NOT EXISTS vector`（默认开启）；
2. 创建 `id / embedding vector / text / metadata jsonb / created_at` 表；
3. 检索使用余弦相似度 `1 - (embedding <=> query)`，返回真实 score。

生产环境建议在向量维度稳定后为 `embedding` 建 HNSW 或 IVFFlat 索引；Starter 不会自动建索引。
未安装 pgvector 扩展时，会抛出包含安装/授权提示的 `IllegalStateException`。metadata filter 目前不支持。
**不要在同一个应用里同时启用本 Starter 的 vector-store 和 Platform 自带的 `LangChain4jRAGConfig` 自动配置，**
否则会有两个 `EmbeddingStore`/`EmbeddingModel` 定义；平台配置本身已使用 `@ConditionalOnMissingBean`，但请选择一种装配方式。

**Elasticsearch** 使用 `ElasticsearchEmbeddingStore`；如启用 TLS 跳过校验，仅限开发环境。ES 的审计/BM25 等其它
平台组件仍按各自配置装配，本 Starter 只负责向量存储这一层。

### 3.4 对象存储 — `ai.platform.object-storage.*`

| 属性 | 默认值 | 说明 |
| --- | --- | --- |
| `enabled` | `false` | 是否注册 `MinioClient` |
| `endpoint` | 空 | 如 `http://localhost:9000`，启用时必填 |
| `access-key` | 空（Secret） | 启用时必填；建议注入 |
| `secret-key` | 空（Secret） | 启用时必填；禁止提交 |
| `bucket` | `open-platform` | 默认桶；Starter 不自动建桶 |
| `region` | 空 | 留空使用 MinIO 默认/自动区域 |

启用后自动配置 `io.minio.MinioClient` Bean。可通过它执行上传、下载、删除和预签名 URL。
**Starter 不会自动创建 bucket**；请在部署或首次管理操作中创建。

### 3.5 Redis — `ai.platform.redis.*`

| 属性 | 默认值 | 说明 |
| --- | --- | --- |
| `enabled` | `false` | 是否注册 `RedissonClient` |
| `url` | 空 | 如 `redis://:password@host:6379/0` 或 `rediss://...`；设置后优先于 host/port |
| `host` | `localhost` | 主机 |
| `port` | `6379` | 端口 |
| `username` | 空 | 可选 ACL 用户 |
| `password` | 空（Secret） | 从环境变量/Secret 注入 |
| `database` | `0` | 数据库编号 |
| `ssl` | `false` | 用 `rediss://` 连接 |
| `client-name` | `open-platform` | Redisson 客户端名 |
| `timeout` | `3s` | 命令超时 |
| `connect-timeout` | `10s` | 连接超时 |

启用后自动配置 `RedissonClient`。要让 Agent 运行状态和检查点存入 Redis，再显式设置：

~~~yaml
ai:
  platform:
    agent-state-store:
      type: redis
      redis-key-prefix: ai:core:agent:
~~~

不配置或没有 `RedissonClient` 时，Agent 使用内存运行状态；适合开发和测试。
Starter 只引入 Redisson 库，不引入 Redisson Spring Boot Starter 的自动配置；应用已有 `RedissonClient` 时本自动配置退让。

## 4. 最小使用

~~~java
@Autowired
AgentRuntime agentRuntime;

AgentResult result = agentRuntime.execute(
        AgentRequest.of("总结这节课的重点", "user-1", "session-1", null));
System.out.println(result.output());
~~~

`enabled=true` 且提供了模型 key 时，Starter 会创建 Core `ModelClient`；`open-platform-server` 的自动配置会继续创建
`AgentRuntime`，并把客户端注册到 `quickstart` 的 `ModelClients`，因此下面的门面也可用：

~~~java
Result result = Agent.of("课程辅导").prompt("...").tools(toolRegistry).build().run(input);
~~~

## 5. 自动配置范围与覆盖

Starter 自动注册：

- Core `ToolRegistry`、`AgentCheckpointStore`、`AgentRunStore`、`AgentRuntime` 等已有 `server` 自动配置；
- `ModelClient`（`ai.platform.model.enabled=true`）；
- `EmbeddingModel` 与 `EmbeddingStore`；
- `MinioClient`（启用时）；
- `RedissonClient`（启用时；并让 `ai.platform.agent-state-store.type=redis` 可用）。

所有 Bean 都是 `@ConditionalOnMissingBean`，应用可注入自己的实现覆盖。历史 Gateway 过滤器链、
`UnifiedAgentRuntime` / legacy 兼容层没有在本 Starter 中全量自动装配；Core AgentRuntime + quickstart 是默认推荐路径。

## 6. 安全提示

- 所有密钥字段没有默认值；不要将 `application.yml` 或 `.env` 中的真实密钥提交到仓库。
- 生产环境使用环境变量、Kubernetes Secret、Vault 等 Secret 源；配置一旦进入日志/异常请立即轮换。
- `elasticsearch.insecure=true` 只用于开发。
- 激活 Starter 的 Web/Actuator 前请配置应用自己的 Spring Security `SecurityFilterChain`；限制 Actuator 暴露面。
- pgvector 表名会经过严格标识符校验；不要让用户输入直接拼入表名或 SQL。
