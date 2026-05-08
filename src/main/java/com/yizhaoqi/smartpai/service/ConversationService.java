package com.yizhaoqi.smartpai.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yizhaoqi.smartpai.exception.CustomException;
import com.yizhaoqi.smartpai.model.Conversation;
import com.yizhaoqi.smartpai.model.ConversationMessage;
import com.yizhaoqi.smartpai.model.User;
import com.yizhaoqi.smartpai.repository.ConversationMessageRepository;
import com.yizhaoqi.smartpai.repository.ConversationRepository;
import com.yizhaoqi.smartpai.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class ConversationService {

    @Autowired
    private ConversationRepository conversationRepository;
    private static final Logger logger = LoggerFactory.getLogger(ConversationService.class);
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private ConversationMessageRepository conversationMessageRepository;
    @Autowired
    private ObjectMapper objectMapper;

    /**
     * 记录用户的对话历史。
     *
     * @param username 用户名
     * @param question 用户提问内容
     * @param answer 系统回答内容
     */
    public void recordConversation(String username, String question, String answer) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new CustomException("User not found", HttpStatus.NOT_FOUND));

        Conversation conversation = new Conversation();
        conversation.setUser(user);
        conversation.setQuestion(question);
        conversation.setAnswer(answer);

        conversationRepository.save(conversation);
    }

    /**
     * 查询用户的对话历史。
     *
     * @param username 用户名
     * @param startDate 起始日期（可选）
     * @param endDate 结束日期（可选）
     * @return 符合条件的对话记录列表
     */
    public List<Conversation> getConversations(String username, LocalDateTime startDate, LocalDateTime endDate) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new CustomException("User not found", HttpStatus.NOT_FOUND));

        // 检查用户角色，如果是管理员且username参数为"all"，则返回所有对话历史
        if (user.getRole() == User.Role.ADMIN && "all".equals(username)) {
            if (startDate != null && endDate != null) {
                return conversationRepository.findByTimestampBetween(startDate, endDate);
            } else {
                return conversationRepository.findAll();
            }
        } else {
            // 普通用户只能查看自己的对话历史
            if (startDate != null && endDate != null) {
                return conversationRepository.findByUserIdAndTimestampBetween(
                        user.getId(), startDate, endDate);
            } else {
                return conversationRepository.findByUserId(user.getId());
            }
        }
    }
    
    /**
     * 管理员查询所有用户的对话历史。
     *
     * @param adminUsername 管理员用户名
     * @param targetUsername 目标用户名（可选，如果提供则只查询该用户的对话历史）
     * @param startDate 起始日期（可选）
     * @param endDate 结束日期（可选）
     * @return 符合条件的对话记录列表
     */
    public List<Conversation> getAllConversations(String adminUsername, String targetUsername, 
                                                 LocalDateTime startDate, LocalDateTime endDate) {
        User admin = userRepository.findByUsername(adminUsername)
                .orElseThrow(() -> new CustomException("Admin not found", HttpStatus.NOT_FOUND));
        
        // 验证用户是否为管理员
        if (admin.getRole() != User.Role.ADMIN) {
            throw new CustomException("Unauthorized access", HttpStatus.FORBIDDEN);
        }
        
        // 如果指定了目标用户，则只查询该用户的对话历史
        if (targetUsername != null && !targetUsername.isEmpty()) {
            User targetUser = userRepository.findByUsername(targetUsername)
                    .orElseThrow(() -> new CustomException("Target user not found", HttpStatus.NOT_FOUND));
            
            if (startDate != null && endDate != null) {
                return conversationRepository.findByUserIdAndTimestampBetween(
                        targetUser.getId(), startDate, endDate);
            } else {
                return conversationRepository.findByUserId(targetUser.getId());
            }
        } else {
            // 否则查询所有用户的对话历史
            if (startDate != null && endDate != null) {
                return conversationRepository.findByTimestampBetween(startDate, endDate);
            } else {
                return conversationRepository.findAll();
            }
        }
    }

    /**
     * 获取用户的所有会话列表
     *
     * @param username 用户名
     * @return 会话列表，每个会话包含 conversationId、title、lastUpdate
     */
    public List<Map<String, Object>> getUserConversationList(String username) {
        User user = userRepository
                .findByUsername(username)
                .orElseThrow(() -> new CustomException("User not found", HttpStatus.NOT_FOUND));

        List<Object[]> results = conversationRepository.findUserConversationList(user.getId());
        return formatConversationRows(results);
    }

    public List<Map<String, Object>> getUserConversationList(String username, Long agentId) {
        User user = userRepository
                .findByUsername(username)
                .orElseThrow(() -> new CustomException("User not found", HttpStatus.NOT_FOUND));

        List<Object[]> results = agentId == null
                ? conversationRepository.findUserConversationList(user.getId())
                : conversationRepository.findUserConversationListByAgent(user.getId(), agentId);
        return formatConversationRows(results);
    }

    public List<Map<String, Object>> getConversationMessages(String username, String conversationId) {
        User user = userRepository
                .findByUsername(username)
                .orElseThrow(() -> new CustomException("User not found", HttpStatus.NOT_FOUND));
        List<ConversationMessage> messages = conversationMessageRepository.findByConversationIdOrderBySequenceNo(conversationId);
        boolean canRead = messages.stream().allMatch(message -> user.getId().equals(message.getUserId()))
                || user.getRole() == User.Role.ADMIN;
        if (!canRead) {
            throw new CustomException("No permission to access conversation messages", HttpStatus.FORBIDDEN);
        }
        return messages.stream().map(this::toMessageResponse).toList();
    }

    private List<Map<String, Object>> formatConversationRows(List<Object[]> results) {
        logger.debug("查询到 {} 条原始会话记录", results.size());

        List<Map<String, Object>> conversations = new ArrayList<>();
        for (Object[] row : results) {
            Map<String, Object> conv = new HashMap<>();
            conv.put("conversationId", row[0]);
            conv.put("title", row[1]);

            Object lastUpdateObj = row[2];
            String lastUpdate = lastUpdateObj != null ? lastUpdateObj.toString() : null;
            conv.put("lastUpdate", lastUpdate);

            logger.debug("会话数据 - ID: {}, 标题: {}, 最后更新: {}", row[0], row[1], lastUpdate);
            conversations.add(conv);
        }

        logger.debug("转换后的会话列表大小: {}", conversations.size());
        return conversations;
    }

    private Map<String, Object> toMessageResponse(ConversationMessage message) {
        Map<String, Object> response = new HashMap<>();
        response.put("id", message.getId());
        response.put("conversationId", message.getConversationId());
        response.put("userId", message.getUserId());
        response.put("agentId", message.getAgentId());
        response.put("runId", message.getRunId());
        response.put("role", message.getRole().name().toLowerCase(java.util.Locale.ROOT));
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
