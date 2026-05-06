package com.yizhaoqi.smartpai.tool;

import com.yizhaoqi.smartpai.client.ai.ToolDefinition;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class BuiltinToolProvider implements ToolProvider {

    private final Map<String, AgentTool> toolsByName;

    public BuiltinToolProvider(List<AgentTool> tools) {
        Map<String, AgentTool> toolsMap = new LinkedHashMap<>();
        for (AgentTool tool : tools) {
            toolsMap.put(tool.getName(), tool);
        }
        this.toolsByName = Map.copyOf(toolsMap);
    }

    @Override
    public String source() {
        return "builtin";
    }

    @Override
    public List<ToolDefinition> getAvailableTools(ToolExecutionContext context) {
        return toolsByName.values().stream()
                .map(AgentTool::getDefinition)
                .toList();
    }

    @Override
    public ToolExecutionResult execute(String toolName, String argumentsJson, ToolExecutionContext context) {
        AgentTool tool = toolsByName.get(toolName);
        if (tool == null) {
            return ToolExecutionResult.error("Unknown builtin tool: " + toolName);
        }
        return tool.execute(argumentsJson, context);
    }
}
