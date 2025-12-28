package com.yizhaoqi.smartpai.entity.evaluation;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Locale;

/**
 * 检索策略枚举
 * - HYBRID: 混合检索（KNN + BM25 rescore）
 * - KNN_ONLY: 纯向量检索
 * - BM25_ONLY: 纯文本检索
 * - RRF: RRF 融合检索（KNN 召回 + BM25 召回 + Reciprocal Rank Fusion）
 */
public enum EvaluationStrategy {
    HYBRID,
    KNN_ONLY,
    BM25_ONLY,
    RRF;

    @JsonCreator
    public static EvaluationStrategy from(String value) {
        if (value == null || value.isBlank()) {
            return HYBRID;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "HYBRID" -> HYBRID;
            case "KNN_ONLY", "KNNONLY", "KNN" -> KNN_ONLY;
            case "BM25_ONLY", "BM25ONLY", "BM25" -> BM25_ONLY;
            case "RRF" -> RRF;
            default -> HYBRID;
        };
    }

    @JsonValue
    public String toJsonValue() {
        return name();
    }
}
