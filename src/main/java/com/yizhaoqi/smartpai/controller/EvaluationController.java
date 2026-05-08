package com.yizhaoqi.smartpai.controller;

import com.yizhaoqi.smartpai.entity.evaluation.EvaluationReport;
import com.yizhaoqi.smartpai.entity.evaluation.EvaluationStrategy;
import com.yizhaoqi.smartpai.service.EvaluationService;
import com.yizhaoqi.smartpai.utils.LogUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * RAG 检索评测 API
 */
@RestController
@RequestMapping("/api/v1/evaluation")
public class EvaluationController {

    @Autowired
    private EvaluationService evaluationService;

    /**
     * 执行检索评测
     *
     * URL: POST /api/v1/evaluation/run
     * Body: {
     *   "testsetPath": "E:/java/PaiSmart/evaluation-testset.json",  // 测试集文件路径
     *   "topK": 10,                                                   // 返回结果数量
     *   "strategies": ["HYBRID", "KNN_ONLY", "BM25_ONLY"],           // 可选，默认全部
     *   "includeDetails": false                                       // 是否包含详细结果
     * }
     */
    @PostMapping("/run")
    public Map<String, Object> runEvaluation(@RequestBody EvaluationRequest request,
                                             @RequestAttribute(value = "userId") String userId) {
        LogUtils.PerformanceMonitor monitor = LogUtils.startPerformanceMonitor("EVALUATION_RUN");
        try {
            LogUtils.logBusiness("EVALUATION", userId,
                    "开始评测: testsetPath=%s, topK=%d, strategies=%s",
                    request.getTestsetPath(), request.getTopK(), request.getStrategies());

            // 参数校验
            if (request.getTestsetPath() == null || request.getTestsetPath().isBlank()) {
                return buildErrorResponse(400, "testsetPath 不能为空");
            }
            int topK = request.getTopK() > 0 ? request.getTopK() : 10;

            // 解析策略
            Set<EvaluationStrategy> strategies = parseStrategies(request.getStrategies());

            // 执行评测
            EvaluationReport report = evaluationService.evaluateFromFile(
                    request.getTestsetPath(),
                    userId,
                    topK,
                    strategies,
                    request.isIncludeDetails()
            );

            LogUtils.logBusiness("EVALUATION", userId,
                    "评测完成: 耗时=%dms, 问题数=%d",
                    report.getDurationMs(), report.getEvaluatedQuestions());
            monitor.end("评测成功");

            return buildSuccessResponse(report);
        } catch (Exception e) {
            LogUtils.logBusinessError("EVALUATION", userId,
                    "评测失败: testsetPath=%s", e, request.getTestsetPath());
            monitor.end("评测失败: " + e.getMessage());
            return buildErrorResponse(500, e.getMessage());
        }
    }

    /**
     * 获取支持的检索策略列表
     */
    @GetMapping("/strategies")
    public Map<String, Object> getStrategies() {
        List<Map<String, String>> strategies = new ArrayList<>();
        for (EvaluationStrategy s : EvaluationStrategy.values()) {
            Map<String, String> item = new HashMap<>();
            item.put("name", s.name());
            item.put("description", getStrategyDescription(s));
            strategies.add(item);
        }
        return buildSuccessResponse(strategies);
    }

    // ==================== 请求/响应 ====================

    public static class EvaluationRequest {
        private String testsetPath;
        private int topK = 10;
        private List<String> strategies;
        private boolean includeDetails = false;

        public String getTestsetPath() {
            return testsetPath;
        }

        public void setTestsetPath(String testsetPath) {
            this.testsetPath = testsetPath;
        }

        public int getTopK() {
            return topK;
        }

        public void setTopK(int topK) {
            this.topK = topK;
        }

        public List<String> getStrategies() {
            return strategies;
        }

        public void setStrategies(List<String> strategies) {
            this.strategies = strategies;
        }

        public boolean isIncludeDetails() {
            return includeDetails;
        }

        public void setIncludeDetails(boolean includeDetails) {
            this.includeDetails = includeDetails;
        }
    }

    // ==================== 工具方法 ====================

    private Set<EvaluationStrategy> parseStrategies(List<String> strategyNames) {
        if (strategyNames == null || strategyNames.isEmpty()) {
            return null; // 返回 null 让 service 使用默认值（全部策略）
        }
        Set<EvaluationStrategy> strategies = EnumSet.noneOf(EvaluationStrategy.class);
        for (String name : strategyNames) {
            if (name != null && !name.isBlank()) {
                strategies.add(EvaluationStrategy.from(name));
            }
        }
        return strategies.isEmpty() ? null : strategies;
    }

    private String getStrategyDescription(EvaluationStrategy strategy) {
        return switch (strategy) {
            case HYBRID -> "混合检索（KNN + BM25 rescore）";
            case KNN_ONLY -> "纯向量检索（仅 KNN）";
            case BM25_ONLY -> "纯文本检索（仅 BM25）";
            case RRF -> "RRF 融合检索（KNN + BM25 + Reciprocal Rank Fusion）";
        };
    }

    private Map<String, Object> buildSuccessResponse(Object data) {
        Map<String, Object> response = new HashMap<>(4);
        response.put("code", 200);
        response.put("message", "success");
        response.put("data", data);
        return response;
    }

    private Map<String, Object> buildErrorResponse(int code, String message) {
        Map<String, Object> response = new HashMap<>(4);
        response.put("code", code);
        response.put("message", message);
        response.put("data", null);
        return response;
    }
}
