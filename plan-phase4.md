# 第四阶段：前端重构 — 实现细节

> 从 [plan.md](plan.md) 拆分。详见主计划了解目标和进度。

---

## 布局：Cherry Studio 三栏式

```
+--------+------------------+----------------------------------+
| Agent  | 会话列表          | 聊天区域                          |
| 图标栏  |                  |                                  |
|        | + 新建聊天        | [Agent 名称] [模型名称]            |
| [🤖]  | [搜索...]        |                                  |
| [📚]  |                  | 消息列表                          |
| [🔧]  | 会话 1            |   用户消息                        |
|        | 会话 2            |   助手消息（含工具调用）            |
| ────── | 会话 3            |                                  |
| [⚙️]  |                  | [输入框] [发送]                   |
+--------+------------------+----------------------------------+
  ~60px      260px              flex-1
```

## 新增文件

| 文件 | 说明 |
|------|------|
| `typings/agent.d.ts` | ModelProvider、Agent、ToolCallEvent 的 TypeScript 类型定义 |
| `store/modules/agent/index.ts` | Agent Store：agents、providers、currentAgent、CRUD 操作 |
| `views/chat/modules/agent-icon-bar.vue` | 左侧图标栏：Agent 列表、设置入口 |
| `views/chat/modules/agent-form-drawer.vue` | Agent 创建/编辑抽屉表单 |
| `views/settings/model-providers.vue` | 模型提供商管理页面 |
| `router/elegant/routes.ts` | 新增 settings/model-providers 路由 |

## 修改文件

| 文件 | 变更内容 |
|------|----------|
| `views/chat/index.vue` | 三栏布局，加入 agent-icon-bar |
| `views/chat/modules/conversation-sidebar.vue` | 顶部显示当前 Agent 信息，按 Agent 过滤会话 |
| `views/chat/modules/chat-message.vue` | 新增工具调用可折叠区域（NCollapse） |
| `views/chat/modules/input-box.vue` | WebSocket 消息中发送 agentId，处理 tool_start/tool_result 事件 |
| `store/modules/chat/index.ts` | 新增 currentAgentId，处理新 WS 事件类型，创建会话时携带 agentId |
| `typings/api.d.ts` | 扩展 Chat.Conversation 增加 agentId/agentName，新增 ToolCallEvent 类型 |

## Chat Store 变更

```typescript
// 新增状态
const currentAgentId = ref<number | null>(null);
const currentRunId = ref<string>('');
const toolCalls = ref<ToolCallEvent[]>([]);

// 修改 createNewConversation
const createNewConversation = (agentId: number) => {
  conversationId.value = crypto.randomUUID();
  currentAgentId.value = agentId;
  list.value = [];
};

// 修改 WebSocket 发送
wsSend(JSON.stringify({
  version: '1.0',
  type: 'message',
  runId: `run_${Date.now()}`,
  conversationId: conversationId.value,
  agentId: currentAgentId.value,
  content: input.value.message
}));

// 扩展 wsData 监听 — 处理工具事件
watch(wsData, val => {
  const data = JSON.parse(val);
  switch (data.type) {
    case 'assistant_delta': /* 追加到当前助手消息 */ break;
    case 'tool_start': /* 显示工具执行指示器 */ break;
    case 'tool_result': /* 更新工具状态为已完成 */ break;
    case 'done': /* 标记消息完成，刷新会话列表 */ break;
    case 'error': /* 显示错误状态 */ break;
  }
});
```

## 验证

- 在图标栏切换 Agent → 会话列表按 Agent 过滤
- 在选定 Agent 下创建新会话
- 发送消息 → 在 UI 中观察 tool_start/tool_result 事件
- 工具调用在助手消息中以可折叠区域显示
- 模型提供商管理：创建/编辑/删除/测试连接
- Agent 管理：创建/编辑/删除/复制