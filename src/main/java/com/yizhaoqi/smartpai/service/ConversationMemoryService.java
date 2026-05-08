package com.yizhaoqi.smartpai.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yizhaoqi.smartpai.client.ai.ToolCallRequest;
import com.yizhaoqi.smartpai.model.ChatSession;
import com.yizhaoqi.smartpai.model.ConversationMessage;
import com.yizhaoqi.smartpai.model.User;
import com.yizhaoqi.smartpai.repository.ChatSessionRepository;
import com.yizhaoqi.smartpai.repository.ConversationMessageRepository;
import com.yizhaoqi.smartpai.tool.ToolExecutionResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class ConversationMemoryService {

    private static final Logger logger = LoggerFactory.getLogger(ConversationMemoryService.class);
    private static final Duration CACHE_TTL = Duration.ofDays(7);
    private static final int MAX_CACHED_MESSAGES = 40;
    private static final String CACHE_PREFIX = "agent:conversation:";

    private final ConversationMessageRepository conversationMessageRepository;
    private final ChatSessionRepository chatSessionRepository;
    private final RedisTemplate<String, String> redisTemplate;
    private final ObjectMapper objectMapper;

    public ConversationMemoryService(ConversationMessageRepository conversationMessageRepository,
                                     ChatSessionRepository chatSessionRepository,
                                     RedisTemplate<String, String> redisTemplate,
                                     ObjectMapper objectMapper) {
        this.conversationMessageRepository = conversationMessageRepository;
        this.chatSessionRepository = chatSessionRepository;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getHistory(String conversationId) {
        List<Map<String, Object>> cached = readCachedHistory(conversationId);
        if (cached != null) {
            return cached;
        }

        List<ConversationMessage> messages = conversationMessageRepository.findByConversationIdOrderBySequenceNo(conversationId);
        List<Map<String, Object>> history = toChatMessages(messages);
        writeCachedHistory(conversationId, history);
        return history;
    }

    @Transactional
    public ConversationMessage saveUserMessage(String conversationId,
                                               Long userId,
                                               Long agentId,
                                               String runId,
                                               String content) {
        ConversationMessage message = baseMessage(conversationId, userId, agentId, runId);
        message.setRole(ConversationMessage.Role.USER);
        message.setContent(content);
        ConversationMessage saved = conversationMessageRepository.save(message);
        refreshCache(conversationId);
        return saved;
    }

    @Transactional
    public ConversationMessage saveAssistantMessage(String conversationId,
                                                    Long userId,
                                                    Long agentId,
                                                    String runId,
                                                    RoundResult round) {
        ConversationMessage message = baseMessage(conversationId, userId, agentId, runId);
        message.setRole(ConversationMessage.Role.ASSISTANT);
        message.setContent(round.textBuffer());
        message.setMetadata(buildAssistantMetadata(round));
        message.setStatus(round.hasError() ? ConversationMessage.Status.FAILED : ConversationMessage.Status.COMPLETED);
        ConversationMessage saved = conversationMessageRepository.save(message);
        refreshCache(conversationId);
        return saved;
    }

    @Transactional
    public ConversationMessage saveAssistantToolCallMessage(String conversationId,
                                                           Long userId,
                                                           Long agentId,
                                                           String runId,
                                                           RoundResult round) {
        ConversationMessage message = baseMessage(conversationId, userId, agentId, runId);
        message.setRole(ConversationMessage.Role.ASSISTANT);
        message.setContent(round.textBuffer());
        message.setToolCalls(writeJson(round.toAssistantMessage().get("tool_calls")));
        message.setMetadata(buildAssistantMetadata(round));
        message.setStatus(ConversationMessage.Status.COMPLETED);
        ConversationMessage saved = conversationMessageRepository.save(message);
        refreshCache(conversationId);
        return saved;
    }

    @Transactional
    public ConversationMessage saveToolMessage(String conversationId,
                                               Long userId,
                                               Long agentId,
                                               String runId,
                                               ToolCallRequest toolCall,
                                               ToolExecutionResult result,
                                               long durationMs) {
        ConversationMessage message = baseMessage(conversationId, userId, agentId, runId);
        message.setRole(ConversationMessage.Role.TOOL);
        message.setContent(result.output());
        message.setToolCallId(toolCall.id());
        message.setToolName(toolCall.name());
        message.setToolArguments(toolCall.argumentsJson());
        message.setMetadata(writeJson(Map.of(
                "status", result.status().name(),
                "durationMs", durationMs
        )));
        message.setStatus(result.status() == ToolExecutionResult.ToolStatus.SUCCESS
                ? ConversationMessage.Status.COMPLETED
                : ConversationMessage.Status.FAILED);
        ConversationMessage saved = conversationMessageRepository.save(message);
        refreshCache(conversationId);
        return saved;
    }

    @Transactional
    public void ensureChatSession(User user,
                                  Long agentId,
                                  String conversationId,
                                  String userMessage) {
        chatSessionRepository.findByConversationId(conversationId).ifPresentOrElse(
                session -> {
                    // session exists — updatedAt is handled by @UpdateTimestamp
                },
                () -> {
                    ChatSession session = new ChatSession();
                    session.setConversationId(conversationId);
                    session.setUser(user);
                    session.setAgentId(agentId);
                    session.setTitle(generateTitle(userMessage));
                    chatSessionRepository.save(session);
                }
        );
    }

    public List<Map<String, Object>> toChatMessages(List<ConversationMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return List.of();
        }

        List<ConversationMessage> tail = messages.size() > MAX_CACHED_MESSAGES
                ? messages.subList(messages.size() - MAX_CACHED_MESSAGES, messages.size())
                : messages;
        List<Map<String, Object>> chatMessages = new ArrayList<>(tail.size());
        for (ConversationMessage message : tail) {
            chatMessages.add(toChatMessage(message));
        }
        return chatMessages;
    }

    private ConversationMessage baseMessage(String conversationId, Long userId, Long agentId, String runId) {
        ConversationMessage message = new ConversationMessage();
        message.setConversationId(conversationId);
        message.setUserId(userId);
        message.setAgentId(agentId);
        message.setRunId(runId);
        message.setSequenceNo(nextSequenceNo(conversationId));
        message.setStatus(ConversationMessage.Status.COMPLETED);
        return message;
    }

    private int nextSequenceNo(String conversationId) {
        return Math.toIntExact(conversationMessageRepository.countByConversationId(conversationId) + 1);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> toChatMessage(ConversationMessage message) {
        Map<String, Object> chatMessage = new LinkedHashMap<>();
        chatMessage.put("role", message.getRole().name().toLowerCase());
        chatMessage.put("content", message.getContent() == null ? "" : message.getContent());
        if (message.getRole() == ConversationMessage.Role.ASSISTANT) {
            if (message.getToolCalls() != null) {
                chatMessage.put("tool_calls", readJson(message.getToolCalls(), List.of()));
            }
            if (message.getMetadata() != null) {
                Object meta = readJson(message.getMetadata(), Map.of());
                if (meta instanceof Map<?, ?> metaMap) {
                    Object reasoning = metaMap.get("reasoning_content");
                    if (reasoning instanceof String rc && !rc.isEmpty()) {
                        chatMessage.put("reasoning_content", rc);
                    }
                }
            }
        }
        if (message.getRole() == ConversationMessage.Role.TOOL) {
            chatMessage.put("tool_call_id", message.getToolCallId());
            chatMessage.put("name", message.getToolName());
        }
        return chatMessage;
    }

    private String buildAssistantMetadata(RoundResult round) {
        if (round.reasoningContent() == null || round.reasoningContent().isEmpty()) {
            return null;
        }
        return writeJson(Map.of("reasoning_content", round.reasoningContent()));
    }

    private String generateTitle(String userMessage) {
        if (userMessage == null || userMessage.isBlank()) {
            return "New Chat";
        }
        return userMessage.length() <= 10 ? userMessage : userMessage.substring(0, 10);
    }

    private List<Map<String, Object>> readCachedHistory(String conversationId) {
        String json = redisTemplate.opsForValue().get(cacheKey(conversationId));
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            logger.warn("Failed to parse cached conversation history: {}", conversationId, e);
            return null;
        }
    }

    private void refreshCache(String conversationId) {
        List<ConversationMessage> messages = conversationMessageRepository.findByConversationIdOrderBySequenceNo(conversationId);
        writeCachedHistory(conversationId, toChatMessages(messages));
    }

    private void writeCachedHistory(String conversationId, List<Map<String, Object>> history) {
        try {
            redisTemplate.opsForValue().set(cacheKey(conversationId), objectMapper.writeValueAsString(history), CACHE_TTL);
        } catch (JsonProcessingException e) {
            logger.warn("Failed to cache conversation history: {}", conversationId, e);
        }
    }

    private String cacheKey(String conversationId) {
        return CACHE_PREFIX + conversationId;
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Failed to serialize conversation metadata", e);
        }
    }

    private Object readJson(String value, Object fallback) {
        try {
            return objectMapper.readValue(value, Object.class);
        } catch (JsonProcessingException e) {
            return fallback;
        }
    }
}
