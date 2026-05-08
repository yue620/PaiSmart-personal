package com.yizhaoqi.smartpai.client.ai;

import java.util.List;
import java.util.Map;

/**
 * Provider-neutral chat request used by AgentExecutor.
 */
public record AiChatRequest(
        String model,
        List<Map<String, Object>> messages,
        List<ToolDefinition> tools,
        GenerationParams generationParams,
        boolean stream
) {
    public AiChatRequest {
        messages = messages == null ? List.of() : List.copyOf(messages);
        tools = tools == null ? List.of() : List.copyOf(tools);
        stream = true;
    }
}
