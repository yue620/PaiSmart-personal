package com.yizhaoqi.smartpai.handler;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yizhaoqi.smartpai.service.ChatExecutionService;
import com.yizhaoqi.smartpai.utils.JwtUtils;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;

@Component
public class ChatWebSocketHandler extends TextWebSocketHandler {
    
    private static final Logger logger = LoggerFactory.getLogger(ChatWebSocketHandler.class);
    private final ChatExecutionService chatSessionService;
    private final ConcurrentHashMap<String, WebSocketSession> sessions = new ConcurrentHashMap<>();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final JwtUtils jwtUtils;
    
    // 内部指令令牌 - 可以从配置文件读取
    private static final String INTERNAL_CMD_TOKEN = "WSS_STOP_CMD_" + System.currentTimeMillis() % 1000000;

    public ChatWebSocketHandler(ChatExecutionService chatSessionService, JwtUtils jwtUtils) {
        this.chatSessionService = chatSessionService;
        this.jwtUtils = jwtUtils;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        String userId = extractUserId(session);
        sessions.put(userId, session);
        logger.info("WebSocket连接已建立，用户ID: {}，会话ID: {}，URI路径: {}", 
                    userId, session.getId(), session.getUri().getPath());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        String userId = extractUserId(session);
        try {
            String payload = message.getPayload();
            logger.info("接收到消息，用户ID: {}，会话ID: {}，消息长度: {}", 
                       userId, session.getId(), payload.length());
            
            // 检查是否是JSON格式的系统指令
            if (payload.trim().startsWith("{")) {
                try {
                    Map<String, Object> jsonMessage = objectMapper.readValue(payload, Map.class);
                    String messageType = (String) jsonMessage.get("type");
                    String internalToken = (String) jsonMessage.get("_internal_cmd_token");
                    
                    // 只有包含正确内部令牌的停止指令才处理
                    if ("stop".equals(messageType) && INTERNAL_CMD_TOKEN.equals(internalToken)) {
                        String runId = stringValue(jsonMessage.get("runId"));
                        if (runId == null || runId.isBlank()) {
                            sendErrorMessage(session, "停止指令缺少runId");
                            return;
                        }
                        boolean stopped = chatSessionService.stopRun(runId);
                        if (!stopped) {
                            sendErrorMessage(session, "未找到正在运行的任务: " + runId);
                        }
                        return;
                    }

                    // 🔥 处理聊天消息（新格式）
                    if ("message".equals(messageType)) {
                        String content = (String) jsonMessage.get("content");
                        String conversationId = (String) jsonMessage.get("conversationId");
                        Long agentId = longValue(jsonMessage.get("agentId"));
                        String runId = stringValue(jsonMessage.get("runId"));

                        if (content == null || content.trim().isEmpty()) {
                            logger.warn("收到空消息内容，用户ID: {}", userId);
                            sendErrorMessage(session, "消息内容不能为空");
                            return;
                        }

                        if (conversationId == null || conversationId.trim().isEmpty()) {
                            logger.warn("收到空会话ID，用户ID: {}", userId);
                            sendErrorMessage(session, "会话ID不能为空");
                            return;
                        }

                        logger.info("处理聊天消息，用户ID: {}, 会话ID: {}, 内容长度: {}",
                                userId, conversationId, content.length());
                        chatSessionService.processMessage(userId, content, conversationId, agentId, runId, session);
                        return;
                    }

                    // 其他JSON消息格式不符合规范
                    logger.warn("收到不支持的消息类型，用户ID: {}, type: {}", userId, messageType);
                    sendErrorMessage(session, "不支持的消息类型，type必须为'message'或'stop'");
                    return;

                } catch (Exception jsonParseError) {
                    // JSON解析失败
                    logger.warn("JSON解析失败，用户ID: {}, 错误: {}", userId, jsonParseError.getMessage());
                    sendErrorMessage(session, "JSON格式错误");
                    return;
                }
            }

            // 🔥 非JSON格式消息 - 严格模式拒绝
            logger.warn("收到非JSON格式消息，用户ID: {}，消息开头: {}",
                        userId, payload.substring(0, Math.min(50, payload.length())));
            sendErrorMessage(session, "消息格式不正确，必须使用JSON格式: {\"type\":\"message\",\"content\":\"...\",\"conversationId\":\"...\"}");
            
        } catch (Exception e) {
            logger.error("处理消息出错，用户ID: {}，会话ID: {}，错误: {}", 
                        userId, session.getId(), e.getMessage(), e);
            sendErrorMessage(session, "消息处理失败：" + e.getMessage());
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        String userId = extractUserId(session);
        sessions.remove(userId);
        logger.info("WebSocket连接已关闭，用户ID: {}，会话ID: {}，状态: {}", 
                    userId, session.getId(), status);
    }

    private String extractUserId(WebSocketSession session) {
        String path = session.getUri().getPath();
        String[] segments = path.split("/");
        String jwtToken = segments[segments.length - 1];

        // 从JWT令牌中提取用户ID（数据库主键）
        String userId = jwtUtils.extractUserIdFromToken(jwtToken);
        if (userId == null) {
            logger.warn("无法从JWT令牌中提取用户ID，使用令牌作为用户ID: {}", jwtToken);
            return jwtToken;
        }

        logger.debug("从JWT令牌中提取的用户ID: {}", userId);
        return userId;
    }

    private void sendErrorMessage(WebSocketSession session, String errorMessage) {
        try {
            Map<String, String> error = Map.of("error", errorMessage);
            session.sendMessage(new TextMessage(objectMapper.writeValueAsString(error)));
            logger.info("已发送错误消息到会话: {}, 错误: {}", session.getId(), errorMessage);
        } catch (Exception e) {
            logger.error("发送错误消息失败: {}", e.getMessage(), e);
        }
    }
    
    /**
     * 获取内部指令令牌 - 供前端调用
     */
    public static String getInternalCmdToken() {
        return INTERNAL_CMD_TOKEN;
    }

    private String stringValue(Object value) {
        return value == null ? null : value.toString();
    }

    private Long longValue(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return Long.parseLong(value.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }
} 
