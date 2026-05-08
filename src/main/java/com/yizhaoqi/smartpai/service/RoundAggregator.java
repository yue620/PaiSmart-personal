package com.yizhaoqi.smartpai.service;

import com.yizhaoqi.smartpai.client.ai.AiStreamEvent;
import com.yizhaoqi.smartpai.client.ai.ToolCallRequest;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class RoundAggregator {

    private final StringBuilder textBuffer = new StringBuilder();
    private final StringBuilder reasoningBuffer = new StringBuilder();
    private final Map<Integer, ToolCallAccumulator> toolCalls = new LinkedHashMap<>();
    private AiStreamEvent.Usage usage;
    private AiStreamEvent.FinishReason finishReason;
    private Throwable error;

    public void accept(AiStreamEvent event) {
        if (event instanceof AiStreamEvent.TextDelta textDelta) {
            textBuffer.append(textDelta.content());
        } else if (event instanceof AiStreamEvent.ReasoningDelta reasoningDelta) {
            reasoningBuffer.append(reasoningDelta.content());
        } else if (event instanceof AiStreamEvent.ToolCallDelta toolCallDelta) {
            acceptToolDelta(toolCallDelta);
        } else if (event instanceof AiStreamEvent.ToolCallCompleted toolCallCompleted) {
            acceptToolCompleted(toolCallCompleted);
        } else if (event instanceof AiStreamEvent.StreamCompleted streamCompleted) {
            usage = streamCompleted.usage();
            finishReason = streamCompleted.finishReason();
        } else if (event instanceof AiStreamEvent.StreamError streamError) {
            error = streamError.error();
            finishReason = AiStreamEvent.FinishReason.ERROR;
        }
    }

    public RoundResult toResult() {
        List<ToolCallRequest> completedToolCalls = toolCalls.values().stream()
                .filter(ToolCallAccumulator::hasName)
                .sorted(Comparator.comparing(ToolCallAccumulator::index))
                .map(ToolCallAccumulator::toRequest)
                .toList();
        String reasoning = reasoningBuffer.isEmpty() ? null : reasoningBuffer.toString();
        return new RoundResult(textBuffer.toString(), reasoning, completedToolCalls, usage, finishReason, error);
    }

    private void acceptToolDelta(AiStreamEvent.ToolCallDelta delta) {
        ToolCallAccumulator accumulator = toolCalls.computeIfAbsent(index(delta.index()), ToolCallAccumulator::new);
        if (hasText(delta.id())) {
            accumulator.id = delta.id();
        }
        if (hasText(delta.name())) {
            accumulator.name = delta.name();
        }
        if (delta.argumentsDelta() != null) {
            accumulator.arguments.append(delta.argumentsDelta());
        }
    }

    private void acceptToolCompleted(AiStreamEvent.ToolCallCompleted completed) {
        ToolCallAccumulator accumulator = toolCalls.computeIfAbsent(index(completed.index()), ToolCallAccumulator::new);
        if (hasText(completed.id())) {
            accumulator.id = completed.id();
        }
        if (hasText(completed.name())) {
            accumulator.name = completed.name();
        }
        if (completed.argumentsJson() != null) {
            accumulator.arguments.setLength(0);
            accumulator.arguments.append(completed.argumentsJson());
        }
    }

    private int index(Integer index) {
        return index == null ? 0 : index;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static class ToolCallAccumulator {
        private final Integer index;
        private final StringBuilder arguments = new StringBuilder();
        private String id;
        private String name;

        private ToolCallAccumulator(Integer index) {
            this.index = index;
        }

        private Integer index() {
            return index;
        }

        private boolean hasName() {
            return name != null && !name.isBlank();
        }

        private ToolCallRequest toRequest() {
            String resolvedId = id == null || id.isBlank() ? "tool_call_" + index : id;
            return new ToolCallRequest(resolvedId, name, arguments.toString(), index);
        }
    }
}
