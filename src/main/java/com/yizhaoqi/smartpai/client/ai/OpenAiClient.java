package com.yizhaoqi.smartpai.client.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * OpenAI-compatible streaming chat client.
 */
public class OpenAiClient implements AiClient {

    private static final Logger logger = LoggerFactory.getLogger(OpenAiClient.class);

    private final WebClient webClient;
    private final ObjectMapper objectMapper;

    public OpenAiClient(String baseUrl, String apiKey) {
        this(baseUrl, apiKey, new ObjectMapper());
    }

    public OpenAiClient(String baseUrl, String apiKey, ObjectMapper objectMapper) {
        WebClient.Builder builder = WebClient.builder().baseUrl(baseUrl);
        if (apiKey != null && !apiKey.trim().isEmpty()) {
            builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey);
        }
        this.webClient = builder.build();
        this.objectMapper = objectMapper;
    }

    @Override
    public Flux<AiStreamEvent> streamChat(AiChatRequest request) {
        return Flux.defer(() -> {
            Map<Integer, ToolCallAccumulator> toolCalls = new LinkedHashMap<>();
            return webClient.post()
                    .uri("/chat/completions")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.TEXT_EVENT_STREAM)
                    .bodyValue(buildRequest(request))
                    .retrieve()
                    .bodyToFlux(String.class)
                    .flatMapIterable(chunk -> processChunk(chunk, toolCalls))
                    .onErrorResume(error -> {
                        if (error instanceof WebClientResponseException responseEx) {
                            logger.error("OpenAI-compatible stream request failed: {} - Response: {}",
                                    responseEx.getStatusCode(), responseEx.getResponseBodyAsString(), error);
                        } else {
                            logger.error("OpenAI-compatible stream request failed: {}", error.getMessage(), error);
                        }
                        return Flux.just(new AiStreamEvent.StreamError(error));
                    });
        });
    }

    private Map<String, Object> buildRequest(AiChatRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", request.model());
        body.put("messages", request.messages());
        body.put("stream", true);

        GenerationParams params = request.generationParams();
        if (params != null) {
            if (params.temperature() != null) {
                body.put("temperature", params.temperature());
            }
            if (params.topP() != null) {
                body.put("top_p", params.topP());
            }
            if (params.maxTokens() != null) {
                body.put("max_tokens", params.maxTokens());
            }
        }

        if (request.tools() != null && !request.tools().isEmpty()) {
            body.put("tools", request.tools().stream().map(this::toOpenAiTool).toList());
        }
        return body;
    }

    private Map<String, Object> toOpenAiTool(ToolDefinition tool) {
        Map<String, Object> function = new LinkedHashMap<>();
        function.put("name", tool.name());
        function.put("description", tool.description());
        function.put("parameters", tool.parameters());

        Map<String, Object> wrapper = new LinkedHashMap<>();
        wrapper.put("type", "function");
        wrapper.put("function", function);
        return wrapper;
    }

    private List<AiStreamEvent> processChunk(String rawChunk, Map<Integer, ToolCallAccumulator> toolCalls) {
        List<AiStreamEvent> events = new ArrayList<>();
        for (String chunk : normalizeChunks(rawChunk)) {
            if (chunk.isBlank() || "[DONE]".equals(chunk)) {
                continue;
            }
            try {
                JsonNode root = objectMapper.readTree(chunk);
                JsonNode choices = root.path("choices");
                if (!choices.isArray() || choices.isEmpty()) {
                    continue;
                }

                JsonNode usage = root.path("usage");
                for (JsonNode choice : choices) {
                    JsonNode delta = choice.path("delta");
                    String reasoningContent = delta.path("reasoning_content").asText("");
                    if (!reasoningContent.isEmpty()) {
                        events.add(new AiStreamEvent.ReasoningDelta(reasoningContent));
                    }

                    String content = delta.path("content").asText("");
                    if (!content.isEmpty()) {
                        events.add(new AiStreamEvent.TextDelta(content));
                    }

                    JsonNode toolCallDeltas = delta.path("tool_calls");
                    if (toolCallDeltas.isArray()) {
                        processToolCallDeltas(toolCallDeltas, toolCalls, events);
                    }

                    AiStreamEvent.FinishReason finishReason = mapFinishReason(choice.path("finish_reason").asText(null));
                    if (finishReason != null) {
                        if (finishReason == AiStreamEvent.FinishReason.TOOL_CALLS) {
                            toolCalls.values().stream()
                                    .map(ToolCallAccumulator::toCompletedEvent)
                                    .forEach(events::add);
                        }
                        if (finishReason == AiStreamEvent.FinishReason.CONTENT_FILTER) {
                            events.add(new AiStreamEvent.StreamError(new IllegalStateException("Content filtered by provider")));
                        } else {
                            events.add(new AiStreamEvent.StreamCompleted(parseUsage(usage), finishReason));
                        }
                    }
                }
            } catch (Exception e) {
                logger.error("Failed to parse OpenAI-compatible stream chunk: {}", chunk, e);
                events.add(new AiStreamEvent.StreamError(e));
            }
        }
        return events;
    }

    private List<String> normalizeChunks(String rawChunk) {
        if (rawChunk == null) {
            return List.of();
        }

        List<String> chunks = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String line : rawChunk.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                if (!current.isEmpty()) {
                    chunks.add(current.toString());
                    current.setLength(0);
                }
                continue;
            }
            if (trimmed.startsWith("data:")) {
                trimmed = trimmed.substring("data:".length()).trim();
            }
            if (!trimmed.isEmpty()) {
                if (!current.isEmpty()) {
                    current.append('\n');
                }
                current.append(trimmed);
            }
        }
        if (!current.isEmpty()) {
            chunks.add(current.toString());
        }
        return chunks.isEmpty() ? List.of(rawChunk.trim()) : chunks;
    }

    private void processToolCallDeltas(JsonNode toolCallDeltas,
                                       Map<Integer, ToolCallAccumulator> toolCalls,
                                       List<AiStreamEvent> events) {
        for (JsonNode toolCallDelta : toolCallDeltas) {
            int index = toolCallDelta.path("index").asInt(0);
            ToolCallAccumulator accumulator = toolCalls.computeIfAbsent(index, ToolCallAccumulator::new);

            String id = toolCallDelta.path("id").asText(null);
            if (id != null && !id.isBlank()) {
                accumulator.id = id;
            }

            JsonNode function = toolCallDelta.path("function");
            String name = function.path("name").asText(null);
            if (name != null && !name.isBlank()) {
                accumulator.name = name;
            }

            String argumentsDelta = function.path("arguments").asText("");
            if (!argumentsDelta.isEmpty()) {
                accumulator.arguments.append(argumentsDelta);
            }

            events.add(new AiStreamEvent.ToolCallDelta(
                    accumulator.id,
                    accumulator.name,
                    argumentsDelta,
                    index
            ));
        }
    }

    private AiStreamEvent.Usage parseUsage(JsonNode usageNode) {
        if (usageNode == null || usageNode.isMissingNode() || usageNode.isNull()) {
            return null;
        }
        return new AiStreamEvent.Usage(
                usageNode.path("prompt_tokens").isMissingNode() ? null : usageNode.path("prompt_tokens").asInt(),
                usageNode.path("completion_tokens").isMissingNode() ? null : usageNode.path("completion_tokens").asInt(),
                usageNode.path("total_tokens").isMissingNode() ? null : usageNode.path("total_tokens").asInt()
        );
    }

    private AiStreamEvent.FinishReason mapFinishReason(String finishReason) {
        if (finishReason == null || finishReason.isBlank() || "null".equals(finishReason)) {
            return null;
        }
        return switch (finishReason) {
            case "stop" -> AiStreamEvent.FinishReason.STOP;
            case "tool_calls" -> AiStreamEvent.FinishReason.TOOL_CALLS;
            case "length" -> AiStreamEvent.FinishReason.LENGTH;
            case "content_filter" -> AiStreamEvent.FinishReason.CONTENT_FILTER;
            default -> AiStreamEvent.FinishReason.UNKNOWN;
        };
    }

    private static class ToolCallAccumulator {
        private final Integer index;
        private final StringBuilder arguments = new StringBuilder();
        private String id;
        private String name;

        private ToolCallAccumulator(Integer index) {
            this.index = index;
        }

        private AiStreamEvent.ToolCallCompleted toCompletedEvent() {
            return new AiStreamEvent.ToolCallCompleted(id, name, arguments.toString(), index);
        }
    }
}
