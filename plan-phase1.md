# 第一阶段：AI 客户端抽象层 — 实现细节

> 从 [plan.md](plan.md) 拆分。详见主计划了解目标和进度。

---

## 新增文件

| 文件 | 说明 |
|------|------|
| `client/ai/AiClient.java` | 统一接口：`Flux<AiStreamEvent> streamChat(AiChatRequest)` |
| `client/ai/AiChatRequest.java` | 请求 DTO：消息列表、工具定义、参数、模型名称 |
| `client/ai/AiStreamEvent.java` | 密封接口：TextDelta、ToolCallDelta、ToolCallCompleted、StreamCompleted、StreamError |
| `client/ai/GenerationParams.java` | temperature、topP、maxTokens |
| `client/ai/ToolDefinition.java` | OpenAI function-calling 兼容的工具定义 |
| `client/ai/ToolCallRequest.java` | 工具调用请求：id、name、arguments |
| `client/ai/OpenAiClient.java` | OpenAI 兼容的 SSE 实现 |
| `client/ai/AnthropicClient.java` | Anthropic Messages API SSE 实现 |
| `client/ai/AiClientFactory.java` | 带缓存的工厂，按协议创建客户端 |

所有文件位于 `src/main/java/com/yizhaoqi/smartpai/client/ai/` 目录下。

## 删除文件

| 文件 | 说明 |
|------|------|
| `client/DeepSeekClient.java` | 删除，功能由 `OpenAiClient` + 系统默认 Provider 配置替代 |

## 实现说明

**OpenAiClient：**
- 参考原 DeepSeekClient 中的 WebFlux `bodyToFlux(String.class)` SSE 解析逻辑
- 在 `processChunk()` 中新增 `tool_calls` 多 index 增量解析：
  - `delta.tool_calls[i].id` + `delta.tool_calls[i].function.name`（首个块，按 index 分别累积）
  - `delta.tool_calls[i].function.arguments`（后续块，按 index 累积拼接）
  - 维护 `Map<Integer, ToolCallAccumulator>` 按 index 跟踪每个并行工具调用
  - `finish_reason: "tool_calls"` → 对每个累积完成的工具发射 `ToolCallCompleted` 事件
- 当 `tools` 列表非空时，在请求体中包含 `tools` 字段

**AnthropicClient：**
- 使用 `ServerSentEvent<String>` 进行正确的基于事件的 SSE 解析：
  ```java
  .bodyToFlux(new ParameterizedTypeReference<ServerSentEvent<String>>() {})
  ```
- 内部事件状态机：`message_start` → `content_block_start` → `content_block_delta` → `content_block_stop` → `message_stop`
- 系统提示词作为顶层 `system` 字段（不放在 messages 中）
- 认证：`x-api-key` 头 + `anthropic-version: 2023-06-01`
- 工具输入 JSON 为增量片段 — 按 content block 累积，仅在 `content_block_stop` 时解析

## 验证

- 使用真实的 OpenAI/DeepSeek 端点创建 OpenAiClient，调用 `streamChat()`，验证 TextDelta 事件正确流转
- 使用 Anthropic 端点创建 AnthropicClient，验证 SSE 事件解析
- 验证删除 DeepSeekClient 后，系统默认 Provider 通过 OpenAiClient 正常工作