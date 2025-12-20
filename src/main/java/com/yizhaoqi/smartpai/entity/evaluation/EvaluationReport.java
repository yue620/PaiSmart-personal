package com.yizhaoqi.smartpai.entity.evaluation;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 评测报告数据结构
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class EvaluationReport {

    private String testsetSource;
    private EvaluationTestset.Metadata metadata;

    private int topK;
    private int evaluatedQuestions;

    private String startedAt;
    private String finishedAt;
    private long durationMs;

    private Map<EvaluationStrategy, StrategyReport> strategies;
    private List<StrategyComparisonItem> strategyComparison;

    /**
     * 单策略评测报告
     */
    @Data
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class StrategyReport {
        private EvaluationStrategy strategy;
        private Metrics overall;
        private Map<EvaluationDifficulty, Metrics> byDifficulty;
        private List<QuestionResult> details;
    }

    /**
     * 聚合指标
     */
    @Data
    public static class Metrics {
        private int questionCount;
        private int successCount;
        private int failedCount;

        private int totalRelevant;
        private int totalHitsAtK;
        private int questionsWithHitAtK;

        // Macro 平均指标
        private double recallAtK;
        private double precisionAtK;
        private double mrr;

        // Micro 指标（供核对）
        private double microRecallAtK;
        private double microPrecisionAtK;
        private double hitRateAtK;
    }

    /**
     * 单题评测结果
     */
    @Data
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class QuestionResult {
        private String id;
        private String question;
        private EvaluationDifficulty difficulty;

        private List<String> relevantChunkIds;
        private List<String> retrievedChunkIds;

        private int relevantCount;
        private int hitCountAtK;
        private Integer firstRelevantRank;

        private double recallAtK;
        private double precisionAtK;
        private double reciprocalRank;

        private String error;
    }

    /**
     * 策略对比项
     */
    @Data
    public static class StrategyComparisonItem {
        private EvaluationStrategy strategy;
        private double recallAtK;
        private double precisionAtK;
        private double mrr;
    }
}
