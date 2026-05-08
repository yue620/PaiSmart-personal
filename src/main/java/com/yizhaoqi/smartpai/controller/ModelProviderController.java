package com.yizhaoqi.smartpai.controller;

import com.yizhaoqi.smartpai.exception.CustomException;
import com.yizhaoqi.smartpai.model.User;
import com.yizhaoqi.smartpai.repository.UserRepository;
import com.yizhaoqi.smartpai.service.ModelProviderService;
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
@RequestMapping("/api/v1/model-providers")
public class ModelProviderController {

    private final ModelProviderService modelProviderService;
    private final JwtUtils jwtUtils;
    private final UserRepository userRepository;

    public ModelProviderController(ModelProviderService modelProviderService,
                                   JwtUtils jwtUtils,
                                   UserRepository userRepository) {
        this.modelProviderService = modelProviderService;
        this.jwtUtils = jwtUtils;
        this.userRepository = userRepository;
    }

    @GetMapping
    public ResponseEntity<?> listProviders(@RequestHeader("Authorization") String token) {
        try {
            User user = currentUser(token);
            return ok(modelProviderService.listProviders(user));
        } catch (CustomException e) {
            return error(e);
        } catch (Exception e) {
            return serverError();
        }
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> getProvider(@RequestHeader("Authorization") String token,
                                         @PathVariable Long id) {
        try {
            User user = currentUser(token);
            return ok(modelProviderService.getProvider(user, id));
        } catch (CustomException e) {
            return error(e);
        } catch (Exception e) {
            return serverError();
        }
    }

    @PostMapping
    public ResponseEntity<?> createProvider(@RequestHeader("Authorization") String token,
                                            @RequestBody ModelProviderService.ProviderRequest request) {
        try {
            User user = currentUser(token);
            return ResponseEntity.status(HttpStatus.CREATED).body(body(201, "Provider created successfully",
                    modelProviderService.createProvider(user, request)));
        } catch (CustomException e) {
            return error(e);
        } catch (Exception e) {
            return serverError();
        }
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> updateProvider(@RequestHeader("Authorization") String token,
                                            @PathVariable Long id,
                                            @RequestBody ModelProviderService.ProviderRequest request) {
        try {
            User user = currentUser(token);
            return ok(modelProviderService.updateProvider(user, id, request));
        } catch (CustomException e) {
            return error(e);
        } catch (Exception e) {
            return serverError();
        }
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteProvider(@RequestHeader("Authorization") String token,
                                            @PathVariable Long id) {
        try {
            User user = currentUser(token);
            modelProviderService.deleteProvider(user, id);
            return ResponseEntity.ok(body(200, "Provider deleted successfully", null));
        } catch (CustomException e) {
            return error(e);
        } catch (Exception e) {
            return serverError();
        }
    }

    @PostMapping("/{id}/test")
    public ResponseEntity<?> testProvider(@RequestHeader("Authorization") String token,
                                          @PathVariable Long id) {
        try {
            User user = currentUser(token);
            return ok(modelProviderService.testProvider(user, id));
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
