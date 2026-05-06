package com.yizhaoqi.smartpai.tool;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ToolExecutionContext {

    private final String userId;
    private final Long agentId;
    private final String conversationId;
    private final List<String> enabledTools;
    private final Map<String, Object> toolConfig;
    private final List<String> orgTags;
    private final Map<String, Object> attributes = new LinkedHashMap<>();

    public ToolExecutionContext(String userId,
                                Long agentId,
                                String conversationId,
                                List<String> enabledTools,
                                Map<String, Object> toolConfig,
                                List<String> orgTags) {
        this.userId = userId;
        this.agentId = agentId;
        this.conversationId = conversationId;
        this.enabledTools = enabledTools == null ? List.of() : List.copyOf(enabledTools);
        this.toolConfig = toolConfig == null ? Map.of() : deepCopyMap(toolConfig);
        this.orgTags = orgTags == null ? List.of() : List.copyOf(orgTags);
    }

    public String getUserId() {
        return userId;
    }

    public Long getAgentId() {
        return agentId;
    }

    public String getConversationId() {
        return conversationId;
    }

    public List<String> getEnabledTools() {
        return enabledTools;
    }

    public Map<String, Object> getToolConfig() {
        return Collections.unmodifiableMap(toolConfig);
    }

    public List<String> getOrgTags() {
        return orgTags;
    }

    public Map<String, Object> getAttributes() {
        return Collections.unmodifiableMap(attributes);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> getToolConfig(String toolName) {
        Object value = toolConfig.get(toolName);
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            map.forEach((key, item) -> {
                if (key != null) {
                    result.put(key.toString(), item);
                }
            });
            return result;
        }
        return Map.of();
    }

    public void applyModifiers(Map<String, Object> contextModifiers) {
        if (contextModifiers == null || contextModifiers.isEmpty()) {
            return;
        }
        attributes.putAll(contextModifiers);
    }

    private Map<String, Object> deepCopyMap(Map<String, Object> source) {
        Map<String, Object> copy = new LinkedHashMap<>();
        source.forEach((key, value) -> copy.put(key, deepCopyValue(value)));
        return copy;
    }

    @SuppressWarnings("unchecked")
    private Object deepCopyValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> copy = new LinkedHashMap<>();
            map.forEach((key, item) -> {
                if (key != null) {
                    copy.put(key.toString(), deepCopyValue(item));
                }
            });
            return copy;
        }
        if (value instanceof List<?> list) {
            List<Object> copy = new ArrayList<>(list.size());
            for (Object item : list) {
                copy.add(deepCopyValue(item));
            }
            return copy;
        }
        return value;
    }
}
