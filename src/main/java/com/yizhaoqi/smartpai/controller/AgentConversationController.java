package com.yizhaoqi.smartpai.controller;

import com.yizhaoqi.smartpai.exception.CustomException;
import com.yizhaoqi.smartpai.service.ConversationService;
import com.yizhaoqi.smartpai.utils.JwtUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/conversations")
public class AgentConversationController {

    private final ConversationService conversationService;
    private final JwtUtils jwtUtils;

    public AgentConversationController(ConversationService conversationService, JwtUtils jwtUtils) {
        this.conversationService = conversationService;
        this.jwtUtils = jwtUtils;
    }

    @GetMapping
    public ResponseEntity<?> listConversations(@RequestHeader("Authorization") String token,
                                               @RequestParam(required = false) Long agentId) {
        try {
            String username = currentUsername(token);
            var conversations = conversationService.getUserConversationList(username, agentId);
            return ResponseEntity.ok(body(200, "success", conversations));
        } catch (CustomException e) {
            return error(e);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(body(500, "Internal server error", null));
        }
    }

    @GetMapping("/{conversationId}/messages")
    public ResponseEntity<?> getMessages(@RequestHeader("Authorization") String token,
                                         @PathVariable String conversationId) {
        try {
            String username = currentUsername(token);
            return ResponseEntity.ok(body(200, "success", conversationService.getConversationMessages(username, conversationId)));
        } catch (CustomException e) {
            return error(e);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(body(500, "Internal server error", null));
        }
    }

    @PatchMapping("/{conversationId}/title")
    public ResponseEntity<?> renameConversation(@RequestHeader("Authorization") String token,
                                                @PathVariable String conversationId,
                                                @RequestBody Map<String, String> request) {
        try {
            String username = currentUsername(token);
            String title = request.get("title");
            if (title == null || title.isBlank()) {
                return ResponseEntity.badRequest().body(body(400, "Title cannot be empty", null));
            }
            conversationService.renameConversation(username, conversationId, title.trim());
            return ResponseEntity.ok(body(200, "success", null));
        } catch (CustomException e) {
            return error(e);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(body(500, "Internal server error", null));
        }
    }

    @DeleteMapping("/{conversationId}")
    public ResponseEntity<?> deleteConversation(@RequestHeader("Authorization") String token,
                                                @PathVariable String conversationId) {
        try {
            String username = currentUsername(token);
            conversationService.deleteConversation(username, conversationId);
            return ResponseEntity.ok(body(200, "success", null));
        } catch (CustomException e) {
            return error(e);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(body(500, "Internal server error", null));
        }
    }

    private String currentUsername(String token) {
        String username = jwtUtils.extractUsernameFromToken(token.replace("Bearer ", ""));
        if (username == null || username.isBlank()) {
            throw new CustomException("Invalid token", HttpStatus.UNAUTHORIZED);
        }
        return username;
    }

    private ResponseEntity<?> error(CustomException e) {
        return ResponseEntity.status(e.getStatus()).body(body(e.getStatus().value(), e.getMessage(), null));
    }

    private Map<String, Object> body(int code, String message, Object data) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("message", message);
        if (data != null) {
            body.put("data", data);
        }
        return body;
    }
}
