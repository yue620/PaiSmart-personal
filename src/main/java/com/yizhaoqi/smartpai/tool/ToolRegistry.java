package com.yizhaoqi.smartpai.tool;

import com.yizhaoqi.smartpai.client.ai.ToolDefinition;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Component
public class ToolRegistry {

    private final List<ToolProvider> providers;

    public ToolRegistry(List<ToolProvider> providers) {
        this.providers = providers == null ? List.of() : List.copyOf(providers);
    }

    public List<ToolDefinition> getDefinitions(ToolExecutionContext context) {
        Set<String> enabledTools = new HashSet<>(context.getEnabledTools());
        if (enabledTools.isEmpty()) {
            return List.of();
        }

        return providers.stream()
                .flatMap(provider -> provider.getAvailableTools(context).stream())
                .filter(definition -> enabledTools.contains(definition.name()))
                .toList();
    }

    public List<ToolDefinition> getAllDefinitions() {
        return providers.stream()
                .flatMap(provider -> provider.getAvailableTools(null).stream())
                .toList();
    }

    public ToolExecutionResult execute(String toolName, String argumentsJson, ToolExecutionContext context) {
        if (!context.getEnabledTools().contains(toolName)) {
            return ToolExecutionResult.permissionDenied("Tool not enabled for this agent: " + toolName);
        }

        for (ToolProvider provider : providers) {
            boolean available = provider.getAvailableTools(context).stream()
                    .anyMatch(definition -> definition.name().equals(toolName));
            if (available) {
                return provider.execute(toolName, argumentsJson, context);
            }
        }

        return ToolExecutionResult.error("Tool not found: " + toolName);
    }
}
