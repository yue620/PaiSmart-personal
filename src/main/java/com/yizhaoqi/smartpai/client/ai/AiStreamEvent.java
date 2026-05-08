package com.yizhaoqi.smartpai.client.ai;

/**
 * Streaming events emitted by all AI providers.
 */
public sealed interface AiStreamEvent permits
        AiStreamEvent.TextDelta,
        AiStreamEvent.ReasoningDelta,
        AiStreamEvent.ToolCallDelta,
        AiStreamEvent.ToolCallCompleted,
        AiStreamEvent.StreamCompleted,
        AiStreamEvent.StreamError {

    record TextDelta(String content) implements AiStreamEvent {
    }

    record ReasoningDelta(String content) implements AiStreamEvent {
    }

    record ToolCallDelta(String id, String name, String argumentsDelta, Integer index) implements AiStreamEvent {
    }

    record ToolCallCompleted(String id, String name, String argumentsJson, Integer index) implements AiStreamEvent {
    }

    record StreamCompleted(Usage usage, FinishReason finishReason) implements AiStreamEvent {
    }

    record StreamError(Throwable error) implements AiStreamEvent {
    }

    record Usage(Integer promptTokens, Integer completionTokens, Integer totalTokens) {
    }

    enum FinishReason {
        STOP,
        TOOL_CALLS,
        LENGTH,
        CONTENT_FILTER,
        ERROR,
        UNKNOWN
    }
}
