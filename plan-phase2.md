# 第二阶段：数据模型与 CRUD — 实现细节

> 从 [plan.md](plan.md) 拆分。详见主计划了解目标和进度。
> 数据库 DDL 详见 [plan-database.md](plan-database.md)。
> REST API 详见 [plan-rest-api.md](plan-rest-api.md)。

---

## 新增文件

| 文件 | 说明 |
|------|------|
| `model/ModelProvider.java` | JPA 实体 |
| `model/Agent.java` | JPA 实体 |
| `model/ConversationMessage.java` | 完整消息链的 JPA 实体 |
| `repository/ModelProviderRepository.java` | `findByUserIdOrScope`、`findByUserIdAndIsDefaultTrue` |
| `repository/AgentRepository.java` | `findByUserIdOrScope`、`findByUserIdAndIsDefaultTrue` |
| `repository/ConversationMessageRepository.java` | `findByConversationIdOrderBySequenceNo`、`deleteByConversationId` |
| `service/ModelProviderService.java` | CRUD + API Key 加密 + 连接测试 |
| `service/AgentService.java` | CRUD + 解析 AiClient + 默认 Agent 逻辑 |
| `service/CryptoService.java` | AES-256-GCM 加密/解密 API Key |
| `controller/ModelProviderController.java` | REST API |
| `controller/AgentController.java` | REST API |

## 修改文件

| 文件 | 变更内容 |
|------|----------|
| `model/Conversation.java` | 新增 `agentId` 字段 |
| `repository/ConversationRepository.java` | 新增 `findUserConversationListByAgent` 查询 |
| `config/SecurityConfig.java` | 允许 USER/ADMIN 角色访问 `/api/v1/model-providers/**`、`/api/v1/agents/**` |
| `docs/databases/ddl.sql` | 新增表的 DDL 语句 |

## 默认 Agent 策略

- 系统级默认 Agent（`scope=SYSTEM`、`user_id=NULL`）
- 由 `AdminUserInitializer` 在启动时创建（与管理员用户一同创建）
- 使用 `application.yml` 中的系统 DeepSeek 配置
- 默认工具：`["knowledge_search"]`
- 所有用户可查看和使用系统 Agent
- 用户不能编辑系统 Agent — 点击"编辑"会创建一个用户级副本
- 用户可通过 `POST /api/v1/agents/{id}/set-default` 设置自己的默认 Agent
- 管理员可通过 `PUT /api/v1/agents/{id}` 编辑系统 Agent（需 scope 校验）

## 验证

- 通过 API 创建 ModelProvider，验证加密存储，验证响应中 Key 已脱敏
- 测试提供商连接
- 通过 API 创建/编辑/删除 Agent
- 验证启动时自动创建默认 Agent
- 验证 conversation.agent_id 字段与 JPA 自动 DDL