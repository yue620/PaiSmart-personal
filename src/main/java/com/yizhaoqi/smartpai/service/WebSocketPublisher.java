package com.yizhaoqi.smartpai.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yizhaoqi.smartpai.client.ai.ToolCallRequest;
import com.yizhaoqi.smartpai.tool.ToolExecutionResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

@Service
public class WebSocketPublisher {

    private static final Logger logger = LoggerFactory.getLogger(WebSocketPublisher.class);
    private static final String VERSION = "1.0";

    private final ObjectMapper objectMapper;

    public WebSocketPublisher(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public AgentEventPublisher forSession(WebSocketSession session) {
        return event -> send(session, event);
    }

    public void send(WebSocketSession session, AgentEvent event) {
        if (session == null || !session.isOpen()) {
            logger.debug("Skip websocket send because session is closed");
            return;
        }

        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("version", VERSION);
        envelope.put("type", eventType(event));
        envelope.put("runId", event.runId());
        envelope.put("conversationId", event.conversationId());
        envelope.put("payload", payload(event));

        try {
            String json = objectMapper.writeValueAsString(envelope);
            synchronized (session) {
                if (session.isOpen()) {
                    session.sendMessage(new TextMessage(json));
                }
            }
        } catch (IOException e) {
            logger.error("Failed to send websocket event: {}", eventType(event), e);
        }
    }

    private String eventType(AgentEvent event) {
        if (event instanceof AgentEvent.TextChunkEvent) {
            return "assistant_delta";
        }
        if (event instanceof AgentEvent.ToolStartEvent) {
            return "tool_start";
        }
        if (event instanceof AgentEvent.ToolResultEvent) {
            return "tool_result";
        }
        if (event instanceof AgentEvent.DoneEvent) {
            return "done";
        }
        if (event instanceof AgentEvent.StoppedEvent) {
            return "stopped";
        }
        if (event instanceof AgentEvent.ErrorEvent) {
            return "error";
        }
        return "run_started";
    }

    private Map<String, Object> payload(AgentEvent event) {
        if (event instanceof AgentEvent.RunStartedEvent runStartedEvent) {
            return Map.of("agentId", runStartedEvent.agentId());
        }
        if (event instanceof AgentEvent.TextChunkEvent textChunkEvent) {
            return Map.of("content", textChunkEvent.content());
        }
        if (event instanceof AgentEvent.ToolStartEvent toolStartEvent) {
            return toolStartPayload(toolStartEvent.toolCall());
        }
        if (event instanceof AgentEvent.ToolResultEvent toolResultEvent) {
            return toolResultPayload(toolResultEvent);
        }
        if (event instanceof AgentEvent.DoneEvent doneEvent) {
            return Map.of("finishReason", doneEvent.finishReason());
        }
        if (event instanceof AgentEvent.ErrorEvent errorEvent) {
            return Map.of(
                    "message", errorEvent.message(),
                    "code", errorEvent.code()
            );
        }
        return Map.of();
    }

    private Map<String, Object> toolStartPayload(ToolCallRequest toolCall) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("toolCallId", toolCall.id());
        payload.put("toolName", toolCall.name());
        payload.put("displayName", displayName(toolCall.name()));
        payload.put("arguments", parseJson(toolCall.argumentsJson()));
        return payload;
    }

    private Map<String, Object> toolResultPayload(AgentEvent.ToolResultEvent event) {
        ToolExecutionResult result = event.result();
        ToolCallRequest toolCall = event.toolCall();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("toolCallId", toolCall.id());
        payload.put("toolName", toolCall.name());
        payload.put("result", result.output());
        payload.put("status", result.status().name().toLowerCase(Locale.ROOT));
        payload.put("durationMs", event.durationMs());
        return payload;
    }

    private Object parseJson(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, Object.class);
        } catch (JsonProcessingException e) {
            return json;
        }
    }

    private String displayName(String toolName) {
        if ("knowledge_search".equals(toolName)) {
            return "Knowledge Search";
        }
        return toolName;
    }
}
