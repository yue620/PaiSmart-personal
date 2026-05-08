package com.yizhaoqi.smartpai.service;

import com.yizhaoqi.smartpai.model.User;

public record AgentRunRequest(
        String runId,
        String conversationId,
        User user,
        Long agentId,
        String userMessage
) {
}
