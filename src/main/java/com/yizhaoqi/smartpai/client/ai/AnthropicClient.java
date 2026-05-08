package com.yizhaoqi.smartpai.client.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Anthropic Messages API streaming client.
 */
public class AnthropicClient implements AiClient {

    private static final Logger logger = LoggerFactory.getLogger(AnthropicClient.class);
    private static final String DEFAULT_ANTHROPIC_VERSION = "2023-06-01";

    private final WebClient webClient;
    private final ObjectMapper objectMapper;

    public AnthropicClient(String baseUrl, String apiKey) {
        this(baseUrl, apiKey, DEFAULT_ANTHROPIC_VERSION, new ObjectMapper());
    }

    public AnthropicClient(String baseUrl, String apiKey, String anthropicVersion, ObjectMapper objectMapper) {
        WebClient.Builder builder = WebClient.builder()
                .baseUrl(baseUrl)
                .defaultHeader("anthropic-version", anthropicVersion);
        if (apiKey != null && !apiKey.trim().isEmpty()) {
            builder.defaultHeader("x-api-key", apiKey);
        }
        this.webClient = builder.build();
        this.objectMapper = objectMapper;
    }

    @Override
    public Flux<AiStreamEvent> streamChat(AiChatRequest request) {
        return Flux.defer(() -> {
            Map<Integer, ToolUseAccumulator> toolUses = new LinkedHashMap<>();
            StreamState streamState = new StreamState();
            return webClient.post()
                    .uri("/v1/messages")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.TEXT_EVENT_STREAM)
                    .bodyValue(buildRequest(request))
                    .retrieve()
                    .bodyToFlux(new ParameterizedTypeReference<ServerSentEvent<String>>() {
                    })
                    .flatMapIterable(event -> processEvent(event, toolUses, streamState))
                    .onErrorResume(error -> {
                        if (error instanceof WebClientResponseException responseEx) {
                            logger.error("Anthropic stream request failed: {} - Response: {}",
                                    responseEx.getStatusCode(), responseEx.getResponseBodyAsString(), error);
                        } else {
                            logger.error("Anthropic stream request failed: {}", error.getMessage(), error);
                        }
                        return Flux.just(new AiStreamEvent.StreamError(error));
                    });
        });
    }

    private Map<String, Object> buildRequest(AiChatRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", request.model());
        body.put("stream", true);
        body.put("messages", toAnthropicMessages(request.messages()));

        String system = extractSystemPrompt(request.messages());
        if (system != null && !system.isBlank()) {
            body.put("system", system);
        }

        GenerationParams params = request.generationParams();
        body.put("max_tokens", params != null && params.maxTokens() != null ? params.maxTokens() : 4096);
        if (params != null) {
            if (params.temperature() != null) {
                body.put("temperature", params.temperature());
            }
            if (params.topP() != null) {
                body.put("top_p", params.topP());
            }
        }

        if (request.tools() != null && !request.tools().isEmpty()) {
            body.put("tools", request.tools().stream().map(this::toAnthropicTool).toList());
        }
        return body;
    }

    private List<Map<String, Object>> toAnthropicMessages(List<Map<String, Object>> messages) {
        if (messages == null || messages.isEmpty()) {
            return List.of();
        }

        List<Map<String, Object>> converted = new ArrayList<>();
        for (Map<String, Object> message : messages) {
            Object roleObject = message.get("role");
            String role = roleObject == null ? "" : roleObject.toString();
            if ("system".equalsIgnoreCase(role)) {
                continue;
            }

            Map<String, Object> convertedMessage = new LinkedHashMap<>(message);
            convertedMessage.put("role", normalizeRole(role));
            converted.add(convertedMessage);
        }
        return converted;
    }

    private String normalizeRole(String role) {
        if ("assistant".equalsIgnoreCase(role)) {
            return "assistant";
        }
        return "user";
    }

    private String extractSystemPrompt(List<Map<String, Object>> messages) {
        if (messages == null) {
            return null;
        }
        return messages.stream()
                .filter(message -> "system".equalsIgnoreCase(String.valueOf(message.get("role"))))
                .map(message -> message.get("content"))
                .filter(content -> content != null)
                .map(Object::toString)
                .findFirst()
                .orElse(null);
    }

    private Map<String, Object> toAnthropicTool(ToolDefinition tool) {
        Map<String, Object> wrapper = new LinkedHashMap<>();
        wrapper.put("name", tool.name());
        wrapper.put("description", tool.description());
        wrapper.put("input_schema", tool.parameters());
        return wrapper;
    }

    private List<AiStreamEvent> processEvent(ServerSentEvent<String> event,
                                             Map<Integer, ToolUseAccumulator> toolUses,
                                             StreamState streamState) {
        List<AiStreamEvent> events = new ArrayList<>();
        String data = event.data();
        if (data == null || data.isBlank()) {
            return events;
        }

        try {
            JsonNode root = objectMapper.readTree(data);
            String type = root.path("type").asText(event.event());

            switch (type) {
                case "content_block_start" -> handleContentBlockStart(root, toolUses);
                case "content_block_delta" -> handleContentBlockDelta(root, toolUses, events);
                case "content_block_stop" -> handleContentBlockStop(root, toolUses, events);
                case "message_delta" -> {
                    streamState.finishReason = mapStopReason(root.path("delta").path("stop_reason").asText(null));
                    streamState.usage = parseUsage(root.path("usage"));
                }
                case "message_stop" -> events.add(new AiStreamEvent.StreamCompleted(
                        streamState.usage,
                        streamState.finishReason == null ? AiStreamEvent.FinishReason.STOP : streamState.finishReason
                ));
                case "error" -> events.add(new AiStreamEvent.StreamError(
                        new IllegalStateException(root.path("error").path("message").asText("Anthropic stream error"))
                ));
                default -> {
                    // message_start, ping and metadata events do not affect the unified stream.
                }
            }
        } catch (Exception e) {
            logger.error("Failed to parse Anthropic stream event: {}", data, e);
            events.add(new AiStreamEvent.StreamError(e));
        }
        return events;
    }

    private void handleContentBlockStart(JsonNode root, Map<Integer, ToolUseAccumulator> toolUses) {
        JsonNode contentBlock = root.path("content_block");
        if (!"tool_use".equals(contentBlock.path("type").asText())) {
            return;
        }

        int index = root.path("index").asInt(0);
        ToolUseAccumulator accumulator = toolUses.computeIfAbsent(index, ToolUseAccumulator::new);
        accumulator.id = contentBlock.path("id").asText(null);
        accumulator.name = contentBlock.path("name").asText(null);

        JsonNode input = contentBlock.path("input");
        if (!input.isMissingNode() && !input.isNull() && input.size() > 0) {
            accumulator.arguments.append(input.toString());
        }
    }

    private void handleContentBlockDelta(JsonNode root,
                                         Map<Integer, ToolUseAccumulator> toolUses,
                                         List<AiStreamEvent> events) {
        JsonNode delta = root.path("delta");
        String type = delta.path("type").asText("");

        if ("text_delta".equals(type)) {
            String text = delta.path("text").asText("");
            if (!text.isEmpty()) {
                events.add(new AiStreamEvent.TextDelta(text));
            }
            return;
        }

        if ("input_json_delta".equals(type)) {
            int index = root.path("index").asInt(0);
            ToolUseAccumulator accumulator = toolUses.computeIfAbsent(index, ToolUseAccumulator::new);
            String partialJson = delta.path("partial_json").asText("");
            if (!partialJson.isEmpty()) {
                accumulator.arguments.append(partialJson);
            }
            events.add(new AiStreamEvent.ToolCallDelta(accumulator.id, accumulator.name, partialJson, index));
        }
    }

    private void handleContentBlockStop(JsonNode root,
                                        Map<Integer, ToolUseAccumulator> toolUses,
                                        List<AiStreamEvent> events) {
        int index = root.path("index").asInt(0);
        ToolUseAccumulator accumulator = toolUses.get(index);
        if (accumulator != null && accumulator.name != null) {
            events.add(accumulator.toCompletedEvent());
        }
    }

    private AiStreamEvent.Usage parseUsage(JsonNode usageNode) {
        if (usageNode == null || usageNode.isMissingNode() || usageNode.isNull()) {
            return null;
        }
        Integer outputTokens = usageNode.path("output_tokens").isMissingNode() ? null : usageNode.path("output_tokens").asInt();
        return new AiStreamEvent.Usage(null, outputTokens, outputTokens);
    }

    private AiStreamEvent.FinishReason mapStopReason(String stopReason) {
        if (stopReason == null || stopReason.isBlank() || "null".equals(stopReason)) {
            return null;
        }
        return switch (stopReason) {
            case "end_turn", "stop_sequence" -> AiStreamEvent.FinishReason.STOP;
            case "tool_use" -> AiStreamEvent.FinishReason.TOOL_CALLS;
            case "max_tokens" -> AiStreamEvent.FinishReason.LENGTH;
            default -> AiStreamEvent.FinishReason.UNKNOWN;
        };
    }

    private static class ToolUseAccumulator {
        private final Integer index;
        private final StringBuilder arguments = new StringBuilder();
        private String id;
        private String name;

        private ToolUseAccumulator(Integer index) {
            this.index = index;
        }

        private AiStreamEvent.ToolCallCompleted toCompletedEvent() {
            return new AiStreamEvent.ToolCallCompleted(id, name, arguments.toString(), index);
        }
    }

    private static class StreamState {
        private AiStreamEvent.FinishReason finishReason;
        private AiStreamEvent.Usage usage;
    }
}
