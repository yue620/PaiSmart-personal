# 数据库设计

> 从 [plan.md](plan.md) 拆分。详见主计划了解目标和进度。

---

## 1. 新表：`model_providers`（模型提供商）

```sql
CREATE TABLE model_providers (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id         BIGINT          COMMENT 'NULL = 系统级提供商',
    scope           ENUM('SYSTEM', 'USER') NOT NULL DEFAULT 'USER',
    name            VARCHAR(100)    NOT NULL,
    protocol        ENUM('OPENAI', 'ANTHROPIC') NOT NULL DEFAULT 'OPENAI',
    base_url        VARCHAR(500)    NOT NULL,
    api_key_encrypted VARCHAR(1000) NOT NULL COMMENT 'AES-256-GCM 加密存储',
    api_key_iv      VARCHAR(100)    NOT NULL COMMENT '初始化向量',
    models          JSON            COMMENT '[{"name":"gpt-4o","displayName":"GPT-4o","supportsTools":true,"maxContextTokens":128000}]',
    enabled         BOOLEAN         NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMP       DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP       DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_user_id (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

## 2. 新表：`agents`（Agent 智能体）

```sql
CREATE TABLE agents (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id         BIGINT          COMMENT 'NULL = 系统级 Agent',
    scope           ENUM('SYSTEM', 'USER') NOT NULL DEFAULT 'USER',
    name            VARCHAR(100)    NOT NULL,
    icon            VARCHAR(100)    DEFAULT 'robot',
    description     TEXT,
    provider_id     BIGINT          COMMENT '逻辑外键 → model_providers.id',
    model_name      VARCHAR(100),
    system_prompt   TEXT,
    temperature     DOUBLE          DEFAULT 0.7,
    top_p           DOUBLE          DEFAULT 0.9,
    max_tokens      INT             DEFAULT 4096,
    enabled_tools   JSON            COMMENT '["knowledge_search"]',
    tool_config     JSON            COMMENT '{"knowledge_search":{"topK":5}}',
    is_default      BOOLEAN         NOT NULL DEFAULT FALSE,
    sort_order      INT             DEFAULT 0,
    enabled         BOOLEAN         NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMP       DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP       DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_user_id (user_id),
    INDEX idx_scope (scope),
    INDEX idx_provider_id (provider_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

## 3. 新表：`conversation_messages`（会话消息）

```sql
CREATE TABLE conversation_messages (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    conversation_id VARCHAR(36)     NOT NULL COMMENT 'UUID',
    user_id         BIGINT          NOT NULL,
    agent_id        BIGINT          NOT NULL COMMENT '逻辑外键 → agents.id，应用层级联删除',
    run_id          VARCHAR(50)     COMMENT '每次用户提问的唯一标识',
    role            ENUM('SYSTEM', 'USER', 'ASSISTANT', 'TOOL') NOT NULL,
    content         MEDIUMTEXT,
    sequence_no     INT             NOT NULL COMMENT '会话内的顺序编号',
    tool_calls      JSON            COMMENT '助手消息的 tool_calls 数组（完整记录模型请求的所有工具调用）',
    tool_call_id    VARCHAR(100)    COMMENT '工具角色消息的调用 ID',
    tool_name       VARCHAR(100)    COMMENT '工具角色消息的工具名称',
    tool_arguments  JSON            COMMENT '工具角色消息的调用参数（冗余存储，便于展示）',
    metadata        JSON,
    status          ENUM('STREAMING', 'COMPLETED', 'FAILED', 'STOPPED') DEFAULT 'COMPLETED',
    created_at      TIMESTAMP       DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_conversation (conversation_id),
    INDEX idx_user_agent (user_id, agent_id),
    INDEX idx_run (run_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

## 4. 变更已有表：`conversations`

```sql
ALTER TABLE conversations
    ADD COLUMN agent_id BIGINT DEFAULT NULL AFTER conversation_id,
    ADD INDEX idx_agent_id (agent_id);
```

迁移策略：旧会话的 `agent_id` 为 NULL，迁移脚本将其填入系统默认 Agent ID。删除 Agent 时由 `AgentService` 在应用层级联删除其下所有会话和消息（不使用物理外键）。