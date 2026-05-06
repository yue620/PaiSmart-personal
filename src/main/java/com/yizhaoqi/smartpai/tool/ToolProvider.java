package com.yizhaoqi.smartpai.tool;

import com.yizhaoqi.smartpai.client.ai.ToolDefinition;

import java.util.List;

public interface ToolProvider {

    String source();

    List<ToolDefinition> getAvailableTools(ToolExecutionContext context);

    ToolExecutionResult execute(String toolName, String argumentsJson, ToolExecutionContext context);
}
