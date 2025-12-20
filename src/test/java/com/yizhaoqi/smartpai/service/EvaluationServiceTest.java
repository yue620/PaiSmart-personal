package com.yizhaoqi.smartpai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.yizhaoqi.smartpai.entity.evaluation.EvaluationReport;
import com.yizhaoqi.smartpai.entity.evaluation.EvaluationStrategy;
import com.yizhaoqi.smartpai.entity.evaluation.EvaluationTestset;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.io.File;
import java.util.EnumSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * EvaluationService 集成测试
 *
 * 运行前请确保：
 * 1. ES 服务已启动且有数据
 * 2. 测试集文件存在
 * 3. 测试用户存在
 */
@SpringBootTest
class EvaluationServiceTest {

    @Autowired
    private EvaluationService evaluationService;

    // 测试集路径（根据实际情况修改）
    private static final String TESTSET_PATH = "E:/java/PaiSmart/evaluation-testset.json";
    // 语义改写版测试集（口语化/模糊表达，用于测试向量检索优势）
    private static final String TESTSET_SEMANTIC_PATH = "E:/java/PaiSmart/evaluation-testset-semantic.json";
    // 企业文档测试集（英文，专为向量检索优势设计）
    private static final String TESTSET_ENTERPRISE_PATH = "E:/java/PaiSmart/evaluation-testset-enterprise.json";

    // 测试用户ID（需要是系��中存在的用户，且有权限访问测试文档）
    private static final String TEST_USER_ID = "1";

    // 默认 topK
    private static final int DEFAULT_TOP_K = 5;

    @Test
    void testLoadTestset() {
        // 测试加载测试集
        EvaluationTestset testset = evaluationService.loadTestsetFromFile(TESTSET_PATH);

        assertNotNull(testset, "测试集不应为空");
        assertNotNull(testset.getTestset(), "测试集问题列表不应为空");
        assertFalse(testset.getTestset().isEmpty(), "测试集问题列表不应为空");

        System.out.println("=== 测试集加载成功 ===");
        System.out.println("总问题数: " + testset.getTestset().size());
        System.out.println("描述: " + (testset.getMetadata() != null ? testset.getMetadata().getDescription() : "无"));
    }

    @Test
    void testEvaluateSingleStrategy() throws Exception {
        // 测试单策略评测（仅混合检索）
        Set<EvaluationStrategy> strategies = EnumSet.of(EvaluationStrategy.HYBRID);

        EvaluationReport report = evaluationService.evaluateFromFile(
                TESTSET_PATH,
                TEST_USER_ID,
                DEFAULT_TOP_K,
                strategies,
                false  // 不包含详细结果
        );

        assertNotNull(report, "评测报告不应为空");
        assertNotNull(report.getStrategies(), "策略报告不应为空");
        assertTrue(report.getStrategies().containsKey(EvaluationStrategy.HYBRID), "应包含 HYBRID 策略结果");

        // 打印结果
        printReport(report, "单策略评测（HYBRID）");
    }

    @Test
    void testEvaluateAllStrategies() throws Exception {
        // 测试全部策略对比评测
        EvaluationReport report = evaluationService.evaluateFromFile(
                TESTSET_PATH,
                TEST_USER_ID,
                DEFAULT_TOP_K,
                null,  // null 表示全部策略
                false
        );

        assertNotNull(report, "评测报告不应为空");
        assertEquals(3, report.getStrategies().size(), "应包含 3 种策略结果");

        // 打印结果
        printReport(report, "全策略对比评测");
    }

    @Test
    void testEvaluateWithDetails() throws Exception {
        // 测试包含详细结果的评测（仅 HYBRID 以减少输出）
        Set<EvaluationStrategy> strategies = EnumSet.of(EvaluationStrategy.HYBRID);

        EvaluationReport report = evaluationService.evaluateFromFile(
                TESTSET_PATH,
                TEST_USER_ID,
                DEFAULT_TOP_K,
                strategies,
                true  // 包含详细结果
        );

        assertNotNull(report, "评测报告不应为空");
        EvaluationReport.StrategyReport hybridReport = report.getStrategies().get(EvaluationStrategy.HYBRID);
        assertNotNull(hybridReport.getDetails(), "应包含详细结果");
        assertFalse(hybridReport.getDetails().isEmpty(), "详细结果不应为空");

        // 打印部分详细结果
        System.out.println("\n=== 包含详情的评测结果（前5条） ===");
        hybridReport.getDetails().stream().limit(5).forEach(q -> {
            System.out.printf("问题ID: %s, Recall@K: %.4f, Precision@K: %.4f, RR: %.4f, 命中: %d/%d%n",
                    q.getId(), q.getRecallAtK(), q.getPrecisionAtK(), q.getReciprocalRank(),
                    q.getHitCountAtK(), q.getRelevantCount());
        });
    }

    @Test
    void testDifferentTopK() throws Exception {
        // 测试不同 topK 值的影响
        int[] topKValues = {5, 10, 20};
        Set<EvaluationStrategy> strategies = EnumSet.of(EvaluationStrategy.HYBRID);

        System.out.println("\n=== 不同 topK 对比 (HYBRID) ===");
        System.out.println("topK\tRecall@K\tPrecision@K\tMRR\t\tHitRate");
        System.out.println("----\t--------\t-----------\t---\t\t-------");

        for (int topK : topKValues) {
            EvaluationReport report = evaluationService.evaluateFromFile(
                    TESTSET_PATH,
                    TEST_USER_ID,
                    topK,
                    strategies,
                    false
            );

            EvaluationReport.Metrics metrics = report.getStrategies().get(EvaluationStrategy.HYBRID).getOverall();
            System.out.printf("%d\t%.4f\t\t%.4f\t\t%.4f\t\t%.4f%n",
                    topK, metrics.getRecallAtK(), metrics.getPrecisionAtK(),
                    metrics.getMrr(), metrics.getHitRateAtK());
        }
    }

    /**
     * 主评测入口 - 运行完整评测并输出报告
     */
    @Test
    void runFullEvaluation() throws Exception {
        System.out.println("\n");
        System.out.println("╔════════════════════════════════════════════════════════════════╗");
        System.out.println("║              RAG 检索质量评测 - 完整报告                        ║");
        System.out.println("╚════════════════════════════════════════════════════════════════╝");

        // 检查测试集文件是否存在
        File testsetFile = new File(TESTSET_PATH);
        if (!testsetFile.exists()) {
            System.out.println("错误: 测试集文件不存在: " + TESTSET_PATH);
            return;
        }

        // 执行评测
        long startTime = System.currentTimeMillis();
        EvaluationReport report = evaluationService.evaluateFromFile(
                TESTSET_PATH,
                TEST_USER_ID,
                DEFAULT_TOP_K,
                null,  // 全部策略
                false
        );
        long duration = System.currentTimeMillis() - startTime;

        // 输出报告
        System.out.println("\n【基本信息】");
        System.out.println("  测试集: " + TESTSET_ENTERPRISE_PATH);
        System.out.println("  问题数: " + report.getEvaluatedQuestions());
        System.out.println("  Top-K:  " + report.getTopK());
        System.out.println("  耗时:   " + duration + " ms");

        System.out.println("\n【策略对比结果】");
        System.out.println("┌──────────────┬──────────┬─────────────┬──────────┬──────────┐");
        System.out.println("│ 策略         │ Recall@K │ Precision@K │ MRR      │ HitRate  │");
        System.out.println("├──────────────┼──────────┼─────────────┼──────────┼──────────┤");

        for (EvaluationReport.StrategyComparisonItem item : report.getStrategyComparison()) {
            EvaluationReport.Metrics metrics = report.getStrategies().get(item.getStrategy()).getOverall();
            System.out.printf("│ %-12s │ %8.4f │ %11.4f │ %8.4f │ %8.4f │%n",
                    item.getStrategy().name(),
                    item.getRecallAtK(),
                    item.getPrecisionAtK(),
                    item.getMrr(),
                    metrics.getHitRateAtK());
        }
        System.out.println("└──────────────┴──────────┴─────────────┴──────────┴──────────┘");

        // 按难度分组
        System.out.println("\n【按难度分组 - HYBRID 策略】");
        EvaluationReport.StrategyReport hybridReport = report.getStrategies().get(EvaluationStrategy.HYBRID);
        if (hybridReport.getByDifficulty() != null) {
            System.out.println("┌──────────┬──────────┬─────────────┬──────────┬──────────┐");
            System.out.println("│ 难度     │ Recall@K │ Precision@K │ MRR      │ 问题数   │");
            System.out.println("├──────────┼──────────┼─────────────┼──────────┼──────────┤");
            hybridReport.getByDifficulty().forEach((difficulty, metrics) -> {
                System.out.printf("│ %-8s │ %8.4f │ %11.4f │ %8.4f │ %8d │%n",
                        difficulty.toJsonValue(),
                        metrics.getRecallAtK(),
                        metrics.getPrecisionAtK(),
                        metrics.getMrr(),
                        metrics.getQuestionCount());
            });
            System.out.println("└──────────┴──────────┴─────────────┴──────────┴──────────┘");
        }

        // 输出 JSON 格式报告
        System.out.println("\n【JSON 格式报告】");
        ObjectMapper mapper = new ObjectMapper();
        mapper.enable(SerializationFeature.INDENT_OUTPUT);
        String jsonReport = mapper.writeValueAsString(report);
        System.out.println(jsonReport);

        System.out.println("\n评测完成！");
    }

    /**
     * 综合评测 - 测试 TOP3, TOP5, TOP10 并对比所有策略
     */
    @Test
    void runComprehensiveEvaluation() throws Exception {
        System.out.println("\n");
        System.out.println("╔════════════════════════════════════════════════════════════════════════════╗");
        System.out.println("║           RAG 检索质量评测 - 多 TopK 综合对比报告                           ║");
        System.out.println("║           HYBRID 权重配置: KNN 0.5 : BM25 0.5                              ║");
        System.out.println("╚════════════════════════════════════════════════════════════════════════════╝");

        File testsetFile = new File(TESTSET_PATH);
        if (!testsetFile.exists()) {
            System.out.println("错误: 测试集文件不存在: " + TESTSET_PATH);
            return;
        }

        int[] topKValues = {5 ,20};

        // 存储所有结果用于最终汇总
        java.util.Map<Integer, EvaluationReport> reports = new java.util.LinkedHashMap<>();

        for (int topK : topKValues) {
            System.out.println("\n━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
            System.out.println("  正在评测 Top-" + topK + " ...");
            System.out.println("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");

            long startTime = System.currentTimeMillis();
            EvaluationReport report = evaluationService.evaluateFromFile(
                    TESTSET_PATH,
                    TEST_USER_ID,
                    topK,
                    null,
                    false
            );
            long duration = System.currentTimeMillis() - startTime;
            reports.put(topK, report);

            System.out.println("  完成！耗时: " + duration + " ms");
        }

        // 输出汇总表格
        System.out.println("\n");
        System.out.println("╔════════════════════════════════════════════════════════════════════════════╗");
        System.out.println("║                            评测结果汇总                                    ║");
        System.out.println("╚════════════════════════════════════════════════════════════════════════════╝");

        // 按策略分组输出
        for (EvaluationStrategy strategy : EvaluationStrategy.values()) {
            System.out.println("\n【" + strategy.name() + " 策略】");
            System.out.println("┌────────┬──────────┬─────────────┬──────────┬──────────┐");
            System.out.println("│ Top-K  │ Recall@K │ Precision@K │ MRR      │ HitRate  │");
            System.out.println("├────────┼──────────┼─────────────┼──────────┼──────────┤");

            for (int topK : topKValues) {
                EvaluationReport report = reports.get(topK);
                EvaluationReport.Metrics metrics = report.getStrategies().get(strategy).getOverall();
                System.out.printf("│ %-6d │ %8.4f │ %11.4f │ %8.4f │ %8.4f │%n",
                        topK,
                        metrics.getRecallAtK(),
                        metrics.getPrecisionAtK(),
                        metrics.getMrr(),
                        metrics.getHitRateAtK());
            }
            System.out.println("└────────┴──────────┴─────────────┴──────────┴──────────┘");
        }

        // 输出横向对比（固定 TopK，对比策略）
        System.out.println("\n【策略横向对比】");
        for (int topK : topKValues) {
            EvaluationReport report = reports.get(topK);
            System.out.println("\n  Top-" + topK + ":");
            System.out.println("  ┌──────────────┬──────────┬─────────────┬──────────┬──────────┐");
            System.out.println("  │ 策略         │ Recall@K │ Precision@K │ MRR      │ HitRate  │");
            System.out.println("  ├──────────────┼──────────┼─────────────┼──────────┼──────────┤");

            for (EvaluationReport.StrategyComparisonItem item : report.getStrategyComparison()) {
                EvaluationReport.Metrics metrics = report.getStrategies().get(item.getStrategy()).getOverall();
                System.out.printf("  │ %-12s │ %8.4f │ %11.4f │ %8.4f │ %8.4f │%n",
                        item.getStrategy().name(),
                        item.getRecallAtK(),
                        item.getPrecisionAtK(),
                        item.getMrr(),
                        metrics.getHitRateAtK());
            }
            System.out.println("  └──────────────┴──────────┴─────────────┴──────────┴──────────┘");
        }

        System.out.println("\n════════════════════════════════════════════════════════════════════════════");
        System.out.println("  综合评测完成！");
        System.out.println("════════════════════════════════════════════════════════════════════════════");
    }

    /**
     * 对比评测 - 原始测试集 vs 语义改写测试集
     * 验证向量检索在语义理解上的优势
     */
    @Test
    void runSemanticComparisonEvaluation() throws Exception {
        System.out.println("\n");
        System.out.println("╔════════════════════════════════════════════════════════════════════════════╗");
        System.out.println("║     RAG 检索评测 - 原始问题 vs 语义改写问题 对比                            ║");
        System.out.println("║     验证向量检索在语义理解上的优势                                          ║");
        System.out.println("╚════════════════════════════════════════════════════════════════════════════╝");

        File originalFile = new File(TESTSET_PATH);
        File semanticFile = new File(TESTSET_SEMANTIC_PATH);

        if (!originalFile.exists()) {
            System.out.println("错误: 原始测试集文件不存在: " + TESTSET_PATH);
            return;
        }
        if (!semanticFile.exists()) {
            System.out.println("错误: 语义改写测试集文件不存在: " + TESTSET_SEMANTIC_PATH);
            return;
        }

        int topK = 10;

        // 评测原始测试集
        System.out.println("\n━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
        System.out.println("  正在评测【原始测试集】（关键词明确）...");
        System.out.println("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");

        EvaluationReport originalReport = evaluationService.evaluateFromFile(
                TESTSET_PATH, TEST_USER_ID, topK, null, false);
        System.out.println("  完成！问题数: " + originalReport.getEvaluatedQuestions());

        // 评测语义改写测试集
        System.out.println("\n━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
        System.out.println("  正在评测【语义改写测试集】（口语化/模糊表达）...");
        System.out.println("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");

        EvaluationReport semanticReport = evaluationService.evaluateFromFile(
                TESTSET_SEMANTIC_PATH, TEST_USER_ID, topK, null, false);
        System.out.println("  完成！问题数: " + semanticReport.getEvaluatedQuestions());

        // 输出对比结果
        System.out.println("\n");
        System.out.println("╔════════════════════════════════════════════════════════════════════════════╗");
        System.out.println("║                          对比结果汇总                                      ║");
        System.out.println("╚════════════════════════════════════════════════════════════════════════════╝");

        System.out.println("\n【原始测试集】（关键词明确，如: JVM、HashMap、synchronized）");
        System.out.println("┌──────────────┬──────────┬─────────────┬──────────┬──────────┐");
        System.out.println("│ 策略         │ Recall@K │ Precision@K │ MRR      │ HitRate  │");
        System.out.println("├──────────────┼──────────┼─────────────┼──────────┼──────────┤");
        for (EvaluationStrategy strategy : EvaluationStrategy.values()) {
            EvaluationReport.Metrics m = originalReport.getStrategies().get(strategy).getOverall();
            System.out.printf("│ %-12s │ %8.4f │ %11.4f │ %8.4f │ %8.4f │%n",
                    strategy.name(), m.getRecallAtK(), m.getPrecisionAtK(), m.getMrr(), m.getHitRateAtK());
        }
        System.out.println("└──────────────┴──────────┴─────────────┴──────────┴──────────┘");

        System.out.println("\n【语义改写测试集】（口语化/模糊，如: 存键值对的容器、那个保证线程安全的关键字）");
        System.out.println("┌──────────────┬──────────┬─────────────┬──────────┬──────────┐");
        System.out.println("│ 策略         │ Recall@K │ Precision@K │ MRR      │ HitRate  │");
        System.out.println("├──────────────┼──────────┼─────────────┼──────────┼──────────┤");
        for (EvaluationStrategy strategy : EvaluationStrategy.values()) {
            EvaluationReport.Metrics m = semanticReport.getStrategies().get(strategy).getOverall();
            System.out.printf("│ %-12s │ %8.4f │ %11.4f │ %8.4f │ %8.4f │%n",
                    strategy.name(), m.getRecallAtK(), m.getPrecisionAtK(), m.getMrr(), m.getHitRateAtK());
        }
        System.out.println("└──────────────┴──────────┴─────────────┴──────────┴──────────┘");

        // 计算差异
        System.out.println("\n【指标变化 (语义改写 - 原始)】");
        System.out.println("┌──────────────┬────────────┬───────────────┬────────────┬────────────┐");
        System.out.println("│ 策略         │ ΔRecall@K  │ ΔPrecision@K  │ ΔMRR       │ ΔHitRate   │");
        System.out.println("├──────────────┼────────────┼───────────────┼────────────┼────────────┤");
        for (EvaluationStrategy strategy : EvaluationStrategy.values()) {
            EvaluationReport.Metrics orig = originalReport.getStrategies().get(strategy).getOverall();
            EvaluationReport.Metrics sem = semanticReport.getStrategies().get(strategy).getOverall();
            double dRecall = sem.getRecallAtK() - orig.getRecallAtK();
            double dPrecision = sem.getPrecisionAtK() - orig.getPrecisionAtK();
            double dMrr = sem.getMrr() - orig.getMrr();
            double dHitRate = sem.getHitRateAtK() - orig.getHitRateAtK();
            System.out.printf("│ %-12s │ %+10.4f │ %+13.4f │ %+10.4f │ %+10.4f │%n",
                    strategy.name(), dRecall, dPrecision, dMrr, dHitRate);
        }
        System.out.println("└──────────────┴────────────┴───────────────┴────────────┴────────────┘");

        System.out.println("\n【结论分析】");
        System.out.println("  - 如果 KNN_ONLY 在语义改写集上的下降幅度 < BM25_ONLY，说明向量检索更擅长语义理解");
        System.out.println("  - 如果 HYBRID 在语义改写集上表现优于 BM25_ONLY，说明混合策略的价值");

        System.out.println("\n════════════════════════════════════════════════════════════════════════════");
        System.out.println("  语义对比评测完成！");
        System.out.println("════════════════════════════════════════════════════════════════════════════");
    }

    /**
     * 企业文档评测 - 英文测试集，专为向量检索优势设计
     * 运行前需要先执行 EnterpriseDocsImportTest.importEnterpriseDocs() 导入数据
     */
    @Test
    void runEnterpriseDocsEvaluation() throws Exception {
        System.out.println("\n");
        System.out.println("╔════════════════════════════════════════════════════════════════════════════╗");
        System.out.println("║     Enterprise Docs Evaluation - Embedding vs BM25                        ║");
        System.out.println("║     Queries: casual language | Documents: technical terminology           ║");
        System.out.println("╚════════════════════════════════════════════════════════════════════════════╝");

        File testsetFile = new File(TESTSET_ENTERPRISE_PATH);
        if (!testsetFile.exists()) {
            System.out.println("Error: Testset file not found: " + TESTSET_ENTERPRISE_PATH);
            return;
        }

        int[] topKValues = {5,10};

        // 存储所有结果
        java.util.Map<Integer, EvaluationReport> reports = new java.util.LinkedHashMap<>();

        for (int topK : topKValues) {
            System.out.println("\n  Evaluating Top-" + topK + " ...");
            EvaluationReport report = evaluationService.evaluateFromFile(
                    TESTSET_ENTERPRISE_PATH, TEST_USER_ID, topK, null, false);
            reports.put(topK, report);
            System.out.println("  Done! Questions: " + report.getEvaluatedQuestions());
        }

        // 输出结果
        System.out.println("\n");
        System.out.println("╔════════════════════════════════════════════════════════════════════════════╗");
        System.out.println("║                          Evaluation Results                                ║");
        System.out.println("╚════════════════════════════════════════════════════════════════════════════╝");

        // 按策略输出
        for (EvaluationStrategy strategy : EvaluationStrategy.values()) {
            System.out.println("\n【" + strategy.name() + "】");
            System.out.println("┌────────┬──────────┬─────────────┬──────────┬──────────┐");
            System.out.println("│ Top-K  │ Recall@K │ Precision@K │ MRR      │ HitRate  │");
            System.out.println("├────────┼──────────┼─────────────┼──────────┼──────────┤");

            for (int topK : topKValues) {
                EvaluationReport.Metrics m = reports.get(topK).getStrategies().get(strategy).getOverall();
                System.out.printf("│ %-6d │ %8.4f │ %11.4f │ %8.4f │ %8.4f │%n",
                        topK, m.getRecallAtK(), m.getPrecisionAtK(), m.getMrr(), m.getHitRateAtK());
            }
            System.out.println("└────────┴──────────┴─────────────┴──────────┴──────────┘");
        }

        // 策略对比（Top-10）
        System.out.println("\n【Strategy Comparison (Top-10)】");
        System.out.println("┌──────────────┬──────────┬─────────────┬──────────┬──────────┐");
        System.out.println("│ Strategy     │ Recall@K │ Precision@K │ MRR      │ HitRate  │");
        System.out.println("├──────────────┼──────────┼─────────────┼──────────┼──────────┤");

        EvaluationReport report10 = reports.get(10);
        for (EvaluationStrategy strategy : EvaluationStrategy.values()) {
            EvaluationReport.Metrics m = report10.getStrategies().get(strategy).getOverall();
            System.out.printf("│ %-12s │ %8.4f │ %11.4f │ %8.4f │ %8.4f │%n",
                    strategy.name(), m.getRecallAtK(), m.getPrecisionAtK(), m.getMrr(), m.getHitRateAtK());
        }
        System.out.println("└──────────────┴──────────┴─────────────┴──────────┴──────────┘");

        // 预期分析
        System.out.println("\n【Expected Analysis】");
        System.out.println("  - KNN_ONLY should outperform BM25_ONLY (queries use casual language)");
        System.out.println("  - HYBRID should show balanced performance");
        System.out.println("  - BM25 may struggle with queries like 'running out of connections' vs 'connection pool'");

        System.out.println("\n════════════════════════════════════════════════════════════════════════════");
        System.out.println("  Enterprise Docs Evaluation Complete!");
        System.out.println("════════════════════════════════════════════════════════════════════════════");
    }

    // ==================== 工具方法 ====================

    private void printReport(EvaluationReport report, String title) {
        System.out.println("\n=== " + title + " ===");
        System.out.println("问题数: " + report.getEvaluatedQuestions());
        System.out.println("耗时: " + report.getDurationMs() + " ms");

        System.out.println("\n策略对比:");
        System.out.println("Strategy\t\tRecall@K\tPrecision@K\tMRR");
        System.out.println("--------\t\t--------\t-----------\t---");

        for (EvaluationReport.StrategyComparisonItem item : report.getStrategyComparison()) {
            System.out.printf("%s\t\t%.4f\t\t%.4f\t\t%.4f%n",
                    item.getStrategy().name(),
                    item.getRecallAtK(),
                    item.getPrecisionAtK(),
                    item.getMrr());
        }
    }
}
