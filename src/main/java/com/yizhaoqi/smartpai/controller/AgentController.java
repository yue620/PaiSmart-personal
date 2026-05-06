package com.yizhaoqi.smartpai.controller;

import com.yizhaoqi.smartpai.exception.CustomException;
import com.yizhaoqi.smartpai.model.User;
import com.yizhaoqi.smartpai.repository.UserRepository;
import com.yizhaoqi.smartpai.service.AgentService;
import com.yizhaoqi.smartpai.utils.JwtUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/agents")
public class AgentController {

    private final AgentService agentService;
    private final JwtUtils jwtUtils;
    private final UserRepository userRepository;

    public AgentController(AgentService agentService,
                           JwtUtils jwtUtils,
                           UserRepository userRepository) {
        this.agentService = agentService;
        this.jwtUtils = jwtUtils;
        this.userRepository = userRepository;
    }

    @GetMapping
    public ResponseEntity<?> listAgents(@RequestHeader("Authorization") String token) {
        try {
            User user = currentUser(token);
            return ok(agentService.listAgents(user));
        } catch (CustomException e) {
            return error(e);
        } catch (Exception e) {
            return serverError();
        }
    }

    @GetMapping("/default")
    public ResponseEntity<?> getDefaultAgent(@RequestHeader("Authorization") String token) {
        try {
            User user = currentUser(token);
            return ok(agentService.getDefaultAgent(user));
        } catch (CustomException e) {
            return error(e);
        } catch (Exception e) {
            return serverError();
        }
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> getAgent(@RequestHeader("Authorization") String token,
                                      @PathVariable Long id) {
        try {
            User user = currentUser(token);
            return ok(agentService.getAgent(user, id));
        } catch (CustomException e) {
            return error(e);
        } catch (Exception e) {
            return serverError();
        }
    }

    @PostMapping
    public ResponseEntity<?> createAgent(@RequestHeader("Authorization") String token,
                                         @RequestBody AgentService.AgentRequest request) {
        try {
            User user = currentUser(token);
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(body(201, "Agent created successfully", agentService.createAgent(user, request)));
        } catch (CustomException e) {
            return error(e);
        } catch (Exception e) {
            return serverError();
        }
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> updateAgent(@RequestHeader("Authorization") String token,
                                         @PathVariable Long id,
                                         @RequestBody AgentService.AgentRequest request) {
        try {
            User user = currentUser(token);
            return ok(agentService.updateAgent(user, id, request));
        } catch (CustomException e) {
            return error(e);
        } catch (Exception e) {
            return serverError();
        }
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteAgent(@RequestHeader("Authorization") String token,
                                         @PathVariable Long id) {
        try {
            User user = currentUser(token);
            agentService.deleteAgent(user, id);
            return ResponseEntity.ok(body(200, "Agent deleted successfully", null));
        } catch (CustomException e) {
            return error(e);
        } catch (Exception e) {
            return serverError();
        }
    }

    @PostMapping("/{id}/duplicate")
    public ResponseEntity<?> duplicateAgent(@RequestHeader("Authorization") String token,
                                            @PathVariable Long id,
                                            @RequestBody(required = false) AgentService.DuplicateAgentRequest request) {
        try {
            User user = currentUser(token);
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(body(201, "Agent duplicated successfully", agentService.duplicateAgent(user, id, request)));
        } catch (CustomException e) {
            return error(e);
        } catch (Exception e) {
            return serverError();
        }
    }

    @PostMapping("/{id}/set-default")
    public ResponseEntity<?> setDefaultAgent(@RequestHeader("Authorization") String token,
                                             @PathVariable Long id) {
        try {
            User user = currentUser(token);
            return ok(agentService.setDefaultAgent(user, id));
        } catch (CustomException e) {
            return error(e);
        } catch (Exception e) {
            return serverError();
        }
    }

    private User currentUser(String token) {
        String username = jwtUtils.extractUsernameFromToken(token.replace("Bearer ", ""));
        if (username == null || username.isBlank()) {
            throw new CustomException("Invalid token", HttpStatus.UNAUTHORIZED);
        }
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new CustomException("User not found", HttpStatus.NOT_FOUND));
    }

    private ResponseEntity<?> ok(Object data) {
        return ResponseEntity.ok(body(200, "success", data));
    }

    private ResponseEntity<?> error(CustomException e) {
        return ResponseEntity.status(e.getStatus()).body(body(e.getStatus().value(), e.getMessage(), null));
    }

    private ResponseEntity<?> serverError() {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(body(500, "Internal server error", null));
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
