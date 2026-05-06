# WebSocket 协议参考

> 从 [plan.md](plan.md) 拆分。详见主计划了解架构和进度。

---

## 1. 客户端 → 服务端（入站）

### 聊天消息

```json
{
  "version": "1.0",
  "type": "message",
  "runId": "run_1714500000",
  "conversationId": "uuid-v4",
  "agentId": 12,
  "content": "用户的问题"
}
```

`agentId` 可为 null，后端自动填充：优先用户默认 Agent，没有则系统默认 Agent。

### 停止命令

```json
{
  "version": "1.0",
  "type": "stop",
  "runId": "run_1714500000",
  "_internal_cmd_token": "WSS_STOP_CMD_xxxxxx"
}
```

## 2. 服务端 → 客户端（出站）

所有出站消息使用统一封装格式：

```json
{
  "version": "1.0",
  "type": "<event_type>",
  "runId": "run_1714500000",
  "conversationId": "uuid",
  "messageId": "msg_xxx",
  "payload": { ... }
}
```

### 事件类型

| 类型 | 载荷 | 说明 |
|------|------|------|
| `assistant_delta` | `{ "content": "部分文本" }` | 流式文本块 |
| `tool_start` | `{ "toolCallId": "call_xxx", "toolName": "knowledge_search", "displayName": "知识库搜索", "arguments": {...} }` | 模型请求工具调用 |
| `tool_result` | `{ "toolCallId": "call_xxx", "toolName": "knowledge_search", "result": "...", "status": "success", "durationMs": 230 }` | 工具执行结果（status: success/error） |
| `done` | `{ "finishReason": "stop" }` | Agent 运行完成 |
| `error` | `{ "message": "错误描述", "code": "PROVIDER_ERROR" }` | 系统级错误，结束整个 run |
| `stopped` | `{}` | 运行被用户停止 |

**注意：** 工具执行错误走 `tool_result`（status=error），不走顶层 `error`。顶层 `error` 仅用于 LLM 请求失败、超时等系统级错误。