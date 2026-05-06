package com.yizhaoqi.smartpai.client.ai;

/**
 * Completed tool call requested by the model.
 */
public record ToolCallRequest(
        String id,
        String name,
        String argumentsJson,
        Integer index
) {
}
