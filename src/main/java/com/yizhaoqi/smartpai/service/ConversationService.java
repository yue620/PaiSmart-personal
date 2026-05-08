package com.yizhaoqi.smartpai.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yizhaoqi.smartpai.exception.CustomException;
import com.yizhaoqi.smartpai.model.ChatSession;
import com.yizhaoqi.smartpai.model.ConversationMessage;
import com.yizhaoqi.smartpai.model.User;
import com.yizhaoqi.smartpai.repository.ChatSessionRepository;
import com.yizhaoqi.smartpai.repository.ConversationMessageRepository;
import com.yizhaoqi.smartpai.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class ConversationService {

    private final ChatSessionRepository chatSessionRepository;
    private final ConversationMessageRepository conversationMessageRepository;
    private final UserRepository userRepository;
    private final ObjectMapper objectMapper;

    public ConversationService(ChatSessionRepository chatSessionRepository,
                               ConversationMessageRepository conversationMessageRepository,
                               UserRepository userRepository,
                               ObjectMapper objectMapper) {
        this.chatSessionRepository = chatSessionRepository;
        this.conversationMessageRepository = conversationMessageRepository;
        this.userRepository = userRepository;
        this.objectMapper = objectMapper;
    }

    public List<Map<String, Object>> getUserConversationList(String username) {
        User user = findUser(username);
        return chatSessionRepository.findByUserIdOrderByUpdatedAtDesc(user.getId())
                .stream().map(this::toSessionResponse).toList();
    }

    public List<Map<String, Object>> getUserConversationList(String username, Long agentId) {
        User user = findUser(username);
        List<ChatSession> sessions = agentId == null
                ? chatSessionRepository.findByUserIdOrderByUpdatedAtDesc(user.getId())
                : chatSessionRepository.findByUserIdAndAgentIdOrderByUpdatedAtDesc(user.getId(), agentId);
        return sessions.stream().map(this::toSessionResponse).toList();
    }

    public List<Map<String, Object>> getConversationMessages(String username, String conversationId) {
        User user = findUser(username);
        List<ConversationMessage> messages = conversationMessageRepository.findByConversationIdOrderBySequenceNo(conversationId);
        boolean canRead = messages.stream().allMatch(m -> user.getId().equals(m.getUserId()))
                || user.getRole() == User.Role.ADMIN;
        if (!canRead) {
            throw new CustomException("No permission to access conversation messages", HttpStatus.FORBIDDEN);
        }
        return messages.stream().map(this::toMessageResponse).toList();
    }

    @Transactional
    public void renameConversation(String username, String conversationId, String newTitle) {
        User user = findUser(username);
        ChatSession session = chatSessionRepository.findByConversationId(conversationId)
                .orElseThrow(() -> new CustomException("Conversation not found", HttpStatus.NOT_FOUND));
        if (!session.getUser().getId().equals(user.getId()) && user.getRole() != User.Role.ADMIN) {
            throw new CustomException("No permission", HttpStatus.FORBIDDEN);
        }
        session.setTitle(newTitle);
        chatSessionRepository.save(session);
    }

    @Transactional
    public void deleteConversation(String username, String conversationId) {
        User user = findUser(username);
        ChatSession session = chatSessionRepository.findByConversationId(conversationId)
                .orElseThrow(() -> new CustomException("Conversation not found", HttpStatus.NOT_FOUND));
        if (!session.getUser().getId().equals(user.getId()) && user.getRole() != User.Role.ADMIN) {
            throw new CustomException("No permission", HttpStatus.FORBIDDEN);
        }
        conversationMessageRepository.deleteByConversationId(conversationId);
        chatSessionRepository.deleteByConversationId(conversationId);
    }

    private User findUser(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new CustomException("User not found", HttpStatus.NOT_FOUND));
    }

    private Map<String, Object> toSessionResponse(ChatSession session) {
        Map<String, Object> map = new HashMap<>();
        map.put("conversationId", session.getConversationId());
        map.put("title", session.getTitle());
        map.put("lastUpdate", session.getUpdatedAt() != null ? session.getUpdatedAt().toString() : null);
        return map;
    }

    private Map<String, Object> toMessageResponse(ConversationMessage message) {
        Map<String, Object> response = new HashMap<>();
        response.put("id", message.getId());
        response.put("conversationId", message.getConversationId());
        response.put("userId", message.getUserId());
        response.put("agentId", message.getAgentId());
        response.put("runId", message.getRunId());
        response.put("role", message.getRole().name().toLowerCase(Locale.ROOT));
        response.put("content", message.getContent());
        response.put("sequenceNo", message.getSequenceNo());
        response.put("toolCalls", readJson(message.getToolCalls()));
        response.put("toolCallId", message.getToolCallId());
        response.put("toolName", message.getToolName());
        response.put("toolArguments", readJson(message.getToolArguments()));
        response.put("metadata", readJson(message.getMetadata()));
        response.put("status", message.getStatus() == null ? null : message.getStatus().name());
        response.put("createdAt", message.getCreatedAt());
        return response;
    }

    private Object readJson(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(value, Object.class);
        } catch (JsonProcessingException e) {
            return value;
        }
    }
}
