# REST API 参考

> 从 [plan.md](plan.md) 拆分。详见主计划了解架构和进度。

---

## 1. 模型提供商 API

### `GET /api/v1/model-providers`

列出当前用户的模型提供商（+ 系统提供商）。

**响应：**
```json
{
  "code": 200,
  "data": [
    {
      "id": 1,
      "name": "OpenAI",
      "scope": "USER",
      "protocol": "OPENAI",
      "baseUrl": "https://api.openai.com/v1",
      "apiKeyMasked": "sk-***abcd",
      "models": [
        {
          "name": "gpt-4o",
          "displayName": "GPT-4o",
          "supportsTools": true,
          "supportsStreaming": true,
          "maxContextTokens": 128000
        }
      ],
      "enabled": true,
      "createdAt": "2026-04-30T10:00:00",
      "updatedAt": "2026-04-30T10:00:00"
    }
  ]
}
```

### `POST /api/v1/model-providers`

创建新的模型提供商。

**请求：**
```json
{
  "name": "OpenAI",
  "protocol": "OPENAI",
  "baseUrl": "https://api.openai.com/v1",
  "apiKey": "sk-...",
  "models": [
    {
      "name": "gpt-4o",
      "displayName": "GPT-4o",
      "supportsTools": true,
      "supportsStreaming": true,
      "maxContextTokens": 128000
    }
  ]
}
```

**响应：** `201 Created`，返回提供商对象（apiKey 已脱敏）。

### `PUT /api/v1/model-providers/{id}`

更新提供商。`apiKey` 字段可选 — 省略则保留现有密钥。

**请求：** 与 POST 相同（支持部分更新）。

### `DELETE /api/v1/model-providers/{id}`

删除提供商。如果有 Agent 引用该提供商则失败（400 Bad Request）。

### `POST /api/v1/model-providers/{id}/test`

测试提供商连接。发送轻量级请求以验证 API Key 和端点。

**响应：**
```json
{
  "code": 200,
  "data": {
    "success": true,
    "latencyMs": 230,
    "models": ["gpt-4o", "gpt-3.5-turbo"]
  }
}
```

---

## 2. Agent API

### `GET /api/v1/agents`

列出当前用户的 Agent + 系统 Agent。

**响应：**
```json
{
  "code": 200,
  "data": [
    {
      "id": 1,
      "name": "知识助手",
      "scope": "SYSTEM",
      "icon": "book-open",
      "description": "默认知识库问答 Agent",
      "providerId": 1,
      "providerName": "System DeepSeek",
      "modelName": "gpt-4o",
      "systemPrompt": "你是一个知识助手...",
      "temperature": 0.7,
      "topP": 0.9,
      "maxTokens": 4096,
      "enabledTools": ["knowledge_search"],
      "toolConfig": { "knowledge_search": { "topK": 5 } },
      "isDefault": true,
      "enabled": true,
      "createdAt": "2026-04-30T10:00:00"
    }
  ]
}
```

### `POST /api/v1/agents`

创建新 Agent。

**请求：**
```json
{
  "name": "我的自定义 Agent",
  "icon": "robot",
  "description": "一个自定义助手",
  "providerId": 1,
  "modelName": "gpt-4o",
  "systemPrompt": "你是一个有用的助手...",
  "temperature": 0.3,
  "topP": 0.9,
  "maxTokens": 4096,
  "enabledTools": ["knowledge_search"],
  "toolConfig": {
    "knowledge_search": { "topK": 5 }
  }
}
```

### `GET /api/v1/agents/{id}`

获取 Agent 详情。

### `PUT /api/v1/agents/{id}`

更新 Agent。系统 Agent：仅管理员可编辑。用户 Agent：仅所有者可编辑。

### `DELETE /api/v1/agents/{id}`

删除 Agent。不能删除系统 Agent。删除时级联删除该 Agent 下的所有会话和消息（应用层实现）。前端删除前应弹确认框提醒用户。

### `POST /api/v1/agents/{id}/duplicate`

复制一个 Agent（包括系统 Agent）为新的用户级 Agent。

**响应：** `201 Created`，返回新 Agent 对象。

### `POST /api/v1/agents/{id}/set-default`

将此 Agent 设为用户的默认 Agent。

---

## 3. 会话 API

### `GET /api/v1/conversations?agentId={id}&page={page}&size={size}`

按 Agent 过滤列出会话。

**响应：**
```json
{
  "code": 200,
  "data": {
    "items": [
      {
        "conversationId": "uuid",
        "title": "关于...的讨论",
        "agentId": 1,
        "agentName": "知识助手",
        "agentIcon": "book-open",
        "lastUpdate": "2026-04-30T15:30:00",
        "messageCount": 12
      }
    ],
    "total": 25,
    "page": 1,
    "size": 20
  }
}
```

### `POST /api/v1/conversations`

创建新会话。

**请求：**
```json
{
  "conversationId": "uuid（前端生成）",
  "agentId": 1,
  "title": "可选的初始标题"
}
```

### `GET /api/v1/conversations/{conversationId}/messages`

获取会话的完整消息链。

**响应：**
```json
{
  "code": 200,
  "data": {
    "conversationId": "uuid",
    "agentId": 1,
    "messages": [
      {
        "id": 101,
        "runId": "run_1714500000",
        "role": "USER",
        "content": "什么是 RAG？",
        "sequenceNo": 1,
        "createdAt": "2026-04-30T15:30:00"
      },
      {
        "id": 102,
        "runId": "run_1714500000",
        "role": "ASSISTANT",
        "content": null,
        "toolCalls": [
          { "id": "call_abc123", "name": "knowledge_search", "arguments": "{\"query\":\"RAG\"}" }
        ],
        "sequenceNo": 2,
        "createdAt": "2026-04-30T15:30:00"
      },
      {
        "id": 103,
        "runId": "run_1714500000",
        "role": "TOOL",
        "toolName": "knowledge_search",
        "toolCallId": "call_abc123",
        "content": "[1] (File: rag-paper.pdf) RAG 是...",
        "sequenceNo": 3,
        "createdAt": "2026-04-30T15:30:01"
      },
      {
        "id": 104,
        "runId": "run_1714500000",
        "role": "ASSISTANT",
        "content": "RAG（检索增强生成）是...",
        "sequenceNo": 4,
        "status": "COMPLETED",
        "createdAt": "2026-04-30T15:30:05"
      }
    ]
  }
}
```

### `DELETE /api/v1/conversations/{conversationId}`

删除会话及其所有消息。

### `PATCH /api/v1/conversations/{conversationId}`

更新会话元数据（如标题）。

**请求：**
```json
{ "title": "新标题" }
```

---

## 4. 聊天 API

### `GET /api/v1/chat/ws-token`

获取 WebSocket 连接令牌和内部命令令牌。

**响应：**
```json
{
  "code": 200,
  "data": {
    "wsUrl": "/chat/{jwt_token}",
    "cmdToken": "WSS_STOP_CMD_xxxxxx"
  }
}
```

### `POST /api/v1/chat/runs/{runId}/stop`

停止正在运行的 Agent 执行。

**响应：**
```json
{ "code": 200, "data": { "stopped": true } }
```

---

## 5. 可用工具 API

### `GET /api/v1/tools`

列出系统中所有可用的工具（用于 Agent 配置 UI）。

**响应：**
```json
{
  "code": 200,
  "data": [
    {
      "name": "knowledge_search",
      "displayName": "知识库搜索",
      "description": "搜索知识库中已上传的文档",
      "configSchema": {
        "topK": { "type": "integer", "default": 5, "min": 1, "max": 20 }
      }
    }
  ]
}
```