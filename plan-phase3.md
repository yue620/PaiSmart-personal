# 第三阶段：工具调用架构 — 实现细节

> 从 [plan.md](plan.md) 拆分。详见主计划了解目标和进度。

---

## 新增文件

| 文件                                       | 说明                                                                                  |
| ---------------------------------------- | ----------------------------------------------------------------------------------- |
| `tool/ToolProvider.java`                 | **SPI 接口**：source()、getAvailableTools(context)、execute(toolName, argsJson, context) |
| `tool/ToolExecutionResult.java`          | 工具执行返回值：output、status（SUCCESS/ERROR/PERMISSION_DENIED）、contextModifiers             |
| `tool/AgentTool.java`                    | 内置工具接口：getName、getDescription、getDefinition、execute → ToolExecutionResult           |
| `tool/ToolDefinition.java`               | OpenAI function-calling 兼容的模式定义（复用 client/ai 中的）                                    |
| `tool/ToolExecutionContext.java`         | userId、agentId、conversationId、enabledTools、toolConfig、orgTags + applyModifiers()    |
| `tool/BuiltinToolProvider.java`          | ToolProvider 实现：聚合所有 `@Component` AgentTool Bean                                    |
| `tool/ToolRegistry.java`                 | 聚合所有 `ToolProvider`，统一暴露 getDefinitions() / execute()                               |
| `tool/impl/KnowledgeSearchTool.java`     | 封装 HybridSearchService.searchWithPermission                                         |
| `service/AgentExecutor.java`             | ReAct while 循环核心，阻塞式执行，通过回调推送事件                                                     |
| `service/AgentEvent.java`                | 密封接口：TextChunkEvent、ToolStartEvent、ToolResultEvent、DoneEvent、ErrorEvent             |
| `service/ChatSessionService.java`        | 入口，完全替代 ChatHandler                                                                 |
| `service/ConversationMemoryService.java` | Redis + MySQL 历史管理                                                                  |
| `service/WebSocketPublisher.java`        | 线程安全的 WebSocket 消息发送器                                                               |

## 修改文件

| 文件 | 变更内容 |
|------|----------|
| `service/ChatHandler.java` | 删除，逻辑迁移到 ChatSessionService |
| `handler/ChatWebSocketHandler.java` | 从消息 JSON 中提取 `agentId`，传递给 ChatSessionService，存储 `runId -> AgentRunHandle` 以支持取消 |

## AgentExecutor 详细设计 — ReAct While 循环

Agent 的核心是 ReAct 循环：**只要 LLM 还在请求工具调用，循环就继续；只有当 LLM 直接回复内容（没有 tool_calls）时，才认为任务完成。**

```java
@Service
public class AgentExecutor {
    private static final int MAX_ITERATIONS = 10;           // 最大迭代次数
    private static final int MAX_TOOL_RESULT_CHARS = 12000; // 单个工具结果最大字符数
    private static final Duration TOOL_TIMEOUT = Duration.ofSeconds(30); // 单个工具超时

    /**
     * ReAct 核心循环。在独立线程中执行（由 ChatSessionService 提交到线程池）。
     * 通过 eventPublisher 回调实时推送事件给 WebSocket。
     */
    public void execute(AgentRunRequest request, AgentEventPublisher eventPublisher) {
        Agent agent = request.getAgent();
        AiClient aiClient = aiClientFactory.getClient(agent);
        List<Map<String, Object>> history = request.getHistory();
        List<ToolDefinition> tools = toolRegistry.getDefinitions(agent.getEnabledTools());

        // 添加系统提示词和用户消息
        history.add(0, Map.of("role", "system", "content", agent.getSystemPrompt()));
        history.add(Map.of("role", "user", "content", request.getUserMessage()));

        int iteration = 0;
        while (iteration < MAX_ITERATIONS) {
            iteration++;

            // 1. 调用 LLM（流式消费，但按轮次缓冲文本）
            RoundResult round = consumeStreamingRound(aiClient, history, tools);

            // 2. 把助手消息加入历史
            history.add(round.toAssistantMessage());

            // 3. 判断：有 tool_calls → 执行工具 → continue；无 → 最终回答 → break
            if (round.hasToolCalls()) {
                // 持久化 ASSISTANT(tool_calls) 消息
                memoryService.saveAssistantToolCallMessage(request, round);

                for (ToolCallRequest toolCall : round.getToolCalls()) {
                    eventPublisher.onToolStart(toolCall);

                    ToolExecutionResult execResult = toolRegistry.execute(
                        toolCall.getName(), toolCall.getArguments(), request.getContext());
                    String output = truncate(execResult.output(), MAX_TOOL_RESULT_CHARS);

                    if (execResult.contextModifiers() != null) {
                        request.getContext().applyModifiers(execResult.contextModifiers());
                    }

                    history.add(Map.of(
                        "role", "tool",
                        "tool_call_id", toolCall.getId(),
                        "content", output
                    ));

                    // 持久化 TOOL 消息
                    memoryService.saveToolMessage(request, toolCall, execResult);
                    eventPublisher.onToolResult(toolCall, execResult);
                }
                continue;
            } else {
                eventPublisher.onTextFlush(round.getTextBuffer());
                // 持久化 ASSISTANT(final) 消息
                memoryService.saveAssistantMessage(request, round);
                eventPublisher.onDone();
                return;
            }
        }

        // 超过最大迭代次数
        eventPublisher.onError("Reached maximum iteration limit");
    }
}
```

**关键设计：流式 + while 循环的兼容方案**

每轮 LLM 调用内部仍用 `Flux<AiStreamEvent>` 消费流式事件，但通过 `RoundAggregator` 聚合为一个 `RoundResult`：

- `TextDelta` 先进入 `StringBuilder` 缓冲，**不立刻发给前端**
- 如果本轮出现 `ToolCallDelta/ToolCallCompleted`，说明这轮是"行动轮"，文本不作为最终答案
- 如果本轮流结束都没有 tool_call，就把缓冲文本 flush 给前端，这轮就是最终回答
- `RoundResult` 包含：`textBuffer`（String）、`toolCalls`（List）、`finishReason`

这保持了 while 循环的简洁性，代价是最终回答的首字需要等本轮 LLM 流完成后才发送。但因为工具调用过程中前端会实时展示 `tool_start/tool_result` 事件，用户不会感觉卡顿。

## 工具管理

### ToolProvider SPI

工具来源通过 `ToolProvider` SPI 抽象，`ToolRegistry` 聚合所有 Provider 对外暴露统一接口：

```java
public record ToolExecutionResult(
    String output,                          // 工具文本输出（回传给 LLM 的 tool message content）
    ToolStatus status,                      // SUCCESS / ERROR / PERMISSION_DENIED
    Map<String, Object> contextModifiers    // 对执行上下文的修改（AgentExecutor 每轮据此更新 context）
) {
    public enum ToolStatus { SUCCESS, ERROR, PERMISSION_DENIED }
}

public interface ToolProvider {
    /** 工具来源标识，如 "builtin"、"mcp"、"skill" */
    String source();

    /** 返回该来源在给定上下文下可用的工具定义列表 */
    List<ToolDefinition> getAvailableTools(ToolExecutionContext context);

    /** 执行指定工具��返回结构化结果 */
    ToolExecutionResult execute(String toolName, String argumentsJson, ToolExecutionContext context);
}
```

**第一阶段仅实现 `BuiltinToolProvider`**，它聚合所有 `@Component` 的 `AgentTool` Bean。未来接入 MCP / Skill 时只需新增 `ToolProvider` 实现，`ToolRegistry` 和 `AgentExecutor` 无需修改。

### ToolRegistry（聚合层）

```java
@Component
public class ToolRegistry {
    private final List<ToolProvider> providers;  // Spring 自动注入所有 ToolProvider

    /** 合并所有 Provider 的工具定义，按 enabledTools 过滤 */
    public List<ToolDefinition> getDefinitions(List<String> enabledTools) { ... }

    /** 路由到对应 Provider 执行（先校验白名单） */
    public ToolExecutionResult execute(String toolName, String argsJson, ToolExecutionContext ctx) {
        if (!ctx.getEnabledTools().contains(toolName)) {
            return new ToolExecutionResult("Tool not enabled for this agent: " + toolName, ERROR, null);
        }
        // 路由到对应 Provider ...
    }
}
```

### 内置工具

knowledge_search 作为普通工具注册，与其他工具（如 web_search）地位相同：

- **启用**：Agent 的 `enabledTools` 列表中包含 `"knowledge_search"`
- **禁用**：`enabledTools` 列表中不包含

无特殊 RAG 模式。如需引导模型优先使用知识库，通过 Agent 的 `systemPrompt` 实现，例如：
> "当用户的问题可能涉及企业文档时，你应该优先调用 knowledge_search 工具查询相关信息。"

## KnowledgeSearchTool

```java
@Component
public class KnowledgeSearchTool implements AgentTool {
    // 复用已有的 HybridSearchService.searchWithPermission()
    // 参数：query（必需）、topK（可选，默认 5）
    // 返回格式化结果：[1] (File: xxx.pdf, Score: 0.85) content...
    // 权限控制：通过 ToolExecutionContext.userId（绝不从模型参数中获取）
    // 结果截断：MAX_TOOL_RESULT_CHARS = 12000
}
```

## 验证

- 创建 `enabledTools=["knowledge_search"]` 的 Agent
- 发送与已上传文档相关的问题 → 模型应自主调用 knowledge_search
- 发送通用问题 → 模型应直接回答，不调用工具
- 验证 WebSocket 中的 tool_start / tool_result 事件
- 测试多轮工具调用（模型调用工具后继续思考并再次调用）
- 测试最大迭代次数（MAX_ITERATIONS = 10）限制
- 测试流式传输中途停止/取消