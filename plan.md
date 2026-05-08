# PaiSmart Agent 架构升级方案

> 最后更新：2026-04-30

---

## 目标

将 PaiSmart 从传统的 RAG 知识库系统转型为 Agent 驱动的可扩展 AI 平台：

- 用户可配置模型提供商（OpenAI、Anthropic 端点）
- Agent 模板支持独立的系统提示词和生成参数
- 会话按 Agent 进行组织（Cherry Studio 模式）
- 知识库搜索作为 Agent 工具（由模型决定何时调用）
- 可扩展的工具框架（第一阶段仅支持 knowledge_search）

## 架构变更

```
变更前：
  用户 → WebSocket → ChatHandler → [始终搜索] → DeepSeekClient → 响应

变更后：
  用户 → WebSocket → ChatSessionService → AgentExecutor → AiClient（多提供商）
                                               ↓（模型决定）
                                           ToolRouter → KnowledgeSearchTool / ...
                                               ↓（工具结果回传给 LLM）
                                           AiClient → 最终响应

数据模型：
  用户 → ModelProvider（自定义模型配置）
  用户 → Agent（多个 Agent 模板）
  Agent → Conversation → ConversationMessage（完整消息链）

前端布局（Cherry Studio 风格）：
  Agent 图标栏 (60px) | 会话列表 (260px) | 聊天区域 (flex-1)
```

## 关键设计决策

1. **AiClient 返回 `Flux<AiStreamEvent>`** — 不使用回调。统一的事件模型。
2. **AgentExecutor 使用 ReAct while 循环** — 简单清晰的 while loop 控制 Agent 决策流，每轮 LLM 调用内部仍用 Flux 消费流式事件。
3. **删除 ChatHandler，由 ChatSessionService 替代** — ChatSessionService / AgentExecutor / ConversationMemoryService / WebSocketPublisher。
4. **会话双表策略** — 保留 `conversations` 用于摘要功能；新增 `conversation_messages` 用于完整消息链。
5. **系统级默认 Agent** — 用户可复制并自定义。管理员可编辑系统默认 Agent。
6. **工具统一管理** — knowledge_search 作为普通工具，启用/禁用由 `enabledTools` 列表控制，无特殊 RAG 模式。
7. **WebSocket 协议版本化** — 统一的事件封装，带 `runId`。
8. **API Key 加密** — 使用 AES-256-GCM 加密，每条记录独立 IV，KEK 来自环境变量。
9. **工具执行安全性** — 最大轮次限制、超时控制、结果长度限制、参数模式验证、白名单机制。

---

## 细节文件索引

| 文件 | 内容 |
|------|------|
| [plan-architecture.md](plan-architecture.md) | 架构设计（AI 客户端层、Agent 执行层、WebSocket 层） |
| [plan-database.md](plan-database.md) | 数据库 DDL（model_providers、agents、conversation_messages） |
| [plan-phase1.md](plan-phase1.md) | 第一阶段实现：AI 客户端抽象层 |
| [plan-phase2.md](plan-phase2.md) | 第二阶段实现：数据模型与 CRUD |
| [plan-phase3.md](plan-phase3.md) | 第三阶段实现：工具调用架构（AgentExecutor、ToolRegistry） |
| [plan-phase4.md](plan-phase4.md) | 第四阶段实现：前端重构（三栏布局、Store 变更） |
| [plan-rest-api.md](plan-rest-api.md) | REST API 参考 |
| [plan-websocket.md](plan-websocket.md) | WebSocket 协议参考 |

---

## 进度追踪

### 第一阶段：AI 客户端抽象层

| # | 任务 | 状态 |
|---|------|------|
| 1.1 | 创建 `AiStreamEvent` 密封接口 | ✅ 完成 |
| 1.2 | 创建 `AiClient` 接口 | ✅ 完成 |
| 1.3 | 创建 `AiChatRequest`、`GenerationParams`、`ToolDefinition`、`ToolCallRequest` | ✅ 完成 |
| 1.4 | 实现 `OpenAiClient`（tool_calls 多 index 解析 + 流式 SSE） | ✅ 完成 |
| 1.5 | 实现 `AnthropicClient`（SSE 事件状态机） | ✅ 完成 |
| 1.6 | 实现 `AiClientFactory`（带缓存的客户端创建） | ✅ 完成 |
| 1.7 | 删除 `DeepSeekClient`，系统默认 Provider 走 `OpenAiClient` | ✅ 完成 |
| 1.8 | 验证：OpenAI 端点流式传输正常工作 | ⬜ 待办 |
| 1.9 | 验证：Anthropic 端点流式传输正常工作 | ⬜ 待办 |

### 第二阶段：数据模型与 CRUD

| # | 任务 | 状态 |
|---|------|------|
| 2.1 | 创建 `model_providers` 表的 DDL | ✅ 完成 |
| 2.2 | 创建 `agents` 表的 DDL | ✅ 完成 |
| 2.3 | 创建 `conversation_messages` 表的 DDL | ✅ 完成 |
| 2.4 | ALTER `conversations` 表新增 `agent_id` | ✅ 完成 |
| 2.5 | 创建 `CryptoService`（AES-256-GCM） | ✅ 完成 |
| 2.6 | 创建 `ModelProvider` 实体 | ✅ 完成 |
| 2.7 | 创建 `Agent` 实体 | ✅ 完成 |
| 2.8 | 创建 `ConversationMessage` 实体 | ✅ 完成 |
| 2.9 | 创建 `ModelProviderRepository` | ✅ 完成 |
| 2.10 | 创建 `AgentRepository` | ✅ 完成 |
| 2.11 | 创建 `ConversationMessageRepository` | ✅ 完成 |
| 2.12 | 创建 `ModelProviderService`（CRUD + 连接测试） | ✅ 完成 |
| 2.13 | 创建 `AgentService`（CRUD + 默认 Agent + 解析客户端） | ✅ 完成 |
| 2.14 | 创建 `ModelProviderController`（REST API） | ✅ 完成 |
| 2.15 | 创建 `AgentController`（REST API） | ✅ 完成 |
| 2.16 | 修改 `Conversation` 实体（新增 agent_id） | ✅ 完成 |
| 2.17 | 修改 `ConversationRepository`（新增 Agent 过滤查询） | ✅ 完成 |
| 2.18 | 修改 `SecurityConfig`（允许新端点） | ✅ 完成 |
| 2.19 | 在 `AdminUserInitializer` 中新增默认系统 Agent 初始化 | ✅ 完成 |
| 2.20 | 验证：CRUD API 端到端工作正常 | ⬜ 待办 |

### 第三阶段：工具调用架构

| # | 任务 | 状态 |
|---|------|------|
| 3.1 | 创建 `ToolProvider` SPI 接口（source、getAvailableTools、execute） | ✅ 完成 |
| 3.2 | 创建 `AgentTool` 接口（内置工具） | ✅ 完成 |
| 3.3 | 创建 `ToolExecutionContext` | ✅ 完成 |
| 3.4 | 实现 `BuiltinToolProvider`（聚合 @Component AgentTool Bean） | ✅ 完成 |
| 3.5 | 创建 `ToolRegistry`（聚合所有 ToolProvider，统一路由） | ✅ 完成 |
| 3.6 | 实现 `KnowledgeSearchTool` | ✅ 完成 |
| 3.7 | 创建 `AgentEvent` 密封接口 | ✅ 完成 |
| 3.8 | 实现 `AgentExecutor`（ReAct while 循环 + RoundAggregator） | ✅ 完成 |
| 3.9 | 实现 `ConversationMemoryService`（Redis + MySQL，延迟迁移） | ✅ 完成 |
| 3.10 | 实现 `WebSocketPublisher`（线程安全发送器） | ✅ 完成 |
| 3.11 | 实现 `ChatSessionService`（入口，AgentRunHandle 管理） | ✅ 完成 |
| 3.12 | 删除 `ChatHandler`，由 `ChatSessionService` 完全替代 | ✅ 完成 |
| 3.14 | 修改 `ChatWebSocketHandler`（提取 agentId、runId、AgentRunHandle） | ✅ 完成 |
| 3.15 | 实现 RoundAggregator（流式事件聚合为 RoundResult） | ✅ 完成 |
| 3.16 | 创建 `GET /api/v1/tools` 端点 | ✅ 完成 |
| 3.17 | 修改 `GET /api/v1/conversations` 以支持 agentId 过滤 | ✅ 完成 |
| 3.18 | 创建 `GET /api/v1/conversations/{id}/messages` 端点 | ✅ 完成 |
| 3.19 | 创建 `POST /api/v1/chat/runs/{runId}/stop` 端点 | ✅ 完成 |
| 3.20 | 验证：Agent 配置 knowledge_search 工具，模型自主决定是否调用 | ⬜ 待办 |
| 3.21 | 验证：多轮工具调用和 MAX_ITERATIONS 限制 | ⬜ 待办 |
| 3.22 | 验证：流中途停止/取消 | ⬜ 待办 |

### 第四阶段：前端重构

| # | 任务 | 状态 |
|---|------|------|
| 4.1 | 新增 Agent、ModelProvider、ToolCallEvent 的 TypeScript 类型定义 | ✅ 完成 |
| 4.2 | 创建 Agent Store | ✅ 完成 |
| 4.3 | 创建 `agent-icon-bar.vue`（左侧 Agent 图标列） | ✅ 完成 |
| 4.4 | 修改 `chat/index.vue`（三栏布局） | ✅ 完成 |
| 4.5 | 修改 `conversation-sidebar.vue`（Agent 信息头部，按 Agent 过滤） | ✅ 完成 |
| 4.6 | 修改 `chat-message.vue`（工具调用可折叠展示） | ✅ 完成 |
| 4.7 | 修改 `input-box.vue`（发送 agentId，处理新 WS 事件） | ✅ 完成 |
| 4.8 | 修改 Chat Store（agentId、runId、工具事件、新 WS 协议） | ✅ 完成 |
| 4.9 | 创建 `agent-form-drawer.vue`（Agent 创建/编辑表单） | ✅ 完成 |
| 4.10 | 创建 `model-providers.vue`（提供商管理页面） | ✅ 完成 |
| 4.11 | 新增 settings/model-providers 路由 | ✅ 完成 |
| 4.12 | 验证：完整流程 — Agent 切换 → 新建聊天 → 工具调用展示 | ⬜ 待办 |
| 4.13 | 验证：模型提供商 CRUD + UI 中测试连接 | ⬜ 待办 |
| 4.14 | 验证：Agent CRUD + UI 中复制功能 | ⬜ 待办 |

### 第五阶段：会话数据模型重构（解耦 + 去冗余）

#### 背景

当前聊天记录存在严重的耦合和冗余问题：

1. **双表存同一份数据**：`conversations` 表（question + answer 一问一答压成一行）和 `conversation_messages` 表（role-based 消息模型）存储了相同对话的两份副本。每次 Agent 回复完成时，`AgentExecutor` 同时调用 `saveAssistantMessage()` + `saveSummaryConversation()`，写两遍。
2. **title 行级冗余**：`conversations` 表的 `title` 字段在同一个 conversationId 的**每一行**都重复存储，查会话列表时需要 `GROUP BY conversationId, title` 去重。
3. **两套并行体系**：老的 `ConversationController` 从 Redis 读原始聊天记录；新的 `AgentConversationController` 从 `conversation_messages` 读。`ChatController.getConversationList()` 和 `AgentConversationController.listConversations()` 功能重叠。
4. **缺少会话级管理能力**：没有重命名、删除会话的接口，因为不存在独立的会话实体。

#### 目标数据模型

```
变更前：
  conversations 表（每轮对话一行，title 重复存储，question + answer 冗余）
  conversation_messages 表（完整消息链）
  → 同一对话存两遍，title 在 N 行中重复

变更后：
  chat_sessions 表（每个会话一行）── 一对多 ──▶ conversation_messages 表（完整消息链）
  → 会话元信息只存一份，消息只存一份
```

`chat_sessions` 表结构：

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT (PK, AUTO_INCREMENT) | 主键 |
| conversation_id | VARCHAR(36), UNIQUE | 会话 UUID |
| user_id | BIGINT, NOT NULL, FK → users.id | 所属用户 |
| agent_id | BIGINT | 关联 Agent |
| title | VARCHAR(255) | 会话标题（只存一份） |
| created_at | DATETIME | 创建时间 |
| updated_at | DATETIME | 最后更新时间 |

#### 任务分解

##### 5.1 数据库 & 实体层

| # | 任务 | 涉及文件 | 状态 |
|---|------|---------|------|
| 5.1.1 | 创建 `ChatSession` 实体 | `model/ChatSession.java`（新建） | ✅ 完成 |
| 5.1.2 | 创建 `ChatSessionRepository` | `repository/ChatSessionRepository.java`（新建） | ✅ 完成 |
| 5.1.3 | 数据迁移：从 `conversations` 表中提取不重复的会话记录写入 `chat_sessions` | SQL 迁移脚本 | ⬜ 待办 |

##### 5.2 Service 层重构

| # | 任务 | 涉及文件 | 说明 | 状态 |
|---|------|---------|------|------|
| 5.2.1 | 会话 CRUD 整合到 `ConversationService`，老 `ChatSessionService` 重命名为 `ChatExecutionService` | `service/ConversationService.java`、`service/ChatExecutionService.java` | 提供：重命名、删除、按用户/Agent 查列表 | ✅ 完成 |
| 5.2.2 | 重构 `ConversationMemoryService.saveSummaryConversation()` → `ensureChatSession()` | `service/ConversationMemoryService.java` | 不再往 `conversations` 表写摘要，改为创建/更新 `chat_sessions` 记录 | ✅ 完成 |
| 5.2.3 | 重构 `ConversationMemoryService.resolveConversationTitle()` → `generateTitle()` | `service/ConversationMemoryService.java` | 简化为纯标题生成，不再查老表 | ✅ 完成 |
| 5.2.4 | 重构 `ConversationService` 会话列表查询 | `service/ConversationService.java` | `getUserConversationList()` 改为从 `chat_sessions` 查询，去掉 `GROUP BY` | ✅ 完成 |
| 5.2.5 | 删除 `ConversationService.recordConversation()` 及老方法 | `service/ConversationService.java` | 老的一问一答记录、管理员查询方法已全部删除 | ✅ 完成 |

##### 5.3 Controller 层清理

| # | 任务 | 涉及文件 | 说明 | 状态 |
|---|------|---------|------|------|
| 5.3.1 | 合并会话列表接口到 `AgentConversationController` | `controller/AgentConversationController.java`、`controller/ChatController.java` | 删除 `ChatController.getConversationList()`，统一用 `GET /api/v1/conversations` | ✅ 完成 |
| 5.3.2 | 新增重命名接口 `PATCH /api/v1/conversations/{conversationId}/title` | `controller/AgentConversationController.java` | 仅更新 `chat_sessions` 一行 | ✅ 完成 |
| 5.3.3 | 新增删除会话接口 `DELETE /api/v1/conversations/{conversationId}` | `controller/AgentConversationController.java` | 删除 `chat_sessions` + 关联的 `conversation_messages` | ✅ 完成 |
| 5.3.4 | 删除 `ConversationController` | `controller/ConversationController.java` | 老的 Redis 对话历史查询已删除 | ✅ 完成 |

##### 5.4 废弃老表

| # | 任务 | 涉及文件 | 说明 | 状态 |
|---|------|---------|------|------|
| 5.4.1 | 删除 `Conversation` 实体 | `model/Conversation.java` | 已删除 | ✅ 完成 |
| 5.4.2 | 删除 `ConversationRepository` | `repository/ConversationRepository.java` | 已整个删除 | ✅ 完成 |
| 5.4.3 | 清理 `AdminController` 中的老对话历史查询 | `controller/AdminController.java` | AdminController 的对话查询基于 Redis，不依赖老表，暂不改动 | ⏭️ 跳过 |

##### 5.5 前端适配

| # | 任务 | 涉及文件 | 说明 | 状态 |
|---|------|---------|------|------|
| 5.5.1 | Chat Store 统一调用 `GET /api/v1/conversations` | `store/modules/chat/index.ts` | 已确认统一，新增 `renameConversation` / `deleteConversation` 方法 | ✅ 完成 |
| 5.5.2 | 会话侧边栏添加重命名功能 | `views/chat/modules/conversation-sidebar.vue` | 双击进入编辑 + 右键菜单 Rename | ✅ 完成 |
| 5.5.3 | 会话侧边栏添加删除功能 | `views/chat/modules/conversation-sidebar.vue` | 右键菜单 Delete | ✅ 完成 |
| 5.5.4 | 更新 TypeScript 类型定义 | `typings/api.d.ts` | 接口返回字段兼容，无需改动 | ⏭️ 跳过 |

##### 5.6 验证

| # | 任务 | 状态 |
|---|------|------|
| 5.6.1 | 验证：新建会话 → 发消息 → 自动生成 title → 会话列表正确展示 | ⬜ 待办 |
| 5.6.2 | 验证：重命名会话 → 刷新后 title 保持 | ⬜ 待办 |
| 5.6.3 | 验证：删除会话 → 消息一并清除 | ⬜ 待办 |
| 5.6.4 | 验证：老数据迁移后会话列表不丢失 | ⬜ 待办 |

#### 实施顺序

```
5.1（数据库 + 实体） → 5.2（Service 重构） → 5.3（Controller 清理） → 5.4（废弃老表） → 5.5（前端适配） → 5.6（验证）
```

注意事项：
- 5.4（废弃老表）必须在 5.2 和 5.3 全部完成后再执行，确保所有引用已迁移
- 现有的 `ChatSessionService`（WebSocket 聊天会话管理）需要重命名以避免冲突，建议改为 `ChatExecutionService` 或将新的会话 CRUD 逻辑直接放入 `ConversationService`

---

### 总结

| 阶段              | 总任务数   | 已完成    | 状态       |
| --------------- | ------ |--------| -------- |
| 第一阶段：AI 客户端抽象层  | 9      | 7      | 🟡 待验证   |
| 第二阶段：数据模型与 CRUD | 20     | 19     | 🟡 待验证   |
| 第三阶段：工具调用架构     | 22     | 19     | 🟡 待验证   |
| 第四阶段：前端重构       | 14     | 11     | 🟡 待验证   |
| 第五阶段：会话数据模型重构   | 20     | 16     | 🟡 待验证   |
| **合计**          | **85** | **72** | **85%** |
