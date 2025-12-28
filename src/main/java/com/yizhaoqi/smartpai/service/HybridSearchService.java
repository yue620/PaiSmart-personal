package com.yizhaoqi.smartpai.service;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import com.yizhaoqi.smartpai.client.EmbeddingClient;
import com.yizhaoqi.smartpai.entity.EsDocument;
import com.yizhaoqi.smartpai.entity.SearchResult;
import com.yizhaoqi.smartpai.model.User;
import com.yizhaoqi.smartpai.exception.CustomException;
import com.yizhaoqi.smartpai.repository.UserRepository;
import com.yizhaoqi.smartpai.repository.FileUploadRepository;
import com.yizhaoqi.smartpai.model.FileUpload;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import co.elastic.clients.elasticsearch._types.query_dsl.Operator;

import java.util.Collections;
import java.util.List;
import java.util.ArrayList;
import java.util.Set;
import java.util.Map;
import java.util.HashMap;
import java.util.Comparator;
import java.util.stream.Collectors;

/**
 * 混合搜索服务，结合文本匹配和向量相似度搜索
 * 支持权限过滤，确保用户只能搜索其有权限访问的文档
 */
@Service
public class HybridSearchService {

    private static final Logger logger = LoggerFactory.getLogger(HybridSearchService.class);

    // 统一候选池预算（公平对比各策略）
    private static final int DEFAULT_RECALL_SIZE = 6;              // 各策略统一的候选池大小
    private static final int DEFAULT_NUM_CANDIDATES = 18;          // HNSW 搜索强度（ANN 精度参数）

    // RRF (Reciprocal Rank Fusion) 参数
    private static final int DEFAULT_RRF_K = 50;                    // RRF 公式中的 k 参数

    @Autowired
    private ElasticsearchClient esClient;


    @Autowired
    private EmbeddingClient embeddingClient;

    @Autowired
    private UserService userService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private OrgTagCacheService orgTagCacheService;

    @Autowired
    private FileUploadRepository fileUploadRepository;

    /**
     * 使用文本匹配和向量相似度进行混合搜索，支持权限过滤
     * 该方法确保用户只能搜索其有权限访问的文档（自己的文档、公开文档、所属组织的文档）
     *
     * @param query  查询字符串
     * @param userId 用户ID
     * @param topK   返回结果数量
     * @return 搜索结果列表
     */
    public List<SearchResult> searchWithPermission(String query, String userId, int topK) {
        logger.debug("开始带权限搜索，查询: {}, 用户ID: {}", query, userId);
        
        try {
            // 获取用户有效的组织标签（包含层级关系）
            List<String> userEffectiveTags = getUserEffectiveOrgTags(userId);
            logger.debug("用户 {} 的有效组织标签: {}", userId, userEffectiveTags);

            // 获取用户的数据库ID用于权限过滤
            String userDbId = getUserDbId(userId);
            logger.debug("用户 {} 的数据库ID: {}", userId, userDbId);

            // 生成查询向量
            final List<Float> queryVector = embedToVectorList(query);

            // 如果向量生成失败，仅使用文本匹配
            if (queryVector == null) {
                logger.warn("向量生成失败，仅使用文本匹配进行搜索");
                return textOnlySearchWithPermission(query, userDbId, userEffectiveTags, topK);
            }

            logger.debug("向量生成成功，开始执行混合搜索 KNN");

            SearchResponse<EsDocument> response = esClient.search(s -> {
                        s.index("knowledge_base");
                        // KNN 召回（使用统一候选池预算）
                        int recallK = DEFAULT_RECALL_SIZE;
                        s.knn(kn -> kn
                                .field("vector")
                                .queryVector(queryVector)
                                .k(recallK)
                                .numCandidates(DEFAULT_NUM_CANDIDATES)
                                .filter(f -> f.bool(bf -> bf
                                        // 条件1: 用户可访问自己的文档
                                        .should(s1 -> s1.term(t -> t.field("userId").value(userDbId)))
                                        // 条件2: 公开文档
                                        .should(s2 -> s2.term(t -> t.field("public").value(true)))
                                        // 条件3: 组织标签
                                        .should(s3 -> {
                                            if (userEffectiveTags.isEmpty()) {
                                                return s3.matchNone(mn -> mn);
                                            } else if (userEffectiveTags.size() == 1) {
                                                return s3.term(t -> t.field("orgTag").value(userEffectiveTags.get(0)));
                                            } else {
                                                return s3.bool(inner -> {
                                                    userEffectiveTags.forEach(tag -> inner.should(sh2 -> sh2.term(t -> t.field("orgTag").value(tag))));
                                                    return inner;
                                                });
                                            }
                                        })
                                ))
                        );
                        // 使用 match_all 作为主查询，不过滤 KNN 召回结果
                        // BM25 的作用仅放到 rescore 阶段做重排加分
                        s.query(q -> q.matchAll(ma -> ma));

                        // 第二阶段 BM25 rescore
                        s.rescore(r -> r
                                .windowSize(recallK)
                                .query(rq -> rq
                                        .queryWeight(0.5d)               // KNN 语义相似度权重
                                        .rescoreQueryWeight(0.5d)        // BM25 关键词匹配权重
                                        .query(rqq -> rqq.match(m -> m
                                                .field("textContent")
                                                .query(query)
                                                .operator(Operator.Or)
                                        ))
                                )
                        );
                        s.size(topK);
                        return s;
                    }, EsDocument.class);

            logger.debug("Elasticsearch查询执行完成，命中数量: {}, 最大分数: {}", 
                response.hits().total().value(), response.hits().maxScore());

            List<SearchResult> results = response.hits().hits().stream()
                    .map(hit -> {
                        assert hit.source() != null;
                        logger.debug("搜索结果 - 文件: {}, 块: {}, 分数: {}, 内容: {}", 
                            hit.source().getFileMd5(), hit.source().getChunkId(), hit.score(), 
                            hit.source().getTextContent().substring(0, Math.min(50, hit.source().getTextContent().length())));
                        return new SearchResult(
                                hit.source().getFileMd5(),
                                hit.source().getChunkId(),
                                hit.source().getTextContent(),
                                hit.score(),
                                hit.source().getUserId(),
                                hit.source().getOrgTag(),
                                hit.source().isPublic()
                        );
                    })
                    .toList();

            logger.debug("返回搜索结果数量: {}", results.size());
            attachFileNames(results);
            return results;
        } catch (Exception e) {
            logger.error("带权限的搜索失败", e);
            // 发生异常时尝试使用纯文本搜索作为后备方案
            try {
                logger.info("尝试使用纯文本搜索作为后备方案");
                return textOnlySearchWithPermission(query, getUserDbId(userId), getUserEffectiveOrgTags(userId), topK);
            } catch (Exception fallbackError) {
                logger.error("后备搜索也失败", fallbackError);
                return Collections.emptyList();
            }
        }
    }

    /**
     * RRF (Reciprocal Rank Fusion) 混合检索（带权限）
     * 分别做 KNN 召回与 BM25 召回，再用 RRF 融合排序
     *
     * 优点：
     * - 不依赖 score 的量纲一致性，比线性加权更稳定
     * - KNN 和 BM25 结果取并集，真正实现优势互补
     *
     * @param query  查询字符串
     * @param userId 用户ID
     * @param topK   返回结果数量
     * @return 融合后的搜索结果列表
     */
    public List<SearchResult> rrfSearchWithPermission(String query, String userId, int topK) {
        logger.debug("开始 RRF 混合检索，query: {}, userId: {}, topK: {}", query, userId, topK);

        if (topK <= 0) {
            logger.warn("topK 参数无效: {}，返回空结果", topK);
            return Collections.emptyList();
        }

        try {
            List<String> userEffectiveTags = getUserEffectiveOrgTags(userId);
            String userDbId = getUserDbId(userId);

            // 使用统一候选池预算
            final int recallSize = DEFAULT_RECALL_SIZE;
            final int numCandidates = DEFAULT_NUM_CANDIDATES;
            final int rrfK = DEFAULT_RRF_K;

            // 生成查询向量
            final List<Float> queryVector = embedToVectorList(query);
            if (queryVector == null) {
                logger.warn("向量生成失败，RRF 退化为纯 BM25");
                return textOnlySearchWithPermission(query, userDbId, userEffectiveTags, topK);
            }

            Query permissionFilter = buildPermissionFilterQuery(userDbId, userEffectiveTags);

            // 1) KNN 召回
            SearchResponse<EsDocument> knnResponse = esClient.search(s -> s
                            .index("knowledge_base")
                            .knn(kn -> kn
                                    .field("vector")
                                    .queryVector(queryVector)
                                    .k(recallSize)
                                    .numCandidates(numCandidates)
                                    .filter(permissionFilter)
                            )
                            .query(q -> q.matchAll(ma -> ma))
                            .size(recallSize),
                    EsDocument.class
            );

            List<SearchResult> knnResults = knnResponse.hits().hits().stream()
                    .map(hit -> {
                        EsDocument doc = hit.source();
                        return new SearchResult(
                                doc.getFileMd5(), doc.getChunkId(), doc.getTextContent(),
                                hit.score(), doc.getUserId(), doc.getOrgTag(), doc.isPublic()
                        );
                    }).toList();

            // 2) BM25 召回
            SearchResponse<EsDocument> bm25Response = esClient.search(s -> s
                            .index("knowledge_base")
                            .query(q -> q.bool(b -> b
                                    .must(m -> m.match(mm -> mm.field("textContent").query(query)))
                                    .filter(permissionFilter)
                            ))
                            .size(recallSize),
                    EsDocument.class
            );

            List<SearchResult> bm25Results = bm25Response.hits().hits().stream()
                    .map(hit -> {
                        EsDocument doc = hit.source();
                        return new SearchResult(
                                doc.getFileMd5(), doc.getChunkId(), doc.getTextContent(),
                                hit.score(), doc.getUserId(), doc.getOrgTag(), doc.isPublic()
                        );
                    }).toList();

            logger.debug("RRF 召回完成：knn={}, bm25={}", knnResults.size(), bm25Results.size());

            // 3) RRF 融合：score(doc) = Σ 1/(rrfK + rank)
            Map<String, Double> rrfScores = new HashMap<>();
            Map<String, SearchResult> merged = new HashMap<>();

            accumulateRrf(rrfScores, merged, knnResults, rrfK);
            accumulateRrf(rrfScores, merged, bm25Results, rrfK);

            // 4) 按 RRF 分数排序
            List<SearchResult> fused = new ArrayList<>(merged.values());
            fused.sort(Comparator.comparingDouble(
                    (SearchResult r) -> rrfScores.getOrDefault(resultKey(r), 0.0d)
            ).reversed());

            if (fused.size() > topK) {
                fused = fused.subList(0, topK);
            }

            // 设置 RRF 分数
            for (SearchResult r : fused) {
                r.setScore(rrfScores.getOrDefault(resultKey(r), 0.0d));
            }

            attachFileNames(fused);
            return fused;
        } catch (Exception e) {
            logger.error("RRF 混合检索失败", e);
            return Collections.emptyList();
        }
    }

    /**
     * 构造权限过滤 Query
     */
    private Query buildPermissionFilterQuery(String userDbId, List<String> userEffectiveTags) {
        return Query.of(q -> q.bool(bf -> {
            bf.minimumShouldMatch("1");
            bf.should(s1 -> s1.term(t -> t.field("userId").value(userDbId)));
            bf.should(s2 -> s2.term(t -> t.field("public").value(true)));
            bf.should(s3 -> {
                if (userEffectiveTags == null || userEffectiveTags.isEmpty()) {
                    return s3.matchNone(mn -> mn);
                }
                if (userEffectiveTags.size() == 1) {
                    return s3.term(t -> t.field("orgTag").value(userEffectiveTags.get(0)));
                }
                return s3.bool(inner -> {
                    userEffectiveTags.forEach(tag -> inner.should(sh -> sh.term(t -> t.field("orgTag").value(tag))));
                    return inner;
                });
            });
            return bf;
        }));
    }

    /**
     * RRF 累加：score += 1/(rrfK + rank)
     */
    private void accumulateRrf(Map<String, Double> rrfScores, Map<String, SearchResult> merged,
                               List<SearchResult> rankedList, int rrfK) {
        int rank = 1;
        for (SearchResult r : rankedList) {
            String key = resultKey(r);
            merged.putIfAbsent(key, r);
            double add = 1.0d / (rrfK + rank);
            rrfScores.put(key, rrfScores.getOrDefault(key, 0.0d) + add);
            rank++;
        }
    }

    private String resultKey(SearchResult r) {
        return r.getFileMd5() + "_" + r.getChunkId();
    }

    /*** 仅使用 KNN 向量相似度的带权限搜索方法（用于评测对比实验）
     * 保留权限过滤，去掉关键词 match 过滤与 BM25 rescore
     *
     * @param query  查询字符串（仅用于生成查询向量）
     * @param userId 用户ID
     * @param topK   返回结果数量
     * @return 搜索结果列表
     */
    public List<SearchResult> knnOnlySearchWithPermission(String query, String userId, int topK) {
        logger.debug("开始纯KNN带权限搜索（评测用，不做降级），查询: {}, 用户ID: {}, topK: {}", query, userId, topK);

        // 参数校验
        if (topK <= 0) {
            logger.warn("topK 参数无效: {}，返回空结果", topK);
            return Collections.emptyList();
        }

        try {
            // 获取用户有效的组织标签（包含层级关系）
            List<String> userEffectiveTags = getUserEffectiveOrgTags(userId);
            logger.debug("用户 {} 的有效组织标签: {}", userId, userEffectiveTags);

            // 获取用户的数据库ID用于权限过滤
            String userDbId = getUserDbId(userId);
            logger.debug("用户 {} 的数据库ID: {}", userId, userDbId);

            // 生成查询向量（纯 KNN 必需向量）
            final List<Float> queryVector = embedToVectorList(query);
            if (queryVector == null) {
                logger.warn("向量生成失败，无法执行纯KNN检索，返回空结果（评测用纯KNN不做降级）");
                return Collections.emptyList();
            }

            // 使用统一候选池预算（先召回 recallSize 条，再截断到 topK）
            final int recallSize = DEFAULT_RECALL_SIZE;
            final int numCandidates = DEFAULT_NUM_CANDIDATES;
            logger.debug("向量生成成功，开始执行纯KNN检索，recallSize: {}, numCandidates: {}, topK: {}",
                    recallSize, numCandidates, topK);

            SearchResponse<EsDocument> response = esClient.search(s -> {
                s.index("knowledge_base");
                // 纯 KNN 召回 + 权限过滤（使用统一候选池）
                s.knn(kn -> kn
                        .field("vector")
                        .queryVector(queryVector)
                        .k(recallSize)
                        .numCandidates(numCandidates)
                        .filter(f -> f.bool(bf -> bf
                                // 显式设置 minimumShouldMatch 防止权限泄漏
                                .minimumShouldMatch("1")
                                // 条件1: 用户可访问自己的文档
                                .should(s1 -> s1.term(t -> t.field("userId").value(userDbId)))
                                // 条件2: 公开文档
                                .should(s2 -> s2.term(t -> t.field("public").value(true)))
                                // 条件3: 组织标签
                                .should(s3 -> {
                                    if (userEffectiveTags.isEmpty()) {
                                        return s3.matchNone(mn -> mn);
                                    } else if (userEffectiveTags.size() == 1) {
                                        return s3.term(t -> t.field("orgTag").value(userEffectiveTags.get(0)));
                                    } else {
                                        return s3.bool(inner -> {
                                            userEffectiveTags.forEach(tag -> inner.should(sh2 -> sh2.term(t -> t.field("orgTag").value(tag))));
                                            return inner;
                                        });
                                    }
                                })
                        ))
                );
                // 纯KNN：不添加 match query，不添加 BM25 rescore
                s.size(recallSize);  // 先召回 recallSize 条
                return s;
            }, EsDocument.class);

            logger.debug("纯KNN查询执行完成，命中数量: {}, 最大分数: {}",
                    response.hits().total().value(), response.hits().maxScore());

            List<SearchResult> results = response.hits().hits().stream()
                    .map(hit -> {
                        assert hit.source() != null;
                        EsDocument doc = hit.source();
                        logger.debug("纯KNN搜索结果 - 文件: {}, 块: {}, 分数: {}, 内容: {}",
                                doc.getFileMd5(), doc.getChunkId(), hit.score(),
                                safeContentPreview(doc.getTextContent(), 50));
                        return new SearchResult(
                                doc.getFileMd5(),
                                doc.getChunkId(),
                                doc.getTextContent(),
                                hit.score(),
                                doc.getUserId(),
                                doc.getOrgTag(),
                                doc.isPublic()
                        );
                    })
                    .toList();

            // 截断到 topK（统一预算后再截断）
            List<SearchResult> truncated = results.size() > topK ? results.subList(0, topK) : results;
            logger.debug("返回纯KNN搜索结果数量: {} (召回 {}, 截断到 {})", truncated.size(), results.size(), topK);
            attachFileNames(truncated);
            return truncated;
        } catch (Exception e) {
            logger.error("纯KNN带权限搜索失败", e);
            return Collections.emptyList();
        }
    }

    /**
     * 仅使用 BM25 文本匹配的带权限搜索方法（用于评测对比实验）
     * 保留权限过滤，不使用向量检索
     *
     * @param query  查询字符串
     * @param userId 用户ID
     * @param topK   返回结果数量
     * @return 搜索结果列表
     */
    public List<SearchResult> bm25OnlySearchWithPermission(String query, String userId, int topK) {
        logger.debug("开始纯BM25带权限搜索（评测用），查询: {}, 用户ID: {}, topK: {}", query, userId, topK);

        // 参数校验
        if (topK <= 0) {
            logger.warn("topK 参数无效: {}，返回空结果", topK);
            return Collections.emptyList();
        }

        try {
            // 获取用户有效的组织标签（包含层级关系）
            List<String> userEffectiveTags = getUserEffectiveOrgTags(userId);
            logger.debug("用户 {} 的有效组织标签: {}", userId, userEffectiveTags);

            // 获取用户的数据库ID用于权限过滤
            String userDbId = getUserDbId(userId);
            logger.debug("用户 {} 的数据库ID: {}", userId, userDbId);

            // 使用统一候选池预算（先召回 recallSize 条，再截断到 topK）
            final int recallSize = DEFAULT_RECALL_SIZE;
            logger.debug("纯BM25检索使用统一候选池: recallSize={}, topK={}", recallSize, topK);

            List<SearchResult> results = textOnlySearchWithPermission(query, userDbId, userEffectiveTags, recallSize);

            // 截断到 topK（统一预算后再截断）
            List<SearchResult> truncated = results.size() > topK ? results.subList(0, topK) : results;
            logger.debug("返回纯BM25搜索结果数量: {} (召回 {}, 截断到 {})", truncated.size(), results.size(), topK);
            return truncated;
        } catch (Exception e) {
            logger.error("纯BM25带权限搜索失败", e);
            return Collections.emptyList();
        }
    }

    /**
     * 仅使用文本匹配的带权限搜索方法（内部方法）
     */
    private List<SearchResult> textOnlySearchWithPermission(String query, String userDbId, List<String> userEffectiveTags, int topK) {
        try {
            logger.debug("开始执行纯文本搜索，用户数据库ID: {}, 标签: {}", userDbId, userEffectiveTags);

            SearchResponse<EsDocument> response = esClient.search(s -> s
                    .index("knowledge_base")
                    .query(q -> q
                            .bool(b -> b
                                    // 匹配内容相关性
                                    .must(m -> m
                                            .match(ma -> ma
                                                    .field("textContent")
                                                    .query(query)
                                            )
                                    )
                                    // 权限过滤
                                    .filter(f -> f
                                            .bool(bf -> bf
                                                    // 显式设置 minimumShouldMatch 防止权限泄漏
                                                    .minimumShouldMatch("1")
                                                    // 条件1: 用户可以访问自己的文档
                                                    .should(s1 -> s1
                                                            .term(t -> t
                                                                    .field("userId")
                                                                    .value(userDbId)
                                                            )
                                                    )
                                                    // 条件2: 用户可以访问公开的文档
                                                    .should(s2 -> s2
                                                            .term(t -> t
                                                                    .field("public")
                                                                    .value(true)
                                                            )
                                                    )
                                                    // 条件3: 用户可以访问其所属组织的文档（包含层级关系）
                                                    .should(s3 -> {
                                                        if (userEffectiveTags.isEmpty()) {
                                                            return s3.matchNone(mn -> mn);
                                                        } else if (userEffectiveTags.size() == 1) {
                                                            // 单个标签使用 term 查询
                                                            return s3.term(t -> t
                                                                    .field("orgTag")
                                                                    .value(userEffectiveTags.get(0))
                                                            );
                                                        } else {
                                                            // 多个标签使用 bool should 组合多个 term 查询
                                                            return s3.bool(innerBool -> {
                                                                userEffectiveTags.forEach(tag ->
                                                                        innerBool.should(sh -> sh.term(t -> t
                                                                                .field("orgTag")
                                                                                .value(tag)
                                                                        ))
                                                                );
                                                                return innerBool;
                                                            });
                                                        }
                                                    })
                                            )
                                    )
                            )
                    )
                    // 评测用：去掉 minScore 限制，确保能返回足够结果进行可比性评测
                    .size(topK),
                    EsDocument.class
            );

            logger.debug("纯文本查询执行完成，命中数量: {}, 最大分数: {}", 
                response.hits().total().value(), response.hits().maxScore());

            List<SearchResult> results = response.hits().hits().stream()
                    .map(hit -> {
                        assert hit.source() != null;
                        EsDocument doc = hit.source();
                        logger.debug("纯文本搜索结果 - 文件: {}, 块: {}, 分数: {}, 内容: {}",
                            doc.getFileMd5(), doc.getChunkId(), hit.score(),
                            safeContentPreview(doc.getTextContent(), 50));
                        return new SearchResult(
                                doc.getFileMd5(),
                                doc.getChunkId(),
                                doc.getTextContent(),
                                hit.score(),
                                doc.getUserId(),
                                doc.getOrgTag(),
                                doc.isPublic()
                        );
                    })
                    .toList();

            logger.debug("返回纯文本搜索结果数量: {}", results.size());
            attachFileNames(results);
            return results;
        } catch (Exception e) {
            logger.error("纯文本搜索失败", e);
            return new ArrayList<>();
        }
    }

    /**
     * 原始搜索方法，不包含权限过滤，保留向后兼容性
     */
    public List<SearchResult> search(String query, int topK) {
        try {
            logger.debug("开始混合检索，查询: {}, topK: {}", query, topK);
            logger.warn("使用了没有权限过滤的搜索方法，建议使用 searchWithPermission 方法");

            // 生成查询向量
            final List<Float> queryVector = embedToVectorList(query);
            
            // 如果向量生成失败，仅使用文本匹配
            if (queryVector == null) {
                logger.warn("向量生成失败，仅使用文本匹配进行搜索");
                return textOnlySearch(query, topK);
            }

            SearchResponse<EsDocument> response = esClient.search(s -> {
                        s.index("knowledge_base");
                        // 使用统一候选池预算
                        int recallK = DEFAULT_RECALL_SIZE;
                        s.knn(kn -> kn
                                .field("vector")
                                .queryVector(queryVector)
                                .k(recallK)
                                .numCandidates(DEFAULT_NUM_CANDIDATES)
                        );

                        // 过滤仅保留包含关键词的文本
                        s.query(q -> q.match(m -> m.field("textContent").query(query)));

                        // rescore BM25
                        s.rescore(r -> r
                                .windowSize(recallK)
                                .query(rq -> rq
                                        .queryWeight(0.2d)
                                        .rescoreQueryWeight(1.0d)
                                        .query(rqq -> rqq.match(m -> m
                                                .field("textContent")
                                                .query(query)
                                                .operator(Operator.Or)
                                        ))
                                )
                        );
                        s.size(topK);
                        return s;
                    }, EsDocument.class);

            return response.hits().hits().stream()
                    .map(hit -> {
                        assert hit.source() != null;
                        return new SearchResult(
                                hit.source().getFileMd5(),
                                hit.source().getChunkId(),
                                hit.source().getTextContent(),
                                hit.score()
                        );
                    })
                    .toList();
        } catch (Exception e) {
            logger.error("搜索失败", e);
            // 发生异常时尝试使用纯文本搜索作为后备方案
            try {
                logger.info("尝试使用纯文本搜索作为后备方案");
                return textOnlySearch(query, topK);
            } catch (Exception fallbackError) {
                logger.error("后备搜索也失败", fallbackError);
                throw new RuntimeException("搜索完全失败", fallbackError);
            }
        }
    }

    /**
     * 仅使用文本匹配的搜索方法
     */
    private List<SearchResult> textOnlySearch(String query, int topK) throws Exception {
        SearchResponse<EsDocument> response = esClient.search(s -> s
                .index("knowledge_base")
                .query(q -> q
                        .match(m -> m
                                .field("textContent")
                                .query(query)
                        )
                )
                .size(topK),
                EsDocument.class
        );

        return response.hits().hits().stream()
                .map(hit -> {
                    assert hit.source() != null;
                    return new SearchResult(
                            hit.source().getFileMd5(),
                            hit.source().getChunkId(),
                            hit.source().getTextContent(),
                            hit.score()
                    );
                })
                .toList();
    }

    /**
     * 生成查询向量，返回 List<Float>，失败时返回 null
     */
    private List<Float> embedToVectorList(String text) {
        try {
            List<float[]> vecs = embeddingClient.embed(List.of(text));
            if (vecs == null || vecs.isEmpty()) {
                logger.warn("生成的向量为空");
                return null;
            }
            float[] raw = vecs.get(0);
            List<Float> list = new ArrayList<>(raw.length);
            for (float v : raw) {
                list.add(v);
            }
            return list;
        } catch (Exception e) {
            logger.error("生成向量失败", e);
            return null;
        }
    }
    
    /**
     * 获取用户的有效组织标签（包含层级关系）
     */
    private List<String> getUserEffectiveOrgTags(String userId) {
        logger.debug("获取用户有效组织标签，用户ID: {}", userId);
        try {
            // 获取用户名
            User user;
            try {
                Long userIdLong = Long.parseLong(userId);
                logger.debug("解析用户ID为Long: {}", userIdLong);
                user = userRepository.findById(userIdLong)
                    .orElseThrow(() -> new CustomException("User not found with ID: " + userId, HttpStatus.NOT_FOUND));
                logger.debug("通过ID找到用户: {}", user.getUsername());
            } catch (NumberFormatException e) {
                // 如果userId不是数字格式，则假设它就是username
                logger.debug("用户ID不是数字格式，作为用户名查找: {}", userId);
                user = userRepository.findByUsername(userId)
                    .orElseThrow(() -> new CustomException("User not found: " + userId, HttpStatus.NOT_FOUND));
                logger.debug("通过用户名找到用户: {}", user.getUsername());
            }
            
            // 通过orgTagCacheService获取用户的有效标签集合
            List<String> effectiveTags = orgTagCacheService.getUserEffectiveOrgTags(user.getUsername());
            logger.debug("用户 {} 的有效组织标签: {}", user.getUsername(), effectiveTags);
            return effectiveTags;
        } catch (Exception e) {
            logger.error("获取用户有效组织标签失败: {}", e.getMessage(), e);
            return Collections.emptyList(); // 返回空列表作为默认值
        }
    }

    /**
     * 获取用户的数据库ID用于权限过滤
     */
    private String getUserDbId(String userId) {
        logger.debug("获取用户数据库ID，用户ID: {}", userId);
        try {
            // 获取用户名
            User user;
            try {
                Long userIdLong = Long.parseLong(userId);
                logger.debug("解析用户ID为Long: {}", userIdLong);
                user = userRepository.findById(userIdLong)
                    .orElseThrow(() -> new CustomException("User not found with ID: " + userId, HttpStatus.NOT_FOUND));
                logger.debug("通过ID找到用户: {}", user.getUsername());
                return userIdLong.toString(); // 如果输入已经是数字ID，直接返回
            } catch (NumberFormatException e) {
                // 如果userId不是数字格式，则假设它就是username
                logger.debug("用户ID不是数字格式，作为用户名查找: {}", userId);
                user = userRepository.findByUsername(userId)
                    .orElseThrow(() -> new CustomException("User not found: " + userId, HttpStatus.NOT_FOUND));
                logger.debug("通过用户名找到用户: {}, ID: {}", user.getUsername(), user.getId());
                return user.getId().toString(); // 返回用户的数据库ID
            }
        } catch (Exception e) {
            logger.error("获取用户数据库ID失败: {}", e.getMessage(), e);
            throw new RuntimeException("获取用户数据库ID失败", e);
        }
    }

    /**
     * 安全地获取文本内容摘要，防止 NPE
     */
    private String safeContentPreview(String content, int maxLength) {
        if (content == null || content.isEmpty()) {
            return "[空内容]";
        }
        return content.substring(0, Math.min(maxLength, content.length()));
    }

    private void attachFileNames(List<SearchResult> results) {
        if (results == null || results.isEmpty()) {
            return;
        }
        try {
            // 收集所有唯一的 fileMd5
            Set<String> md5Set = results.stream()
                    .map(SearchResult::getFileMd5)
                    .collect(Collectors.toSet());
            List<FileUpload> uploads = fileUploadRepository.findByFileMd5In(new java.util.ArrayList<>(md5Set));
            Map<String, String> md5ToName = uploads.stream()
                    .collect(Collectors.toMap(FileUpload::getFileMd5, FileUpload::getFileName));
            // 填充文件名
            results.forEach(r -> r.setFileName(md5ToName.get(r.getFileMd5())));
        } catch (Exception e) {
            logger.error("补充文件名失败", e);
        }
    }
}
