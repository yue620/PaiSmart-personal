package com.yizhaoqi.smartpai.client.ai;

import java.util.Map;

/**
 * OpenAI-compatible function tool definition.
 */
public record ToolDefinition(
        String name,
        String description,
        Map<String, Object> parameters
) {
}
