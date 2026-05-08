package com.yizhaoqi.smartpai.controller;

import com.yizhaoqi.smartpai.handler.ChatWebSocketHandler;
import com.yizhaoqi.smartpai.service.ChatExecutionService;
import com.yizhaoqi.smartpai.utils.LogUtils;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/chat")
public class ChatController {

    private final ChatExecutionService chatExecutionService;

    public ChatController(ChatExecutionService chatExecutionService) {
        this.chatExecutionService = chatExecutionService;
    }

    @GetMapping("/websocket-token")
    public ResponseEntity<?> getWebSocketToken() {
        try {
            String cmdToken = ChatWebSocketHandler.getInternalCmdToken();
            if (cmdToken == null || cmdToken.trim().isEmpty()) {
                return ResponseEntity.status(500).body(Map.of(
                    "code", 500,
                    "message", "Token generation failed"
                ));
            }
            return ResponseEntity.ok(Map.of(
                "code", 200,
                "message", "success",
                "data", Map.of("cmdToken", cmdToken)
            ));
        } catch (Exception e) {
            LogUtils.logBusinessError("GET_WEBSOCKET_TOKEN", "system", "Failed to get WebSocket token", e);
            return ResponseEntity.status(500).body(Map.of(
                "code", 500,
                "message", "Internal server error: " + e.getMessage()
            ));
        }
    }

    @PostMapping("/runs/{runId}/stop")
    public ResponseEntity<?> stopRun(@PathVariable String runId) {
        boolean stopped = chatExecutionService.stopRun(runId);
        return ResponseEntity.ok(Map.of(
                "code", 200,
                "message", "success",
                "data", Map.of("stopped", stopped)
        ));
    }
}
