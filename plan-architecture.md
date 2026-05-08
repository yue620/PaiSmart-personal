# 架构设计

> 从 [plan.md](plan.md) 拆分。详见主计划了解目标和进度。

---

## 1. AI 客户端层

```
AiClient（接口）
  └── Flux<AiStreamEvent> streamChat(AiChatRequest request)

AiStreamEvent（密封接口）
  ├── TextDelta(String content)              // 文本增量
  ├── ToolCallDelta(String id, String name, String argumentsDelta)  // 工具调用增量
  ├── ToolCallCompleted(String id, String name, String argumentsJson)  // 工具调用完成
  ├── StreamCompleted(Usage usage, FinishReason finishReason)  // 流完成
  └── StreamError(Throwable error)           // 流错误

实现类：
  ├── OpenAiClient    — OpenAI 兼容 SSE（/chat/completions），覆盖 DeepSeek、Qwen 等
  └── AnthropicClient — Anthropic SSE（/v1/messages）

AiClientFactory
  └── getClient(protocol, baseUrl, apiKey) → AiClient（带缓存）
```

## 2. Agent 执行层

```
ChatSessionService（入口，完全替代 ChatHandler）
  └── AgentExecutor — 统一路径（ReAct while 循环）
       ├── agentId == null 时优先使用用户默认 Agent，没有则使用系统默认 Agent
       ├── 根据 Agent 的提供商解析 AiClient
       ├── 构建消息（系统提示词 + 历史记录 + 用户消息）
       ├── while 循环：LLM 调用 → 有 tool_calls 则执行工具并 continue → 无 tool_calls 则流式输出并 break
       └── 最大迭代次数 MAX_ITERATIONS = 10 防止无限循环

ToolExecutionContext（工具执行上下文）
  ├── userId, agentId, conversationId, runId     // 身份与追踪
  ├── enabledTools: List<String>                 // Agent 白名单（ToolRegistry 用于校验）
  ├── toolConfig: Map<String, Map>               // 工具配置
  ├── orgTags: List<String>                      // 权限标签
  └── applyModifiers(modifiers)                  // 仅允许修改白名单字段：toolConfig

ToolExecutionResult（工具执行返回值）
  ├── output: String                             // 工具文本输出（回传给 LLM）
  ├── status: ToolStatus                         // SUCCESS / ERROR / PERMISSION_DENIED
  └── contextModifiers: Map<String, Object>      // 仅允许修改 toolConfig（不可改 userId/orgTags/enabledTools）

ToolProvider（SPI 接口 — 工具来源抽象）
  ├── source() → String                          // "builtin" / "mcp" / "skill"
  ├── getAvailableTools(context) → List<ToolDefinition>
  └── execute(toolName, argsJson, context) → ToolExecutionResult

ToolProvider 实现：
  ├── BuiltinToolProvider  — 聚合所有 @Component AgentTool Bean（knowledge_search 等）
  ├── McpToolProvider      — 未来：从 MCP Server 动态获取工具定义并代理执行
  └── SkillToolProvider    — 未来：组合型工具链

ToolRegistry（聚合所有 ToolProvider，统一对外暴露）
  ├── getDefinitions(enabledTools) → 合并所有 Provider 的工具定义
  ├── execute(toolName, argsJson, context) → ToolExecutionResult（路由到对应 Provider）
  └── AgentExecutor 仅通过 ToolRegistry 交互，不直接依赖具体 Provider

AgentTool（内置工具接口，由 BuiltinToolProvider 管理）
  └── KnowledgeSearchTool（复用 HybridSearchService）

ConversationMemoryService（替代 ChatHandler 中的 Redis/MySQL 逻辑）
  ├── getHistory(conversationId) → List<ConversationMessage>
  └── saveMessages(conversationId, messages)
```

## 3. WebSocket 层

```
ChatWebSocketHandler（入口不变）
  → ChatSessionService.processMessage(...)
    → 创建 AgentRunHandle，提交到线程池运行 AgentExecutor
    → 以 runId 为 key 存储 AgentRunHandle，用于 stop 命令查找

AgentRunHandle（统一生命周期管理）
  ├── future: Future<?>                          // 线程池任务句柄
  ├── currentSubscription: AtomicReference<Disposable>  // 当前 LLM Flux 订阅（可随时 dispose）
  ├── cancelled: AtomicBoolean                   // 取消标志（AgentExecutor 每轮检查）
  ├── cancel()                                   // 设置 cancelled=true + dispose 当前订阅
  └── stop 流程：cancel() → 等当前工具完成 → 保存 partial 内容（status=STOPPED）→ 发送 stopped 事件

WebSocketPublisher
  ├── sendDelta(session, runId, content)
  ├── sendToolStart(session, runId, toolCallId, toolName, displayName, arguments)
  ├── sendToolResult(session, runId, toolCallId, result, status, durationMs)
  ├── sendDone(session, runId)
  ├── sendError(session, runId, error)
  ├── sendStopped(session, runId)
  └── 线程安全的按会话串行发送
```