package com.yizhaoqi.smartpai.service;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch.core.BulkRequest;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yizhaoqi.smartpai.client.EmbeddingClient;
import com.yizhaoqi.smartpai.entity.EsDocument;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * 导入企业文档测试数据到 ES
 * 用于向量检索 vs BM25 对比评测
 */
@SpringBootTest
public class EnterpriseDocsImportTest {

    @Autowired
    private ElasticsearchClient esClient;

    @Autowired
    private EmbeddingClient embeddingClient;

    @Autowired
    private ObjectMapper objectMapper;

    // 测试数据文件路径
    private static final String DOCS_PATH = "E:/java/PaiSmart/enterprise_docs_test.json";

    // 使用固定的 fileMd5 作为这批测试数据的标识
    private static final String TEST_FILE_MD5 = "enterprise_test_001";

    // 测试用户ID（需要是系统中存在的用户）
    private static final String TEST_USER_ID = "1";

    /**
     * 导入企业文档到 ES
     */
    @Test
    void importEnterpriseDocs() throws Exception {
        System.out.println("╔════════════════════════════════════════════════════════════════╗");
        System.out.println("║        导入企业文档测试数据到 Elasticsearch                     ║");
        System.out.println("╚════════════════════════════════════════════════════════════════╝");

        // 1. 读取测试数据文件
        File file = new File(DOCS_PATH);
        if (!file.exists()) {
            System.out.println("错误: 测试数据文件不存在: " + DOCS_PATH);
            return;
        }

        JsonNode root = objectMapper.readTree(file);
        JsonNode corpus = root.get("corpus");

        if (corpus == null || !corpus.isArray()) {
            System.out.println("错误: corpus 字段不存在或格式错误");
            return;
        }

        System.out.println("读取到 " + corpus.size() + " 个文档块");

        // 2. 提取所有文本内容
        List<String> texts = new ArrayList<>();
        List<JsonNode> docs = new ArrayList<>();
        for (JsonNode doc : corpus) {
            texts.add(doc.get("content").asText());
            docs.add(doc);
        }

        // 3. 批量生成向量（embed 方法内部已支持批量处理）
        System.out.println("\n正在生成向量...");
        long startTime = System.currentTimeMillis();
        List<float[]> vectors = embeddingClient.embed(texts);
        long embedTime = System.currentTimeMillis() - startTime;
        System.out.println("向量生成完成，耗时: " + embedTime + " ms");

        if (vectors == null || vectors.size() != texts.size()) {
            System.out.println("错误: 向量生成失败或数量不匹配");
            return;
        }

        // 4. 构建 ES 文档并批量写入
        System.out.println("\n正在写入 Elasticsearch...");
        BulkRequest.Builder bulkBuilder = new BulkRequest.Builder();

        for (int i = 0; i < docs.size(); i++) {
            JsonNode doc = docs.get(i);
            String docId = doc.get("id").asText();
            String content = doc.get("content").asText();
            float[] vector = vectors.get(i);

            // 从 chunk_001 提取 chunkId 为 1
            int chunkId = Integer.parseInt(docId.replace("chunk_", ""));

            // ES 文档 ID 格式：{fileMd5}_{chunkId}
            String esDocId = TEST_FILE_MD5 + "_" + chunkId;

            EsDocument esDoc = new EsDocument(
                    esDocId,
                    TEST_FILE_MD5,
                    chunkId,
                    content,
                    vector,
                    "doubao-embedding-large",
                    TEST_USER_ID,
                    "DEFAULT",
                    true  // 公开文档
            );

            bulkBuilder.operations(op -> op
                    .index(idx -> idx
                            .index("knowledge_base")
                            .id(esDocId)
                            .document(esDoc)
                    )
            );
        }

        BulkResponse response = esClient.bulk(bulkBuilder.build());

        // 5. 检查结果
        int successCount = 0;
        int errorCount = 0;
        for (BulkResponseItem item : response.items()) {
            if (item.error() != null) {
                System.out.println("写入失败: " + item.id() + " - " + item.error().reason());
                errorCount++;
            } else {
                successCount++;
            }
        }

        System.out.println("\n╔════════════════════════════════════════════════════════════════╗");
        System.out.println("║                        导入完成                                 ║");
        System.out.println("╠════════════════════════════════════════════════════════════════╣");
        System.out.printf("║  成功: %-5d  失败: %-5d  总计: %-5d                         ║%n",
                successCount, errorCount, docs.size());
        System.out.println("║  fileMd5: " + TEST_FILE_MD5 + "                              ║");
        System.out.println("╚════════════════════════════════════════════════════════════════╝");

        // 6. 输出测试集的 relevant_chunk_ids 格式
        System.out.println("\n测试集 chunk ID 格式示例:");
        System.out.println("  chunk_001 -> " + TEST_FILE_MD5 + "_1");
        System.out.println("  chunk_050 -> " + TEST_FILE_MD5 + "_50");
    }

    /**
     * 删除测试数据（清理用）
     */
    @Test
    void cleanupEnterpriseDocs() throws Exception {
        System.out.println("正在删除测试数据...");

        // 删除所有 fileMd5 为 TEST_FILE_MD5 的文档
        esClient.deleteByQuery(d -> d
                .index("knowledge_base")
                .query(q -> q.term(t -> t.field("fileMd5").value(TEST_FILE_MD5)))
        );

        System.out.println("删除完成: fileMd5 = " + TEST_FILE_MD5);
    }
}
