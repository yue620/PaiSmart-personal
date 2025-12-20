package com.yizhaoqi.smartpai.entity.evaluation;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Locale;

/**
 * 评测问题难度级别
 */
public enum EvaluationDifficulty {
    EASY,
    MEDIUM,
    HARD,
    UNKNOWN;

    @JsonCreator
    public static EvaluationDifficulty from(String value) {
        if (value == null || value.isBlank()) {
            return UNKNOWN;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "easy" -> EASY;
            case "medium" -> MEDIUM;
            case "hard" -> HARD;
            default -> UNKNOWN;
        };
    }

    @JsonValue
    public String toJsonValue() {
        return this == UNKNOWN ? "unknown" : name().toLowerCase(Locale.ROOT);
    }
}
