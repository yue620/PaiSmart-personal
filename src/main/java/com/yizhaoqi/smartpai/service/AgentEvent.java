package com.yizhaoqi.smartpai.service;

import com.yizhaoqi.smartpai.client.ai.ToolCallRequest;
import com.yizhaoqi.smartpai.tool.ToolExecutionResult;

public sealed interface AgentEvent permits
        AgentEvent.RunStartedEvent,
        AgentEvent.TextChunkEvent,
        AgentEvent.ToolStartEvent,
        AgentEvent.ToolResultEvent,
        AgentEvent.DoneEvent,
        AgentEvent.StoppedEvent,
        AgentEvent.ErrorEvent {

    String runId();

    String conversationId();

    record RunStartedEvent(String runId, String conversationId, Long agentId) implements AgentEvent {
    }

    record TextChunkEvent(String runId, String conversationId, String content) implements AgentEvent {
    }

    record ToolStartEvent(String runId, String conversationId, ToolCallRequest toolCall) implements AgentEvent {
    }

    record ToolResultEvent(String runId,
                           String conversationId,
                           ToolCallRequest toolCall,
                           ToolExecutionResult result,
                           long durationMs) implements AgentEvent {
    }

    record DoneEvent(String runId, String conversationId, String finishReason) implements AgentEvent {
    }

    record StoppedEvent(String runId, String conversationId) implements AgentEvent {
    }

    record ErrorEvent(String runId, String conversationId, String message, String code) implements AgentEvent {
    }
}
