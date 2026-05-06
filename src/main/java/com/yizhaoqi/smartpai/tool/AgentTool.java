package com.yizhaoqi.smartpai.tool;

import com.yizhaoqi.smartpai.client.ai.ToolDefinition;

public interface AgentTool {

    String getName();

    String getDescription();

    ToolDefinition getDefinition();

    ToolExecutionResult execute(String argumentsJson, ToolExecutionContext context);
}
