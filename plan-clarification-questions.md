# Agent 重构前置澄清问题清单

> 用途：在正式按计划重构项目之前，先把会影响架构、数据库、协议和实现顺序的决策点明确下来。回答这些问题后，再反向更新 `plan.md` 以及各个 `plan-*.md` 子计划。

---

## 优先级最高的决策

1. `AgentExecutor` 最终采用阻塞式 `while + 线程池`，还是保持全 Reactor/Flux 状态机？
   > **阻塞 while + 线程池。** 计划已定，ReAct 循环逻辑清晰，当前并发规模不需要全异步。

2. 是否支持"本次消息临时启用/禁用工具"？如果支持，WebSocket 入站消息是否增加通用 `toolOptions`？
   > **第一版不做。** Agent 配置的 enabledTools 即本次运行的最终工具列表，不支持运行时覆盖。后续需要时再加 toolOptions 字段。

3. 达到最大迭代次数后，是直接报错，还是再调用一次"不带工具"的最终回答？
   > **直接报错。** "无工具最终回答"看似优雅，但模型可能返回不完整内容误导用户，报错更诚实。

4. `conversation_messages` 是否保存完整 assistant `tool_calls` 消息？这是 OpenAI-compatible 工具调用历史能否正确回放的关键。
   > **必须保存。** 否则历史回放无法构建合法的 OpenAI-compatible messages，多轮工具调用会断链。需要在表中增加 `tool_calls JSON` 字段支持一条 assistant 消息携带多个工具调用。

5. 旧 RAG 路径和旧会话如何兼容？`agentId == null` 是继续走旧逻辑，还是映射到系统默认 Agent？
   > **映射到系统默认 Agent。** 统一入口，不维护两条执行路径。旧前端发 agentId=null 时后端自动填充默认 Agent。

---

## 一、范围与兼容策略

1. 旧版 RAG 路径是否必须完整保留？也就是 `agentId == null` 时继续走旧的 `ChatHandler -> 强制搜索 -> DeepSeekClient`。
   > **不保留。** 统一走 Agent 模式。LegacyRagExecutor 作为过渡期兼容层存在，后续移除。

2. 新版本默认入口是 Agent 模式，还是只有用户选择了 Agent 后才进入 Agent 模式？
   > **默认入口就是 Agent 模式。** 用户始终在某个 Agent 下聊天，系统默认 Agent 兜底。

3. 已有会话迁移后归属哪个 Agent？保持 `agent_id = NULL`，还是挂到系统默认 Agent？
   > **迁移脚本填入系统默认 Agent ID。** 因为 conversation_messages.agent_id 为 NOT NULL，旧会话必须关联 Agent。启动时由迁移脚本将 agent_id = NULL 的旧会话统一填入系统默认 Agent ID。

4. 前端是否还允许创建"无 Agent 会话"？
   > **不允许。** 前端始终有当前 Agent 上下文，新建会话自动绑定当前 Agent。

5. 系统默认 Agent 是否所有用户可见、不可删除、可复制？
   > **是。** 所有用户可见可使用，不可删除，可复制为用户级 Agent。

6. 系统默认 Agent 的默认工具是否包含 `knowledge_search`？
   > **是。** 默认启用 knowledge_search。

7. 默认 Agent 的系统提示词是否要求模型优先调用知识库，还是完全交给模型判断？
   > **在 systemPrompt 中引导优先调用，但不强制。** 给模型判断空间，避免对无关问题也强制搜索。

8. 旧会话历史是否要迁移进 `conversation_messages`，还是延迟读取旧表再逐步迁移？
   > **延迟读取。** 旧会话仍从 conversations 表读，不做批量数据迁移。

9. 如果删除 Agent，旧会话的 `agent_id` 是置空、保留不可见引用，还是禁止删除存在会话的 Agent？
   > **级联删除。** 删除 Agent 时由 AgentService 在应用层同步删除该 Agent 下的所有会话和消息。前端删除前弹确认框提醒用户。

10. 如果用户没有默认 Agent，新建会话时使用系统默认 Agent，还是要求用户先选择？
    > **自动使用系统默认 Agent。** 降低使用门槛，不要求用户先选择。

## 二、Agent 执行模型

11. `AgentExecutor` 最终采用阻塞式 `while + 线程池`，还是保持 Reactor `Flux` 链式状态机？
    > **阻塞 while + 线程池。** 同优先级 Q1。

12. 如果采用阻塞式 `while`，`AiClient.streamChat()` 的 `Flux` 是每轮 `.blockLast()` 聚合，还是通过订阅回调收集？
    > **通过订阅回调收集到 RoundAggregator。** 不用 blockLast，保持 Flux 的取消能力（dispose 即可中断 HTTP 流）。

13. `MAX_ITERATIONS = 10` 是最大 LLM 调用次数，还是最大工具调用轮次？
    > **最大 LLM 调用次数**（含工具轮和最终回答轮）。10 次足够覆盖绝大多数场景。

14. 达到最大迭代次数后，是直接报错，还是再调用一次"不带工具"的最终回答？
    > **直接报错。** 同优先级 Q3。

15. 一轮里如果模型同时请求多个工具，工具是顺序执行还是并发执行？
    > **顺序执行。** 第一版简单可控。并发执行是后续优化方向。

16. 多个工具结果回填历史时是否必须保持模型返回的 `tool_calls` 顺序？
    > **是。** 模型期望工具结果与 tool_calls 数组顺序一一对应。

17. 工具调用轮里模型返回的文本内容是否丢弃、保存、还是作为隐藏内容记录到 metadata？
    > **保存到 metadata。** 不丢弃（调试有用），不展示给用户。

18. 如果某一轮既有 `TextDelta` 又有 `tool_calls`，前端是否展示这段文本？
    > **不展示。** 工具调用轮的文本通常是模型的"思考过程"，记录到 metadata 即可。

19. 最终回答是否需要真正流式输出？当前计划倾向于"最终轮先缓冲，结束后一次 flush"，这和严格流式不同。
    > **第一版接受缓冲后一次 flush。** 用户感知差异小，因为工具调用期间有 tool_start/tool_result 填充交互。后续可优化为真流式。

20. 是否接受"工具调用期间前端只有 `tool_start` / `tool_result`，没有 `assistant_delta`"？
    > **是。** 这是 ReAct 模式的正常行为。

21. Agent 执行是否必须支持用户中途 stop？
    > **必须支持。** 用户体验基本需求。

22. stop 后历史如何落库？当前 assistant 消息状态是 `STOPPED`，还是不保存未完成消息？
    > **标记为 STOPPED，保存已有内容。** 不丢弃，方便用户看到中断前的内容。

23. 工具执行过程中收到 stop，正在执行的工具是否要尝试中断，还是等当前工具完成后停止？
    > **等当前工具完成后停止。** 中断执行中的工具可能导致状态不一致。

24. LLM 流式请求过程中收到 stop，是否必须 dispose 当前订阅并关闭底层 HTTP 流？
    > **是。** 必须 dispose 当前 Flux 订阅，否则后端继续消费流浪费资源。

25. AgentExecutor 是否返回运行句柄，例如 `AgentRunHandle`，用于统一管理 `Future`、当前 LLM 订阅和取消状态？
    > **是。** 创建 AgentRunHandle 持有 Future + 当前 Flux Disposable + cancelled 标志，统一管理生命周期。

## 三、工具系统与扩展性

26. `enabledTools` 是 Agent 默认白名单，还是本次运行的最终工具列表？
    > **本次运行的最终工具列表。** 第一版无运行时覆盖机制。

27. 是否需要运行时工具开关，例如用户本次临时关闭 `knowledge_search`？
    > **第一版不做。**

28. 如果需要运行时开关，WebSocket 入站消息是否增加通用字段 `toolOptions`？
    > **第一版不做。** 后续需要时再定义 toolOptions 协议。

29. `toolOptions` 能否覆盖工具配置，例如本次把 `knowledge_search.topK` 从 5 改成 10？
    > **第一版不做。**

30. 前端运行时只能禁用 Agent 已启用工具，还是也可以临时启用 Agent 未启用工具？
    > **第一版不做运行时开关。** 未来如果做，只能在 Agent 白名单内禁用，不能越权启用。

31. 推荐安全规则是否确认：运行时只能在 Agent 白名单内做启用/禁用和配置覆盖，不能越权启用未授权工具。
    > **确认。** 这是硬规则。

32. 工具配置结构是否统一为 `{ toolName: { enabled, config } }`，还是继续 `enabledTools + toolConfig` 两字段？
    > **继续 enabledTools + toolConfig 两字段。** 简单直观，第一版不过度抽象。

33. 是否需要 `invocationMode` 这种通用概念，例如 `AUTO / REQUIRED`？
    > **第一版不做。** 统一 AUTO 模式，由模型自主决定。

34. 如果不支持 `REQUIRED`，知识库"强制检索"能力是否彻底放弃？
    > **通过 systemPrompt 引导实现。** 不在工具层面做强制，而是在提示词中引导模型优先调用。

35. `knowledge_search` 是否只作为普通工具，不再出现任何 `ragMode`、`ragEnabled` 顶层字段？
    > **是。** 彻底去掉 RAG 模式概念，knowledge_search 就是一个普通工具。

36. 工具参数 JSON Schema 校验失败时，是返回 tool error 给 LLM，还是直接中断 run？
    > **返回 tool error 给 LLM。** 让模型有机会修正参数重试。

37. 工具执行失败时，是生成 `role=tool` 的错误结果让 LLM 继续，还是向前端发 `error` 并停止？
    > **生成 role=tool 的错误结果让 LLM 继续。** 模型可以根据错误信息换策略回答用户。

38. 工具结果最大长度是全局固定，还是每个工具可配置？
    > **全局固定 MAX_TOOL_RESULT_CHARS = 12000。** 第一版不做工具级配置。

39. 工具超时是全局固定，还是每个工具可配置？
    > **全局固定 TOOL_TIMEOUT = 30s。** 第一版不做工具级配置。

40. 模型请求未注册工具时如何处理？
    > **返回 tool error："Tool not found: {toolName}"。** 让模型继续。

41. 模型请求已注册但本 Agent 未启用的工具时如何处理？
    > **同上，返回 tool error："Tool not enabled for this agent: {toolName}"。**

42. `ToolExecutionContext` 里必须有哪些字段：`userId / agentId / conversationId / runId / toolConfig / orgTags` 是否足够？
    > **需要加上 `enabledTools`。** 完整字段：userId、agentId、conversationId、runId、enabledTools、toolConfig、orgTags。enabledTools 供 ToolRegistry 做白名单校验。contextModifiers 仅允许修改 toolConfig，不可改 userId/orgTags/enabledTools 等安全字段。

43. 工具是否允许返回结构化 JSON，还是统一转成字符串 content？
    > **工具返回 `ToolExecutionResult`（结构化）。** 包含 output（字符串，回传给 LLM）、status（SUCCESS/ERROR/PERMISSION_DENIED）、contextModifiers（对执行上下文的修改）。LLM 消费的 tool message content 仍是 output 字符串，但 AgentExecutor 可根据 status 和 contextModifiers 做额外处理。

44. 前端展示 `tool_result` 时是否展示完整结果，还是只展示摘要、状态和可展开详情？
    > **默认折叠，可展开查看完整结果。** 避免长结果撑爆界面。

45. AgentExecutor 是否只能通过 `ToolRegistry` 执行工具，不能直接依赖具体 `AgentTool`？
    > **是。** AgentExecutor 只通过 ToolRegistry 交互，保持解耦。

## 四、ToolProvider / MCP / Skill 扩展

46. `ToolProvider` 的 `source()` 取值是否固定为 `builtin / mcp / skill`，还是允许插件自定义 source？
    > **第一版固定为 builtin。** source 值不做枚举约束，允许未来扩展自定义 source。

47. `enabledTools` 里的工具名是否需要命名空间，例如 `builtin.knowledge_search`、`mcp.serverName.toolName`？
    > **第一版不加命名空间，直接用工具名。** 当前只有 builtin 工具，不会冲突。未来接入 MCP 时再引入命名空间。

48. 如果不同 provider 暴露同名工具，冲突时如何处理？
    > **第一版不处理。** 当前只有 builtin provider，不会冲突。未来引入命名空间后自然解决。

49. `ToolRegistry.getDefinitions(enabledTools)` 是按工具名过滤，还是按 provider + toolName 过滤？
    > **按工具名过滤。** 与 Q47 一致。

50. MCP 工具未来是用户级配置、系统级配置，还是 Agent 级配置？
    > **后续阶段处理。** 倾向于 Agent 级配置（每个 Agent 可选启用哪些 MCP server 的工具）。

51. Skill 工具是组合型工具链，还是和普通工具一样作为单个 function 暴露给模型？
    > **后续阶段处理。**

52. ToolProvider 返回工具定义时是否需要带权限、displayName、configSchema、危险等级等元信息？
    > **第一版只需 name、description、parameters（JSON Schema）。** displayName 和 configSchema 通过 GET /api/v1/tools 端点返回，用于前端配置 UI。

53. ToolProvider 执行工具时，是否统一走 `execute(toolName, argsJson, ToolExecutionContext)`？
    > **是。** 统一签名。

54. ToolProvider 是否需要支持异步执行，还是第一版全部同步阻塞执行？
    > **第一版全部同步阻塞。** AgentExecutor 本身在独立线程中运行，同步执行不会阻塞主线程。

55. 是否需要为每个 provider 设置超时、并发限制和启用状态？
    > **第一版不做。** 全局统一超时 30s。

## 五、KnowledgeSearchTool 细节

56. `knowledge_search` 的参数是否只有 `query` 和 `topK`？
    > **是。** 第一版保持简单，只有 query（必需）和 topK（可选，默认 5）。

57. 是否允许模型传过滤条件，例如标签、文件类型、时间范围、知识库 ID？
    > **第一版不做。** 过滤条件通过 ToolExecutionContext 中的用户权限自动处理。

58. 权限范围如何确定：当前用户可见文档、组织文档、还是会话绑定知识库？
    > **当前用户可见文档。** 复用已有的 HybridSearchService.searchWithPermission()，基于 userId 和 orgTags 过滤。

59. `orgTags` 的来源是什么？是用户组织权限、文档标签，还是已有 RAG 权限系统的一部分？
    > **已有 RAG 权限系统的一部分。** 从用户关联的组织标签中获取，与当前搜索逻辑一致。

60. 搜索结果格式是否固定为纯文本引用列表？
    > **是。** 格式：`[1] (File: xxx.pdf, Score: 0.85) content...`。模型消费纯文本最可靠。

61. 是否需要返回 source metadata，供前端展示引用卡片？
    > **第一版不做。** 工具结果统一为纯文本字符串。引用卡片是后续 UI 优化方向。

62. 旧版 RAG 的 prompt 模板是否复用，还是工具结果仅作为普通 tool message？
    > **仅作为普通 tool message。** 不复用旧 RAG prompt 模板。模型根据 tool 结果自行组织回答。

63. 如果知识库无结果，工具返回空字符串、固定提示，还是结构化 `{ "results": [] }`？
    > **返回固定提示文本：** `"No relevant documents found for the given query."`。让模型知道搜索已执行但无结果。

64. `maxResultChars` 是工具配置，还是 AgentExecutor 的统一截断策略？
    > **AgentExecutor 统一截断。** 全局 MAX_TOOL_RESULT_CHARS = 12000，所有工具结果统一处理。

65. 搜索失败时返回给模型的内容格式是什么？
    > **返回错误描述：** `"Knowledge search failed: {error message}"`。作为 role=tool 消息返回，让模型决定如何继续。

## 六、消息持久化

66. `conversation_messages` 是否保存 system 消息？还是 system prompt 每次运行动态注入，不落库？
    > **不保存 system 消息。** system prompt 每次运行从 Agent 配置动态注入。这样 Agent 修改 prompt 后立即生效。

67. assistant 工具调用消息必须保存吗？OpenAI-compatible 历史需要 `ASSISTANT with tool_calls -> TOOL result`。
    > **必须保存。** 同优先级 Q4。

68. 当前表只有单个 `tool_call_id / tool_name / tool_arguments`，是否增加 `tool_calls JSON` 支持一条 assistant 消息多个工具调用？
    > **是，增加 `tool_calls JSON` 字段。** 一条 assistant 消息可能包含多个并行工具调用，单字段无法表达。原有的 tool_call_id / tool_name / tool_arguments 保留给 role=TOOL 的消息使用。

69. `TOOL` 消息是否保存 `tool_name`、`tool_call_id`、`content`、执行耗时、状态？
    > **保存 tool_name、tool_call_id、content。** 执行耗时和状态放 metadata JSON 中。

70. assistant 最终回答是流式过程中增量更新一条记录，还是结束后一次插入？
    > **结束后一次插入。** 配合当前"缓冲后 flush"的设计。避免频繁 DB 写入。

71. `sequence_no` 如何并发生成，是否需要事务或锁？
    > **单个会话内不存在并发写入**（同一时刻只有一个 run 在执行）。sequence_no 在 ConversationMemoryService 中通过查询当前最大值 +1 生成即可，无需锁。

72. 一个 `runId` 内消息顺序是否固定为：`USER`、`ASSISTANT(tool_calls)`、`TOOL...`、`ASSISTANT(final)`？
    > **基本固定，但可能有多轮循环：** USER → [ASSISTANT(tool_calls) → TOOL... ] × N → ASSISTANT(final)。顺序由 sequence_no 保证。

73. 工具调用失败时是否也保存 `TOOL` 消息？
    > **是。** 保存错误内容作为 content，metadata 中标记 status=FAILED。这样历史回放完整。

74. 停止或失败时是否保留 partial assistant 内容？
    > **是。** 标记 status=STOPPED 或 FAILED，保存已有内容。

75. REST 获取消息时，是否需要还原成 OpenAI-compatible history 结构？
    > **不需要。** REST 端点返回 conversation_messages 原始结构。OpenAI-compatible 格式在 AgentExecutor 构建历史时内部转换。

76. 前端展示消息列表时是否展示 assistant tool_call 消息，还是只作为隐藏技术消息用于回放？
    > **展示为工具调用指示器**（可折叠区域显示工具名和参数），不作为独立消息气泡。

77. `conversation_messages.content` 用 `TEXT` 是否足够？工具结果和长回答是否需要 `MEDIUMTEXT`？
    > **用 MEDIUMTEXT。** TEXT 限制 64KB，工具结果截断后最大 12000 字符通常够，但长回答可能超出。用 MEDIUMTEXT（16MB）更安全。

78. 是否需要保存 token usage、模型名、providerId、finishReason 到 metadata？
    > **是。** 这些信息对用量统计和调试都有价值，保存到 metadata JSON 中。

## 七、模型提供商与 AiClient

79. `OPENAI` 协议是否指 OpenAI-compatible `/chat/completions`，包括 DeepSeek、Qwen、其他兼容端点？
    > **是。** OPENAI 协议 = OpenAI-compatible API，适用于所有兼容 /chat/completions 的端点。

80. `DeepSeekClient` 是保留旧类并适配 `AiClient`，还是完全由 `OpenAiClient` 覆盖？
    > **直接删除 DeepSeekClient。** 系统默认 Provider 通过 OpenAiClient + model_providers 表配置实现。不保留旧类，不做过渡兼容。

81. 模型是否需要声明 `supportsTools`，不支持工具的模型如何处理？
    > **是，在 models JSON 中声明 supportsTools。** 不支持工具的模型：AgentExecutor 不传 tools 参数，Agent 的 enabledTools 被忽略，等同于纯聊天。

82. 如果 Agent 启用了工具但模型不支持工具调用，是保存失败、自动禁用工具、还是运行时报错？
    > **运行时自动忽略工具。** 不传 tools 给模型，不报错。用户在 Agent 配置 UI 中看到提示："当前模型不支持工具调用，已启用的工具将不生效"。

83. Anthropic 的 tool use 事件和 OpenAI 的 `tool_calls` 如何归一化？
    > **在 AnthropicClient 内部归一化为统一的 AiStreamEvent（ToolCallDelta / ToolCallCompleted）。** AgentExecutor 不感知协议差异。

84. OpenAI stream 解析是否需要支持多 index 的 `tool_calls`，而不是只处理 `[0]`？
    > **是，必须支持多 index。** 模型可能同时请求多个工具（parallel tool calls），需要按 index 分别累积。

85. `finish_reason=tool_calls` 之外，是否还要处理 `length / content_filter / error`？
    > **是。** length → 发送 StreamCompleted 并在 metadata 中记录，模型回答被截断。content_filter → 返回错误事件。其他异常 → StreamError。

86. API Key 加密的 KEK 环境变量名是什么？
    > **`PAISMART_ENCRYPTION_KEY`。** 要求 256-bit（32 字节）Base64 编码。

87. KEK 缺失时应用是启动失败，还是禁用自定义 provider 功能？
    > **启动失败。** 加密是安全硬性要求，不能降级运行。CryptoService 在 @PostConstruct 中校验，缺失则抛出异常阻止启动。

88. API Key 是否需要支持轮换？如果需要，旧 provider 记录如何处理？
    > **第一版不做 KEK 轮换。** 如需更换 KEK，需手动重新加密所有记录（提供管理脚本）。

89. `AiClientFactory` 缓存按什么 key：`providerId`、`protocol + baseUrl + apiKey hash`，还是别的？
    > **按 providerId 缓存。** 简单直接，provider 更新时清除对应缓存。

90. provider 更新后，缓存 client 如何失效？
    > **在 ModelProviderService.update() 中调用 AiClientFactory.evict(providerId)。** 显式清除缓存。

## 八、WebSocket 协议

91. 入站聊天消息是否增加 `toolOptions`？
    > **第一版不增加。** 同 Q2。

92. 入站消息是否允许 `agentId = null`？
    > **允许。** 后端自动填充用户默认 Agent 或系统默认 Agent。

93. `runId` 由前端生成还是后端生成？冲突时怎么处理？
    > **前端生成**（`run_${Date.now()}`）。后端校验格式合法性，不做全局唯一性检查。同一 WebSocket 会话内不会冲突。

94. `messageId` 是后端每条消息生成，还是前端临时 ID 映射？
    > **后端生成。** 对应 conversation_messages 表的 id，在消息持久化后回填到出站事件中。

95. `tool_start` 是否要包含工具 displayName、开始时间？
    > **包含 displayName。** 开始时间不传（前端收到事件的时间即开始时间）。

96. `tool_result` 是否要包含状态、耗时、是否截断？
    > **包含状态（success/error）和耗时 ms。** 截断信息放 metadata，不在顶层传。

97. `error` 是否结束整个 run？还是工具错误也走 `tool_result`？
    > **工具错误走 tool_result（status=error）。** 顶层 error 事件仅用于系统级错误（LLM 请求失败、超时等），会结束整个 run。

98. stop 命令里的 `_internal_cmd_token` 是否还需要？已有 JWT 的情况下它解决什么问题？
    > **保留。** JWT 认证 WebSocket 连接身份，cmd_token 防止浏览器端恶意脚本伪造 stop 命令。双重校验成本低。

99. REST stop 和 WebSocket stop 两套机制是否都保留？
    > **都保留。** WebSocket stop 用于正常交互，REST stop 用于 WebSocket 断连后的补偿操作。

100. WebSocket 出站事件是否需要统一 `createdAt` 或 `timestamp`？
     > **不需要。** 出站事件是实时推送，前端用收到时间即可。历史消息通过 REST 获取时才有 createdAt。

101. 如果一次 assistant 消息最终是缓冲后一次 flush，`assistant_delta` 事件名是否仍然合适？
     > **仍然使用 assistant_delta。** 保持协议名称一致性。虽然当前是一次性 flush，但协议语义是"增量文本"，未来切换到真流式时无需改名。

## 九、前端交互

102. Agent 图标栏如何区分系统 Agent 和用户 Agent？
     > **系统 Agent 图标右下角带小锁标记。** 列表中系统 Agent 排在顶部，视觉上用分隔线区分。

103. Agent 配置 UI 是否展示所有工具，并允许勾选启用？
     > **是。** 通过 GET /api/v1/tools 获取可用工具列表，Agent 表单中以 checkbox 勾选。

104. 聊天输入框是否需要本次工具开关？例如"知识库"toggle。
     > **第一版不做。** 同 Q27。

105. 如果有运行时工具开关，它是仅影响当前消息，还是作为会话偏好保存？
     > **第一版不做。**

106. 工具调用展示是挂在 assistant 消息内部，还是作为独立消息？
     > **挂在 assistant 消息内部。** 作为消息的可折叠区域展示，不是独立消息气泡。

107. 工具结果默认折叠还是展开？
     > **默认折叠。** 显示工具名 + 状态 + 耗时，点击展开查看完整结果。

108. 用户切换 Agent 时，是切换会话列表过滤，还是当前会话也允许换 Agent？
     > **切换会话列表过滤。** 当前会话绑定的 Agent 不变。要用新 Agent 需新建会话。

109. 新建会话时默认选中哪个 Agent？
     > **当前图标栏选中的 Agent。**

110. 模型提供商配置页面是否允许普通用户配置自己的 provider？
     > **是。** 用户可以添加自己的 API Key 和端点。用户 provider 仅自己可见。

111. 系统 provider 是否只有管理员可见，还是普通用户可见但不能编辑？
     > **普通用户可见但不能编辑。** 用户可以在 Agent 中引用系统 provider，但看不到 API Key，也不能修改配置。

112. Agent 表单中 `toolConfig` 是 JSON 编辑器，还是根据 `GET /api/v1/tools` 的 `configSchema` 生成表单？
     > **根据 configSchema 生成表单。** 用户体验更好。仅当工具有可配参数时显示配置区域。

113. 运行中切换 Agent 或会话时，当前 run 是否继续、停止，还是提示用户确认？
     > **自动停止当前 run。** 不弹确认框，切换即停止。用户的操作意图已经很明确。

## 十、安全与权限

114. 用户是否能使用系统 Agent，但不能查看系统 provider 的 API Key？
     > **是。** 用户可以使用系统 Agent（走系统 provider），但 API Key 始终脱敏展示，只有管理员可查看。

115. 用户 Agent 能否引用系统 provider？
     > **是。** 用户创建 Agent 时可以选择系统 provider。这允许用户自定义 Agent 但使用管理员提供的 API Key。

116. 用户 Agent 能否引用其他用户的 provider？
     > **不能。** 用户只能看到并引用自己的 provider + 系统 provider。

117. 工具执行必须基于服务端用户身份，不能信任模型参数，这点是否写成硬规则？
     > **是，硬规则。** ToolExecutionContext.userId 由服务端从 JWT 中提取，工具实现中任何权限检查必须使用 context.userId，绝不从模型传入的参数中获取。

118. 工具白名单校验放在哪里：`ToolRegistry`、`AgentExecutor`，还是单独 `ToolRouter`？
     > **ToolRegistry。** 在 execute() 方法中校验 toolName 是否在 Agent 的 enabledTools 中。集中管控，AgentExecutor 不需要关心。

119. WebSocket run 是否校验 `conversationId` 属于当前用户？
     > **是。** ChatSessionService 在处理消息前校验 conversationId 归属。防止用户伪造 conversationId 访问他人会话。

120. `agentId` 和 `conversationId` 不匹配时如何处理？
     > **以 conversationId 已绑定的 agentId 为准。** 如果前端传入的 agentId 与会话已绑定的不一致，忽略前端传入值，使用会话原有 Agent。新会话则以前端传入的 agentId 为准。

121. 删除 Agent 后旧会话的 agent 信息如何展示？
     > **不存在此场景。** 删除 Agent 时级联删除所有关联会话和消息，无需处理展示问题。前端删除前弹确认框提醒。

122. 删除 provider 时已有 Agent 引用如何处理？计划写了失败，是否还需要"禁用 provider"方案？
     > **删除失败（400）+ 提供"禁用"选项。** 禁用后该 provider 的 Agent 运行时报错"Provider disabled"，不影响其他功能。

123. 工具配置中是否允许敏感信息？如果允许，是否需要加密？
     > **第一版不允许。** toolConfig 只存非敏感配置（topK 等数值参数）。如果未来需要敏感配置（如第三方工具 API Key），需要走 CryptoService 加密。

124. `tool_result` 是否可能包含用户无权查看的内容？如果可能，在哪一层做权限过滤？
     > **不会。** KnowledgeSearchTool 已通过 searchWithPermission 过滤，结果只包含用户有权查看的文档内容。权限过滤在工具执行层完成。

125. 管理员编辑系统 Agent 后，是否影响所有用户正在使用的会话？
     > **下次新 run 生效。** 正在执行的 run 不受影响（已加载配置），下次用户发消息时使用新配置。

## 十一、实现顺序与验收

126. Phase 1 是否先只做 OpenAI-compatible，Anthropic 延后？
     > **是。** Phase 1 先实现 OpenAiClient，AnthropicClient 可延后到 Phase 1 末尾或 Phase 2 初期。优先保证核心流程跑通。

127. 是否需要先落 DB migration，再实现前后端？
     > **是。** DDL 优先。JPA 实体和 Repository 紧随其后，确保数据层稳定后再建上层。

128. 是否允许先实现 Agent 后端，前端只做最小改动发送 `agentId`？
     > **是。** 前端最小改动：WebSocket 消息中带上 agentId（使用系统默认 Agent 的 id），其余 UI 改动在 Phase 4 集中实现。

129. 每阶段的测试标准是什么：单元测试、集成测试、手动验证各到什么程度？
     > **手动验证为主，关键路径写单元测试。** AiClient 流解析、CryptoService 加解密、ToolRegistry 路由逻辑需要单元测试。其余以手动 Postman / UI 验证为准。

130. 是否需要 mock AiClient 来测试多轮工具调用？
     > **是。** 用 mock AiClient 返回预设的 tool_calls 事件流，验证 AgentExecutor 的 ReAct 循环逻辑。

131. 是否需要 mock Tool 来测试工具失败、超时、未授权工具？
     > **是。** 创建 TestTool 实现 AgentTool，可配置返回错误、超时、各种边界情况。

132. 是否要保留当前所有接口兼容，避免现有前端必须一次性改完？
     > **不保留旧接口。** 前后端一次性改完。WebSocket 消息不带 agentId 时后端自动填充默认 Agent（这是协议层容错，不是兼容旧前端）。

133. 最终验收场景有哪些：普通聊天、知识库问答、多轮工具、工具禁用、停止生成、旧会话读取。
     > **确认以上场景，补充：Agent 切换、Provider CRUD、Agent CRUD + 复制、模型不支持工具时的降级。**

134. 是否需要先实现最小闭环：系统默认 Agent + `knowledge_search` + OpenAI-compatible + WebSocket 工具事件？
     > **是。** 这是第一个里程碑。Phase 1 + Phase 2 + Phase 3 核心任务完成后即可达到此闭环，Phase 4 前端改造可后续跟进。

135. 是否需要给每个阶段定义可回滚边界，避免大重构中间状态不可运行？
     > **不需要中间可运行状态。** 全量改造，Phase 1-4 完成后整体上线。开发期间通过分支隔离，不要求每个 Phase 独立可运行。

---

## 需要你确认或调整的重点

以上回答基于计划文档和最简可行原则。以下几个决策影响较大，建议优先确认：

1. **Q4/Q67/Q68**：conversation_messages 增加 `tool_calls JSON` 字段 → 需更新 plan-database.md 的 DDL
2. **Q77**：content 字段从 TEXT 改为 MEDIUMTEXT → 需更新 DDL
3. **Q5/Q1-Q2**：彻底统一为 Agent 模式，旧 RAG 路径仅作过渡 → 影响 Phase 3 LegacyRagExecutor 的定位
4. **Q87**：KEK 缺失启动失败 → 需要在 application.yml 和部署文档中明确
5. **Q126**：AnthropicClient 延后 → Phase 1 任务表需调整优先级