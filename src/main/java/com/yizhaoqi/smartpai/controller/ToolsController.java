package com.yizhaoqi.smartpai.controller;

import com.yizhaoqi.smartpai.client.ai.ToolDefinition;
import com.yizhaoqi.smartpai.tool.ToolRegistry;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/tools")
public class ToolsController {

    private final ToolRegistry toolRegistry;

    public ToolsController(ToolRegistry toolRegistry) {
        this.toolRegistry = toolRegistry;
    }

    @GetMapping
    public ResponseEntity<?> listTools() {
        List<Map<String, Object>> tools = toolRegistry.getAllDefinitions().stream()
                .map(this::toResponse)
                .toList();
        return ResponseEntity.ok(Map.of("code", 200, "message", "success", "data", tools));
    }

    private Map<String, Object> toResponse(ToolDefinition definition) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("name", definition.name());
        response.put("displayName", displayName(definition.name()));
        response.put("description", definition.description());
        response.put("parameters", definition.parameters());
        response.put("configSchema", configSchema(definition.name()));
        return response;
    }

    private String displayName(String toolName) {
        if ("knowledge_search".equals(toolName)) {
            return "Knowledge Search";
        }
        return toolName;
    }

    private Map<String, Object> configSchema(String toolName) {
        if (!"knowledge_search".equals(toolName)) {
            return Map.of();
        }
        return Map.of("topK", Map.of(
                "type", "integer",
                "default", 5,
                "min", 1,
                "max", 10
        ));
    }
}
