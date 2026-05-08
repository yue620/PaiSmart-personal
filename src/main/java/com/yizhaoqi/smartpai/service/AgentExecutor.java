package com.yizhaoqi.smartpai.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yizhaoqi.smartpai.client.ai.AiChatRequest;
import com.yizhaoqi.smartpai.client.ai.AiClient;
import com.yizhaoqi.smartpai.client.ai.AiStreamEvent;
import com.yizhaoqi.smartpai.client.ai.GenerationParams;
import com.yizhaoqi.smartpai.client.ai.ToolCallRequest;
import com.yizhaoqi.smartpai.client.ai.ToolDefinition;
import com.yizhaoqi.smartpai.model.Agent;
import com.yizhaoqi.smartpai.model.ModelProvider;
import com.yizhaoqi.smartpai.model.User;
import com.yizhaoqi.smartpai.tool.ToolExecutionContext;
import com.yizhaoqi.smartpai.tool.ToolExecutionResult;
import com.yizhaoqi.smartpai.tool.ToolRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.Disposable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

@Service
public class AgentExecutor {

    private static final Logger logger = LoggerFactory.getLogger(AgentExecutor.class);
    private static final int MAX_ITERATIONS = 10;
    private static final int MAX_TOOL_RESULT_CHARS = 12_000;
    private static final Duration LLM_ROUND_TIMEOUT = Duration.ofMinutes(3);

    private final AgentService agentService;
    private final ToolRegistry toolRegistry;
    private final ConversationMemoryService memoryService;
    private final ObjectMapper objectMapper;

    public AgentExecutor(AgentService agentService,
                         ToolRegistry toolRegistry,
                         ConversationMemoryService memoryService,
                         ObjectMapper objectMapper) {
        this.agentService = agentService;
        this.toolRegistry = toolRegistry;
        this.memoryService = memoryService;
        this.objectMapper = objectMapper;
    }

    public void execute(AgentRunRequest request, AgentRunHandle handle, AgentEventPublisher publisher) {
        User user = request.user();
        try {
            AgentService.ResolvedAgent resolved = agentService.resolveAgent(user, request.agentId());
            Agent agent = resolved.agent();
            ModelProvider provider = resolved.provider();

            publisher.publish(new AgentEvent.RunStartedEvent(request.runId(), request.conversationId(), agent.getId()));

            List<Map<String, Object>> messages = new ArrayList<>();
            if (agent.getSystemPrompt() != null && !agent.getSystemPrompt().isBlank()) {
                messages.add(Map.of("role", "system", "content", agent.getSystemPrompt()));
            }
            messages.addAll(memoryService.getHistory(request.conversationId()));
            memoryService.ensureChatSession(user, agent.getId(), request.conversationId(), request.userMessage());
            memoryService.saveUserMessage(request.conversationId(), user.getId(), agent.getId(), request.runId(), request.userMessage());
            messages.add(Map.of("role", "user", "content", request.userMessage()));

            ToolExecutionContext toolContext = buildToolContext(request, agent);
            List<ToolDefinition> tools = modelSupportsTools(provider, agent.getModelName())
                    ? toolRegistry.getDefinitions(toolContext)
                    : List.of();

            int iteration = 0;
            while (iteration < MAX_ITERATIONS) {
                if (handle.isCancelled()) {
                    publishStopped(request, publisher);
                    return;
                }
                iteration++;

                RoundResult round = consumeStreamingRound(resolved.client(), agent, messages, tools, handle,
                        request.runId(), request.conversationId(), publisher);
                if (handle.isCancelled()) {
                    publishStopped(request, publisher);
                    return;
                }
                if (round.hasError()) {
                    memoryService.saveAssistantMessage(request.conversationId(), user.getId(), agent.getId(), request.runId(), round);
                    publisher.publish(new AgentEvent.ErrorEvent(
                            request.runId(),
                            request.conversationId(),
                            safeErrorMessage(round.error()),
                            "PROVIDER_ERROR"
                    ));
                    return;
                }

                messages.add(round.toAssistantMessage());
                if (round.hasToolCalls()) {
                    memoryService.saveAssistantToolCallMessage(request.conversationId(), user.getId(), agent.getId(), request.runId(), round);
                    executeToolCalls(request, agent, round.toolCalls(), toolContext, messages, handle, publisher);
                    continue;
                }

                memoryService.saveAssistantMessage(request.conversationId(), user.getId(), agent.getId(), request.runId(), round);
                publisher.publish(new AgentEvent.DoneEvent(
                        request.runId(),
                        request.conversationId(),
                        finishReason(round.finishReason())
                ));
                return;
            }

            publisher.publish(new AgentEvent.ErrorEvent(
                    request.runId(),
                    request.conversationId(),
                    "Reached maximum agent iteration limit",
                    "MAX_ITERATIONS"
            ));
        } catch (Exception e) {
            logger.error("Agent execution failed, runId={}", request.runId(), e);
            publisher.publish(new AgentEvent.ErrorEvent(
                    request.runId(),
                    request.conversationId(),
                    safeErrorMessage(e),
                    "AGENT_ERROR"
            ));
        }
    }

    private void executeToolCalls(AgentRunRequest request,
                                  Agent agent,
                                  List<ToolCallRequest> toolCalls,
                                  ToolExecutionContext toolContext,
                                  List<Map<String, Object>> messages,
                                  AgentRunHandle handle,
                                  AgentEventPublisher publisher) {
        for (ToolCallRequest toolCall : toolCalls) {
            if (handle.isCancelled()) {
                publishStopped(request, publisher);
                return;
            }

            publisher.publish(new AgentEvent.ToolStartEvent(request.runId(), request.conversationId(), toolCall));
            long startedAt = System.nanoTime();
            ToolExecutionResult result;
            try {
                result = toolRegistry.execute(toolCall.name(), toolCall.argumentsJson(), toolContext);
            } catch (Exception e) {
                result = ToolExecutionResult.error(safeErrorMessage(e));
            }
            long durationMs = Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
            result = truncateResult(result);

            if (result.contextModifiers() != null) {
                toolContext.applyModifiers(result.contextModifiers());
            }

            memoryService.saveToolMessage(
                    request.conversationId(),
                    request.user().getId(),
                    agent.getId(),
                    request.runId(),
                    toolCall,
                    result,
                    durationMs
            );
            messages.add(toToolMessage(toolCall, result.output()));
            publisher.publish(new AgentEvent.ToolResultEvent(
                    request.runId(),
                    request.conversationId(),
                    toolCall,
                    result,
                    durationMs
            ));
        }
    }

    private RoundResult consumeStreamingRound(AiClient client,
                                              Agent agent,
                                              List<Map<String, Object>> messages,
                                              List<ToolDefinition> tools,
                                              AgentRunHandle handle,
                                              String runId,
                                              String conversationId,
                                              AgentEventPublisher publisher) throws InterruptedException {
        RoundAggregator aggregator = new RoundAggregator();
        CountDownLatch done = new CountDownLatch(1);
        AiChatRequest chatRequest = new AiChatRequest(
                agent.getModelName(),
                messages,
                tools,
                new GenerationParams(agent.getTemperature(), agent.getTopP(), agent.getMaxTokens()),
                true
        );

        Disposable subscription = client.streamChat(chatRequest)
                .doFinally(signalType -> done.countDown())
                .subscribe(
                        event -> {
                            aggregator.accept(event);
                            if (event instanceof AiStreamEvent.TextDelta textDelta) {
                                publisher.publish(new AgentEvent.TextChunkEvent(runId, conversationId, textDelta.content()));
                            }
                        },
                        error -> aggregator.accept(new AiStreamEvent.StreamError(error))
                );
        handle.setCurrentSubscription(subscription);
        boolean completed = done.await(LLM_ROUND_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        handle.clearCurrentSubscription(subscription);
        if (!completed) {
            subscription.dispose();
            aggregator.accept(new AiStreamEvent.StreamError(new IllegalStateException("LLM round timed out")));
        }
        return aggregator.toResult();
    }

    private ToolExecutionContext buildToolContext(AgentRunRequest request, Agent agent) {
        return new ToolExecutionContext(
                request.user().getId().toString(),
                agent.getId(),
                request.conversationId(),
                readStringList(agent.getEnabledTools()),
                readMap(agent.getToolConfig()),
                List.of()
        );
    }

    private boolean modelSupportsTools(ModelProvider provider, String modelName) {
        List<Map<String, Object>> models = readListOfMaps(provider.getModels());
        for (Map<String, Object> model : models) {
            Object name = model.get("name");
            if (name != null && name.toString().equals(modelName)) {
                return Boolean.TRUE.equals(model.get("supportsTools"));
            }
        }
        return false;
    }

    private Map<String, Object> toToolMessage(ToolCallRequest toolCall, String output) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "tool");
        message.put("tool_call_id", toolCall.id());
        message.put("name", toolCall.name());
        message.put("content", output == null ? "" : output);
        return message;
    }

    private ToolExecutionResult truncateResult(ToolExecutionResult result) {
        if (result.output() == null || result.output().length() <= MAX_TOOL_RESULT_CHARS) {
            return result;
        }
        String truncated = result.output().substring(0, MAX_TOOL_RESULT_CHARS) + "\n[truncated]";
        return new ToolExecutionResult(truncated, result.status(), result.contextModifiers());
    }

    private void publishStopped(AgentRunRequest request, AgentEventPublisher publisher) {
        publisher.publish(new AgentEvent.StoppedEvent(request.runId(), request.conversationId()));
    }

    private String finishReason(AiStreamEvent.FinishReason finishReason) {
        return finishReason == null ? "stop" : finishReason.name().toLowerCase(Locale.ROOT);
    }

    private String safeErrorMessage(Throwable error) {
        if (error == null || error.getMessage() == null || error.getMessage().isBlank()) {
            return "Agent execution failed";
        }
        if (error instanceof WebClientResponseException responseEx) {
            String body = responseEx.getResponseBodyAsString();
            if (!body.isBlank()) {
                return responseEx.getStatusCode() + ": " + body;
            }
        }
        return error.getMessage();
    }

    private List<String> readStringList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<?> values = objectMapper.readValue(json, List.class);
            return values.stream()
                    .filter(value -> value != null && !value.toString().isBlank())
                    .map(Object::toString)
                    .toList();
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }

    private Map<String, Object> readMap(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            return Map.of();
        }
    }

    private List<Map<String, Object>> readListOfMaps(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }
}
