package com.yizhaoqi.smartpai.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yizhaoqi.smartpai.entity.SearchResult;
import com.yizhaoqi.smartpai.entity.evaluation.*;
import com.yizhaoqi.smartpai.exception.CustomException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * RAG 检索评测服务
 * <p>
 * 功能：
 * - 支持三种检索策略对比：HYBRID / KNN_ONLY / BM25_ONLY
 * - 计算指标：Recall@K, Precision@K, MRR
 * - 生成评测报告：整体指标、按难度分组、按策略对比
 * <p>
 * 注意：chunk 标识格式为 {fileMd5}_{chunkId}
 */
@Service
public class EvaluationService {

    private static final Logger logger = LoggerFactory.getLogger(EvaluationService.class);

    @Autowired
    private HybridSearchService hybridSearchService;

    @Autowired
    private ObjectMapper objectMapper;

    /**
     * 从文件系统加载测试集
     */
    public EvaluationTestset loadTestsetFromFile(String filePath) {
        if (filePath == null || filePath.isBlank()) {
            throw new CustomException("测试集路径不能为空", HttpStatus.BAD_REQUEST);
        }
        Path path = Paths.get(filePath);
        if (!Files.exists(path)) {
            throw new CustomException("测试集文件不存在: " + filePath, HttpStatus.BAD_REQUEST);
        }

        try {
            String raw = Files.readString(path, StandardCharsets.UTF_8);
            return parseTestsetJson(raw, "file:" + filePath);
        } catch (CustomException e) {
            throw e;
        } catch (Exception e) {
            throw new CustomException("读取测试集失败: " + e.getMessage(), HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * 从 classpath 加载测试集
     */
    public EvaluationTestset loadTestsetFromClasspath(String resourcePath) {
        if (resourcePath == null || resourcePath.isBlank()) {
            throw new CustomException("测试集资源路径不能为空", HttpStatus.BAD_REQUEST);
        }
        String normalized = resourcePath.startsWith("/") ? resourcePath.substring(1) : resourcePath;
        try (InputStream in = new ClassPathResource(normalized).getInputStream()) {
            String raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return parseTestsetJson(raw, "classpath:" + normalized);
        } catch (CustomException e) {
            throw e;
        } catch (Exception e) {
            throw new CustomException("从classpath读取测试集失败: " + e.getMessage(), HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * 单条问题评测
     */
    public EvaluationReport.QuestionResult evaluateOne(EvaluationTestset.Question question,
                                                       String userId,
                                                       int topK,
                                                       EvaluationStrategy strategy) {
        validateEvaluateArgs(userId, topK);
        if (strategy == null) {
            throw new CustomException("评测策略不能为空", HttpStatus.BAD_REQUEST);
        }
        if (question == null || question.getQuestion() == null || question.getQuestion().isBlank()) {
            throw new CustomException("单条评测失败：question 不能为空", HttpStatus.BAD_REQUEST);
        }

        EvaluationReport.QuestionResult result = new EvaluationReport.QuestionResult();
        result.setId(question.getId());
        result.setQuestion(question.getQuestion());
        result.setDifficulty(question.getDifficulty() == null ? EvaluationDifficulty.UNKNOWN : question.getDifficulty());

        // 统一 trim + distinct 处理
        List<String> relevantChunkIds = question.getRelevantChunkIds() == null
                ? Collections.emptyList()
                : question.getRelevantChunkIds().stream()
                    .filter(Objects::nonNull)
                    .map(String::trim)
                    .filter(s -> !s.isBlank())
                    .toList();
        result.setRelevantChunkIds(relevantChunkIds);
        result.setRelevantCount((int) relevantChunkIds.stream().distinct().count());

        try {
            List<SearchResult> searchResults = runSearch(question.getQuestion(), userId, topK, strategy);
            List<String> retrievedChunkIds = normalizeRetrievedChunkIds(searchResults);
            result.setRetrievedChunkIds(retrievedChunkIds);

            PerQueryMetrics metrics = computePerQueryMetrics(relevantChunkIds, retrievedChunkIds, topK);
            result.setHitCountAtK(metrics.hitCountAtK);
            result.setFirstRelevantRank(metrics.firstRelevantRank);
            result.setRecallAtK(metrics.recallAtK);
            result.setPrecisionAtK(metrics.precisionAtK);
            result.setReciprocalRank(metrics.reciprocalRank);

            return result;
        } catch (Exception e) {
            logger.error("单条评测检索失败: id={}, strategy={}, msg={}", question.getId(), strategy, e.getMessage(), e);
            result.setRetrievedChunkIds(Collections.emptyList());
            result.setHitCountAtK(0);
            result.setFirstRelevantRank(null);
            result.setRecallAtK(0.0);
            result.setPrecisionAtK(0.0);
            result.setReciprocalRank(0.0);
            result.setError(e.getMessage());
            return result;
        }
    }

    /**
     * 批量评测：从文件路径加载测试集并运行评测
     */
    public EvaluationReport evaluateFromFile(String filePath,
                                             String userId,
                                             int topK,
                                             Set<EvaluationStrategy> strategies,
                                             boolean includeDetails) {
        EvaluationTestset testset = loadTestsetFromFile(filePath);
        return evaluate(testset, "file:" + filePath, userId, topK, strategies, includeDetails);
    }

    /**
     * 批量评测：对已加载的测试集运行评测并生成报告
     */
    public EvaluationReport evaluate(EvaluationTestset testset,
                                     String testsetSource,
                                     String userId,
                                     int topK,
                                     Set<EvaluationStrategy> strategies,
                                     boolean includeDetails) {
        if (testset == null || testset.getTestset() == null) {
            throw new CustomException("测试集为空或缺少 testset 字段", HttpStatus.BAD_REQUEST);
        }
        validateEvaluateArgs(userId, topK);

        // 过滤 null 并构建策略集合
        Set<EvaluationStrategy> actualStrategies;
        if (strategies == null || strategies.isEmpty()) {
            actualStrategies = EnumSet.allOf(EvaluationStrategy.class);
        } else {
            actualStrategies = EnumSet.noneOf(EvaluationStrategy.class);
            for (EvaluationStrategy s : strategies) {
                if (s != null) {
                    actualStrategies.add(s);
                }
            }
            if (actualStrategies.isEmpty()) {
                actualStrategies = EnumSet.allOf(EvaluationStrategy.class);
            }
        }

        String startedAt = Instant.now().toString();
        long startMs = System.currentTimeMillis();

        Map<EvaluationStrategy, EvaluationReport.StrategyReport> strategyReports = new EnumMap<>(EvaluationStrategy.class);
        List<EvaluationTestset.Question> questions = testset.getTestset();

        for (EvaluationStrategy strategy : actualStrategies.stream().sorted(Comparator.comparing(Enum::name)).toList()) {
            logger.info("开始评测策略: {}, topK={}, questions={}", strategy, topK, questions.size());

            List<EvaluationReport.QuestionResult> details = new ArrayList<>(questions.size());
            for (int i = 0; i < questions.size(); i++) {
                EvaluationTestset.Question q = questions.get(i);
                EvaluationReport.QuestionResult qr = evaluateOne(q, userId, topK, strategy);
                details.add(qr);
                if ((i + 1) % 10 == 0 || i == questions.size() - 1) {
                    logger.info("策略 {} 进度: {}/{}", strategy, i + 1, questions.size());
                }
            }

            EvaluationReport.StrategyReport report = new EvaluationReport.StrategyReport();
            report.setStrategy(strategy);
            report.setOverall(aggregateMetrics(details, topK));
            report.setByDifficulty(aggregateByDifficulty(details, topK));
            report.setDetails(includeDetails ? details : null);

            strategyReports.put(strategy, report);
        }

        long durationMs = System.currentTimeMillis() - startMs;
        String finishedAt = Instant.now().toString();

        EvaluationReport report = new EvaluationReport();
        report.setTestsetSource(testsetSource);
        report.setMetadata(testset.getMetadata());
        report.setTopK(topK);
        report.setEvaluatedQuestions(questions.size());
        report.setStartedAt(startedAt);
        report.setFinishedAt(finishedAt);
        report.setDurationMs(durationMs);
        report.setStrategies(toStableOrder(strategyReports));
        report.setStrategyComparison(buildComparison(report.getStrategies()));

        logger.info("评测完成，耗时 {} ms", durationMs);
        return report;
    }

    // ==================== 内部方法 ====================

    private void validateEvaluateArgs(String userId, int topK) {
        if (userId == null || userId.isBlank()) {
            throw new CustomException("评测需要提供 userId（用于权限过滤）", HttpStatus.BAD_REQUEST);
        }
        if (topK <= 0) {
            throw new CustomException("topK 必须为正整数", HttpStatus.BAD_REQUEST);
        }
    }

    private List<SearchResult> runSearch(String query, String userId, int topK, EvaluationStrategy strategy) {
        return switch (strategy) {
            case HYBRID -> hybridSearchService.searchWithPermission(query, userId, topK);
            case KNN_ONLY -> hybridSearchService.knnOnlySearchWithPermission(query, userId, topK);
            case BM25_ONLY -> hybridSearchService.bm25OnlySearchWithPermission(query, userId, topK);
            case RRF -> hybridSearchService.rrfSearchWithPermission(query, userId, topK);
        };
    }

    private List<String> normalizeRetrievedChunkIds(List<SearchResult> results) {
        if (results == null || results.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> ids = new ArrayList<>(results.size());
        for (SearchResult r : results) {
            if (r == null || r.getFileMd5() == null || r.getFileMd5().isBlank() || r.getChunkId() == null) {
                continue;
            }
            ids.add(r.getFileMd5() + "_" + r.getChunkId());
        }
        return ids;
    }

    /**
     * 单 query 指标计算
     */
    private record PerQueryMetrics(
            int hitCountAtK,
            Integer firstRelevantRank,
            double recallAtK,
            double precisionAtK,
            double reciprocalRank
    ) {}

    /**
     * 计算单条查询的指标：
     * - Recall@K = hitRelevantAtK / |relevant|
     * - Precision@K = hitRelevantAtK / K
     * - RR = 1 / rank(firstRelevant)，无命中则 0
     */
    private PerQueryMetrics computePerQueryMetrics(List<String> relevantChunkIds,
                                                   List<String> retrievedChunkIds,
                                                   int topK) {
        Set<String> relevant = relevantChunkIds == null
                ? Collections.emptySet()
                : relevantChunkIds.stream()
                    .filter(Objects::nonNull)
                    .map(String::trim)
                    .filter(s -> !s.isBlank())
                    .collect(Collectors.toSet());

        List<String> retrieved = retrievedChunkIds == null ? Collections.emptyList() : retrievedChunkIds;

        int hitCount = 0;
        Integer firstRank = null;
        Set<String> hitUnique = new HashSet<>();

        for (int i = 0; i < Math.min(topK, retrieved.size()); i++) {
            String id = retrieved.get(i);
            if (id == null) continue;

            String normalized = id.trim();
            if (normalized.isBlank()) continue;

            if (relevant.contains(normalized)) {
                if (firstRank == null) {
                    firstRank = i + 1; // 1-based rank
                }
                if (hitUnique.add(normalized)) {
                    hitCount++;
                }
            }
        }

        double recallAtK = relevant.isEmpty() ? 0.0 : (double) hitCount / relevant.size();
        double precisionAtK = topK <= 0 ? 0.0 : (double) hitCount / topK;
        double rr = firstRank == null ? 0.0 : 1.0 / firstRank;

        return new PerQueryMetrics(hitCount, firstRank, recallAtK, precisionAtK, rr);
    }

    /**
     * 聚合指标（Macro-Average + Micro 指标）
     */
    private EvaluationReport.Metrics aggregateMetrics(List<EvaluationReport.QuestionResult> results, int topK) {
        EvaluationReport.Metrics metrics = new EvaluationReport.Metrics();

        if (results == null || results.isEmpty()) {
            return metrics;
        }

        int questionCount = results.size();
        int failedCount = (int) results.stream()
                .filter(r -> r.getError() != null && !r.getError().isBlank())
                .count();
        int successCount = questionCount - failedCount;

        int totalRelevant = results.stream().mapToInt(EvaluationReport.QuestionResult::getRelevantCount).sum();
        int totalHits = results.stream().mapToInt(EvaluationReport.QuestionResult::getHitCountAtK).sum();
        int questionsWithHit = (int) results.stream().filter(r -> r.getHitCountAtK() > 0).count();

        double recallSum = results.stream().mapToDouble(EvaluationReport.QuestionResult::getRecallAtK).sum();
        double precisionSum = results.stream().mapToDouble(EvaluationReport.QuestionResult::getPrecisionAtK).sum();
        double rrSum = results.stream().mapToDouble(EvaluationReport.QuestionResult::getReciprocalRank).sum();

        metrics.setQuestionCount(questionCount);
        metrics.setSuccessCount(successCount);
        metrics.setFailedCount(failedCount);
        metrics.setTotalRelevant(totalRelevant);
        metrics.setTotalHitsAtK(totalHits);
        metrics.setQuestionsWithHitAtK(questionsWithHit);

        // Macro 平均
        metrics.setRecallAtK(recallSum / questionCount);
        metrics.setPrecisionAtK(precisionSum / questionCount);
        metrics.setMrr(rrSum / questionCount);

        // Micro 指标
        metrics.setMicroRecallAtK(totalRelevant == 0 ? 0.0 : (double) totalHits / totalRelevant);
        metrics.setMicroPrecisionAtK((double) totalHits / (questionCount * topK));
        metrics.setHitRateAtK((double) questionsWithHit / questionCount);

        return metrics;
    }

    /**
     * 按难度分组聚合
     */
    private Map<EvaluationDifficulty, EvaluationReport.Metrics> aggregateByDifficulty(
            List<EvaluationReport.QuestionResult> results, int topK) {
        if (results == null || results.isEmpty()) {
            return Collections.emptyMap();
        }

        Map<EvaluationDifficulty, List<EvaluationReport.QuestionResult>> grouped = results.stream()
                .collect(Collectors.groupingBy(r ->
                        r.getDifficulty() == null ? EvaluationDifficulty.UNKNOWN : r.getDifficulty()));

        Map<EvaluationDifficulty, EvaluationReport.Metrics> byDifficulty = new EnumMap<>(EvaluationDifficulty.class);
        for (Map.Entry<EvaluationDifficulty, List<EvaluationReport.QuestionResult>> entry : grouped.entrySet()) {
            byDifficulty.put(entry.getKey(), aggregateMetrics(entry.getValue(), topK));
        }
        return byDifficulty;
    }

    /**
     * 构建策略对比列表
     */
    private List<EvaluationReport.StrategyComparisonItem> buildComparison(
            Map<EvaluationStrategy, EvaluationReport.StrategyReport> strategies) {
        if (strategies == null || strategies.isEmpty()) {
            return Collections.emptyList();
        }
        return strategies.values().stream()
                .sorted(Comparator.comparing(r -> r.getStrategy().name()))
                .map(r -> {
                    EvaluationReport.StrategyComparisonItem item = new EvaluationReport.StrategyComparisonItem();
                    item.setStrategy(r.getStrategy());
                    item.setRecallAtK(r.getOverall() == null ? 0.0 : r.getOverall().getRecallAtK());
                    item.setPrecisionAtK(r.getOverall() == null ? 0.0 : r.getOverall().getPrecisionAtK());
                    item.setMrr(r.getOverall() == null ? 0.0 : r.getOverall().getMrr());
                    return item;
                })
                .toList();
    }

    /**
     * 保持策略顺序稳定
     */
    private Map<EvaluationStrategy, EvaluationReport.StrategyReport> toStableOrder(
            Map<EvaluationStrategy, EvaluationReport.StrategyReport> input) {
        if (input == null || input.isEmpty()) {
            return Collections.emptyMap();
        }
        return input.entrySet().stream()
                .sorted(Map.Entry.comparingByKey(Comparator.comparing(Enum::name)))
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        Map.Entry::getValue,
                        (a, b) -> a,
                        LinkedHashMap::new
                ));
    }

    /**
     * 解析测试集 JSON
     */
    private EvaluationTestset parseTestsetJson(String rawJson, String sourceHint) {
        if (rawJson == null || rawJson.isBlank()) {
            throw new CustomException("测试集内容为空: " + sourceHint, HttpStatus.BAD_REQUEST);
        }
        try {
            return objectMapper.readValue(rawJson, EvaluationTestset.class);
        } catch (JsonProcessingException e) {
            String msg = "测试集 JSON 解析失败: " + sourceHint + "；错误: " + e.getOriginalMessage();
            throw new CustomException(msg, HttpStatus.BAD_REQUEST);
        } catch (Exception e) {
            throw new CustomException("测试集解析失败: " + e.getMessage(), HttpStatus.BAD_REQUEST);
        }
    }
}
