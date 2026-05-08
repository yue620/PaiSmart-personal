package com.yizhaoqi.smartpai.tool;

import java.util.Map;

public record ToolExecutionResult(
        String output,
        ToolStatus status,
        Map<String, Object> contextModifiers
) {

    public static ToolExecutionResult success(String output) {
        return new ToolExecutionResult(output, ToolStatus.SUCCESS, null);
    }

    public static ToolExecutionResult success(String output, Map<String, Object> contextModifiers) {
        return new ToolExecutionResult(output, ToolStatus.SUCCESS, contextModifiers);
    }

    public static ToolExecutionResult error(String output) {
        return new ToolExecutionResult(output, ToolStatus.ERROR, null);
    }

    public static ToolExecutionResult permissionDenied(String output) {
        return new ToolExecutionResult(output, ToolStatus.PERMISSION_DENIED, null);
    }

    public enum ToolStatus {
        SUCCESS, ERROR, PERMISSION_DENIED
    }
}
