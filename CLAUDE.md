# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## 项目概述

PaiSmart（派聪明）是一个企业级 AI 知识库管理系统，采用 RAG（检索增强生成）技术，提供智能文档处理和检索能力。核心技术栈包括 Spring Boot 3.4.2、Vue 3、Elasticsearch 8.10.0、Kafka、Redis 和 MySQL。

## 常用开发命令

### 后端 (Spring Boot)
```bash
# 启动应用
mvn spring-boot:run

# 指定配置文件启动
mvn spring-boot:run -Dspring-boot.run.profiles=dev

# 构建
mvn clean package

# 运行测试
mvn test

# 运行单个测试类
mvn test -Dtest=ParseServiceTest

# 运行单个测试方法
mvn test -Dtest=ParseServiceTest#testChineseChunking
```

### 前端 (Vue 3 + TypeScript)
```bash
cd frontend

# 安装依赖
pnpm install

# 开发服务器
pnpm dev

# 生产构建
pnpm build

# 类型检查
pnpm typecheck

# 代码检查
pnpm lint
```

### Docker 服务启动
```bash
cd docs && docker-compose up -d
```

## 核心架构

### 数据摄取流程（异步处理链路）

```
UploadController.merge (文件合并完成)
    ↓ Kafka 事务性发送
FileProcessingConsumer (消费任务)
    ↓ 下载文件流
ParseService.parseAndSave (Tika解析 + HanLP分词)
    ↓ 写入 MySQL document_vectors 表
VectorizationService.vectorize (调用 Embedding API)
    ↓ 批量写入 ES
ElasticsearchService.bulkIndex
```

**关键设计点：**
- `document_vectors` 表作为中间层，先写 MySQL 后写 ES，支持失败重试和补偿
- Kafka 事务前缀 `file-upload-tx-`，确保消息可靠投递
- 固定退避重试策略：3秒间隔，最多4次，失败后进入死信队列 `file-processing-dlt`

### ES 向量存储补偿方案

通过 `file_upload.vectorization_status` 字段标记文档向量化状态：
- `0` - 待处理
- `1` - 纯文本模式（解析完成，待向量化）
- `2` - 完全向量化
- `3` - 处理失败（超过最大重试次数）

**补偿服务 `VectorizationCompensationService`：**
- 定时任务（默认每小时）扫描 `vectorization_status=1` 的文件进行重试
- 支持配置：批次大小、最大重试次数、cron 表达式
- 重试字段：`retry_count`、`last_vectorization_attempt`、`vectorization_error`
- 超过最大重试次数（默认5次）自动标记为失败

配置项：
```yaml
vectorization:
  compensation:
    enabled: true
    batch-size: 10
    max-retry-count: 5
    cron: "0 0 * * * *"
```

### RAG 检索流程

```
WebSocket 连接 (ChatWebSocketHandler, JWT 验证)
    ↓
ChatHandler.processMessage
    ↓ 获取 Redis 会话历史
HybridSearchService.searchWithPermission
    ↓ EmbeddingClient 生成查询向量
    ↓ ES KNN 召回 + BM25 rescore + 权限过滤
DeepSeekClient.streamResponse (流式返回)
```

**混合检索策略：**
- KNN 向量召回：topK * 30 候选，**KNN 阶段即进行权限过滤**（避免召回全是无权限文档导致结果为空）
- BM25 重排序：关键词匹配加权
- 三层权限过滤（在 KNN filter 中）：用户本人 / 公开文档 / 组织层级标签

### 多租户权限模型

```
用户 (users.org_tags)
    ↓ 多对多
组织标签 (organization_tags，支持层级 parent_tag)
    ↓ 关联
文档 (file_upload.org_tag + is_public)
```

`OrgTagCacheService` 缓存用户有效标签到 Redis，检索时自动展开层级关系进行权限过滤。

### 多会话聊天架构

支持单用户多会话，会话数据双层存储（Redis 缓存 + MySQL 持久化）：

```
前端发起对话 (conversationId)
    ↓
ChatWebSocketHandler (JWT 验证)
    ↓
ChatHandler.processMessage
    ├── Redis 获取会话历史（优先）
    ├── MySQL 恢复历史（Redis 失效时）
    ↓
ConversationService.recordConversation (持久化)
    ↓ 异步
ChatHandler.generateTitle (首次对话生成标题)
```

**核心组件：**
- `ConversationService` - 会话管理服务，支持按用户/时间范围查询
- `ConversationRepository` - 会话数据访问，支持会话列表聚合查询
- `Conversation` 实体 - 含 `conversationId`、`title`、`question`、`answer`

**会话标题生成：**
- 首次对话时异步调用 AI 生成标题
- 通过 `countByConversationId` 判断是否首次对话

## 关键配置

### Elasticsearch 索引
- 索引名：`knowledge_base`
- 向量维度：2048 (dense_vector, cosine 相似度)
- 分词器：IK（需安装 IK 插件）
- 映射文件：`src/main/resources/es-mappings/knowledge_base.json`
- 自动初始化：`EsIndexInitializer` 启动时检查并创建

### Kafka 主题
- 文件处理：`spring.kafka.topic.file-processing`
- 死信队列：`spring.kafka.topic.dlt`

### 环境变量
```yaml
# AI 服务
ai.deepseek.api-key: DeepSeek API 密钥
ai.embedding.api-key: Embedding 服务密钥

# JWT
jwt.secret-key: JWT 签名密钥

# 文件解析
file.parsing.chunk-size: 子切片大小（默认 512）
file.parsing.parent-chunk-size: 父块大小（默认 1MB）
```

## 数据库表结构

| 表名 | 用途 |
|------|------|
| `users` | 用户账户，含 org_tags 多组织关联 |
| `organization_tags` | 组织标签层级结构 |
| `file_upload` | 文件元数据，含向量化状态追踪字段 |
| `chunk_info` | 分片上传临时记录 |
| `document_vectors` | 文本切片中间表，向量化补偿数据源 |
| `conversations` | 对话记录，支持多会话、标题、时间戳 |

**file_upload 向量化追踪字段：**
- `vectorization_status` - 状态码（0-3）
- `vectorized_count` / `total_chunk_count` - 进度追踪
- `retry_count` / `last_vectorization_attempt` - 重试信息
- `vectorization_error` - 错误信息（最长1024字符）

DDL 文件：`docs/databases/ddl.sql`

## 目录结构

### 后端核心路径
```
src/main/java/com/yizhaoqi/smartpai/
├── client/          # 外部 API 客户端 (DeepSeek, Embedding)
├── config/          # 配置类 (Kafka, ES, Security, WebSocket)
├── consumer/        # Kafka 消费者 (FileProcessingConsumer)
├── controller/      # REST 接口 (ChatController 含会话列表API)
├── handler/         # WebSocket 处理器 (ChatWebSocketHandler)
├── service/         # 业务逻辑
│   ├── ParseService.java                      # 文档解析 + HanLP 分词
│   ├── VectorizationService.java              # 向量化处理
│   ├── VectorizationCompensationService.java  # 向量化补偿定时任务
│   ├── HybridSearchService.java               # 混合检索（KNN+BM25）
│   ├── ChatHandler.java                       # RAG 对话处理
│   └── ConversationService.java               # 多会话管理
└── repository/      # 数据访问层 (含 ConversationRepository)
```

### 前端核心路径
```
frontend/src/
├── service/         # API 调用封装
├── store/           # Pinia 状态管理
├── views/           # 页面组件
└── components/      # 通用组件
```

## 调试技巧

### 查看 Kafka 死信队列
消费失败的消息会进入 `file-processing-dlt` 主题，可用于排查文件处理失败原因。

### ES 索引重建
如需重建索引，删除 `knowledge_base` 索引后重启服务，`EsIndexInitializer` 会自动创建。

### WebSocket 调试
ChatWebSocketHandler 支持 `stop` 指令中断响应，前端发送 `{"type":"stop"}` 即可。
