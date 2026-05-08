package com.yizhaoqi.smartpai.service;

import com.yizhaoqi.smartpai.client.ai.AiStreamEvent;
import com.yizhaoqi.smartpai.client.ai.ToolCallRequest;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record RoundResult(
        String textBuffer,
        String reasoningContent,
        List<ToolCallRequest> toolCalls,
        AiStreamEvent.Usage usage,
        AiStreamEvent.FinishReason finishReason,
        Throwable error
) {

    public RoundResult {
        textBuffer = textBuffer == null ? "" : textBuffer;
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
    }

    public boolean hasToolCalls() {
        return !toolCalls.isEmpty();
    }

    public boolean hasError() {
        return error != null;
    }

    public Map<String, Object> toAssistantMessage() {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "assistant");
        message.put("content", textBuffer);
        if (reasoningContent != null && !reasoningContent.isEmpty()) {
            message.put("reasoning_content", reasoningContent);
        }
        if (hasToolCalls()) {
            message.put("tool_calls", toolCalls.stream().map(this::toOpenAiToolCall).toList());
        }
        return message;
    }

    private Map<String, Object> toOpenAiToolCall(ToolCallRequest toolCall) {
        Map<String, Object> function = new LinkedHashMap<>();
        function.put("name", toolCall.name());
        function.put("arguments", toolCall.argumentsJson());

        Map<String, Object> wrapper = new LinkedHashMap<>();
        wrapper.put("id", toolCall.id());
        wrapper.put("type", "function");
        wrapper.put("function", function);
        return wrapper;
    }
}
