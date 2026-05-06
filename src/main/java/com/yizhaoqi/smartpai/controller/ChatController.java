package com.yizhaoqi.smartpai.controller;

import com.yizhaoqi.smartpai.exception.CustomException;
import com.yizhaoqi.smartpai.handler.ChatWebSocketHandler;
import com.yizhaoqi.smartpai.service.ChatSessionService;
import com.yizhaoqi.smartpai.service.ConversationService;
import com.yizhaoqi.smartpai.utils.JwtUtils;
import com.yizhaoqi.smartpai.utils.LogUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/chat")
public class ChatController {

    private final ConversationService conversationService;
    private final ChatSessionService chatSessionService;
    private final JwtUtils jwtUtils;
    private static final Logger logger = LoggerFactory.getLogger(ChatController.class);
    public ChatController(ConversationService conversationService,
                         ChatSessionService chatSessionService,
                         JwtUtils jwtUtils) {
        this.conversationService = conversationService;
        this.chatSessionService = chatSessionService;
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

    @PostMapping("/runs/{runId}/stop")
    public ResponseEntity<?> stopRun(@PathVariable String runId) {
        boolean stopped = chatSessionService.stopRun(runId);
        return ResponseEntity.ok(Map.of(
                "code", 200,
                "message", "success",
                "data", Map.of("stopped", stopped)
        ));
    }
}
