package com.yizhaoqi.smartpai.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yizhaoqi.smartpai.exception.CustomException;
import com.yizhaoqi.smartpai.handler.ChatWebSocketHandler;
import com.yizhaoqi.smartpai.service.ChatHandler;
import com.yizhaoqi.smartpai.service.ConversationService;
import com.yizhaoqi.smartpai.utils.JwtUtils;
import com.yizhaoqi.smartpai.utils.LogUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
@RestController
@RequestMapping("/api/v1/chat")
public class ChatController extends TextWebSocketHandler {

    private final ChatHandler chatHandler;
    private final ConversationService conversationService;
    private final JwtUtils jwtUtils;
    private static final Logger logger = LoggerFactory.getLogger(ChatController.class);
    public ChatController(ChatHandler chatHandler,
                         ConversationService conversationService,
                         JwtUtils jwtUtils) {
        this.chatHandler = chatHandler;
        this.conversationService = conversationService;
        this.jwtUtils = jwtUtils;
    }

    /**
     * 获取用户的所有会话列表
     * GET /api/v1/users/conversation/list
     */
    @GetMapping("/list")
    public ResponseEntity<?> getConversationList(@RequestHeader("Authorization") String token) {
        LogUtils.PerformanceMonitor monitor = LogUtils.startPerformanceMonitor("GET_CONVERSATION_LIST");
        String username = null;

        try {
            // 从 token 中提取用户名
            username = jwtUtils.extractUsernameFromToken(token.replace("Bearer ", ""));
            if (username == null || username.isEmpty()) {
                LogUtils.logUserOperation("anonymous", "GET_CONVERSATION_LIST", "token_validation",
                        "FAILED_INVALID_TOKEN");
                monitor.end("获取会话列表失败：无效token");
                throw new CustomException("无效的token", HttpStatus.UNAUTHORIZED);
            }

            LogUtils.logBusiness("GET_CONVERSATION_LIST", username, "开始查询用户会话列表");

            // 调用 Service 获取会话列表
            List<Map<String, Object>> conversations = conversationService.getUserConversationList(username);

            LogUtils.logBusiness("GET_CONVERSATION_LIST", username, "查询到 %d 个会话", conversations.size());

            // 🔥 添加详细日志：打印会话数据
            if (!conversations.isEmpty()) {
                logger.info("会话列表详情: {}", conversations);
            }

            LogUtils.logUserOperation(username, "GET_CONVERSATION_LIST", "conversation_list", "SUCCESS");
            monitor.end("获取会话列表成功");

            // 构建响应
            Map<String, Object> response = new HashMap<>();
            response.put("code", 200);
            response.put("message", "获取会话列表成功");
            response.put("data", conversations);
            response.put("total", conversations.size());

            // 🔥 添加日志：打印最终响应
            logger.info("返回给前端的响应: {}", response);

            return ResponseEntity.ok().body(response);

        } catch (CustomException e) {
            LogUtils.logBusinessError("GET_CONVERSATION_LIST", username, "获取会话列表失败: %s", e, e.getMessage());
            monitor.end("获取会话列表失败: " + e.getMessage());
            return ResponseEntity.status(e.getStatus()).body(Map.of("code", e.getStatus().value(), "message",
                    e.getMessage()));
        } catch (Exception e) {
            LogUtils.logBusinessError("GET_CONVERSATION_LIST", username, "获取会话列表异常: %s", e, e.getMessage());
            monitor.end("获取会话列表异常: " + e.getMessage());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of("code", 500, "message",
                    "服务器内部错误: " + e.getMessage()));
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        String payload = message.getPayload();
        String userId = (String) session.getAttributes().get("userId");
        if (userId == null) {
            userId = session.getId(); // Fallback
        }

        LogUtils.PerformanceMonitor monitor = LogUtils.startPerformanceMonitor("WEBSOCKET_CHAT");

        try {
            String conversationId = null;
            String content = payload;

            // 支持JSON格式
            if (payload.trim().startsWith("{")) {
                try {
                    Map<String, Object> map = new ObjectMapper().readValue(payload, Map.class);
                    conversationId = (String) map.get("conversationId");
                    content = (String) map.getOrDefault("content", map.get("message"));
                } catch (Exception e) {
                    LogUtils.logBusiness("WEBSOCKET_CHAT", userId, "JSON解析失败，当作纯文本处理");
                }
            }

            // 验证消息内容
            if (content == null || content.trim().isEmpty()) {
                LogUtils.logBusiness("WEBSOCKET_CHAT", userId, "收到空消息内容，拒绝处理");
                session.sendMessage(new TextMessage("{\"error\":\"消息内容不能为空\"}"));
                monitor.end("消息内容为空");
                return;
            }

            // 严格验证conversationId（前端必须提供）
            if (conversationId == null || conversationId.trim().isEmpty()) {
                LogUtils.logBusiness("WEBSOCKET_CHAT", userId, "缺少会话ID，拒绝处理");
                session.sendMessage(new TextMessage("{\"error\":\"会话ID不能为空\"}"));
                monitor.end("缺少会话ID");
                return;
            }

            LogUtils.logChat(userId, session.getId(), "USER_MESSAGE", content.length());
            LogUtils.logBusiness("WEBSOCKET_CHAT", userId, "处理WebSocket聊天消息: conversationId=%s, messageLength=%d",
                                conversationId, content.length());

            chatHandler.processMessage(userId, content, conversationId, session);

            LogUtils.logUserOperation(userId, "WEBSOCKET_CHAT", "message_processing", "SUCCESS");
            monitor.end("WebSocket消息处理成功");

        } catch (Exception e) {
            LogUtils.logBusinessError("WEBSOCKET_CHAT", userId, "WebSocket消息处理失败", e);
            monitor.end("WebSocket消息处理失败: " + e.getMessage());
            throw e;
        }
    }
    
    /**
     * 获取WebSocket停止指令Token
     */
    @GetMapping("/websocket-token")
    public ResponseEntity<?> getWebSocketToken() {
        try {
            String cmdToken = ChatWebSocketHandler.getInternalCmdToken();
            
            // 检查token是否有效
            if (cmdToken == null || cmdToken.trim().isEmpty()) {
                return ResponseEntity.status(500).body(Map.of(
                    "code", 500,
                    "message", "Token生成失败",
                    "data", null
                ));
            }
            
            return ResponseEntity.ok(Map.of(
                "code", 200,
                "message", "获取WebSocket停止指令Token成功",
                "data", Map.of("cmdToken", cmdToken)
            ));
            
        } catch (Exception e) {
            LogUtils.logBusinessError("GET_WEBSOCKET_TOKEN", "system", "获取WebSocket Token失败", e);
            return ResponseEntity.status(500).body(Map.of(
                "code", 500,
                "message", "服务器内部错误：" + e.getMessage(),
                "data", null
            ));
        }
    }
}
