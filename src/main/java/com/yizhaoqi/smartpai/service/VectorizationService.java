package com.yizhaoqi.smartpai.service;

import com.yizhaoqi.smartpai.client.EmbeddingClient;
import com.yizhaoqi.smartpai.model.DocumentVector;
import com.yizhaoqi.smartpai.entity.EsDocument;
import com.yizhaoqi.smartpai.entity.TextChunk;
import com.yizhaoqi.smartpai.repository.DocumentVectorRepository;
import com.yizhaoqi.smartpai.repository.FileUploadRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

// 向量化服务类
@Service
public class VectorizationService {

    private static final Logger logger = LoggerFactory.getLogger(VectorizationService.class);

    @Autowired
    private EmbeddingClient embeddingClient;

    @Autowired
    private ElasticsearchService elasticsearchService;

    @Autowired
    private DocumentVectorRepository documentVectorRepository;

    @Autowired
    private FileUploadRepository fileUploadRepository;

    /**
     * 执行向量化操作
     * @param fileMd5 文件指纹
     * @param userId 上传用户ID
     * @param orgTag 组织标签
     * @param isPublic 是否公开
     */
    public void vectorize(String fileMd5, String userId, String orgTag, boolean isPublic) {
        try {
            logger.info("开始向量化文件，fileMd5: {}, userId: {}, orgTag: {}, isPublic: {}", 
                       fileMd5, userId, orgTag, isPublic);
            // 获取文件分块内容
            List<TextChunk> chunks = fetchTextChunks(fileMd5);
            if (chunks == null || chunks.isEmpty()) {
                logger.warn("未找到分块内容，fileMd5: {}", fileMd5);
                return;
            }
            logger.info("获取到分块数量: {}", chunks.size());

            // ========== 阶段1: 先保存纯文本到 ES ==========
            logger.info("【阶段1】先保存纯文本到 ES，确保基本可搜索性: fileMd5={}", fileMd5);
            saveTextOnlyToES(chunks, fileMd5, userId, orgTag, isPublic);

            //标记为纯文本模式
            markAsTextOnly(fileMd5, userId, chunks.size());

            // ========== 阶段2: 尝试向量化 ==========
            logger.info("【阶段2】尝试向量化: fileMd5={}", fileMd5);

            try {
                // 提取文本内容
                List<String> texts = chunks.stream()
                        .map(TextChunk::getContent)
                        .toList();

                // 调用外部模型生成向量
                List<float[]> vectors = embeddingClient.embed(texts,"file");

                if (vectors.size()!= chunks.size()){
                    String errorMsg = String.format("向量数量不匹配（部分批次失败），chunks: %d, vectors: %d",
                            chunks.size(), vectors.size());
                    logger.warn("向量数量不匹配，chunks: {}, vectors: {}", chunks.size(), vectors.size());
                    markAsFailed(fileMd5, userId, errorMsg);
                    return;  // 直接返回，不走异常流程
                }else {
                    // 全部成功，更新 ES 的 vector 字段
                    updateVectorsToES(fileMd5, chunks, vectors);
                    markAsFullyVectorized(fileMd5, userId, chunks.size());
                    logger.info("【阶段2成功】向量化完成，fileMd5: {}", fileMd5);
                }
            }
            catch (Exception vectorError) {
                // 🔥 向量化失败，但纯文本已保存，不抛出异常
                logger.warn("【阶段2失败】向量化失败，但纯文本已保存: fileMd5={}, 错误: {}",
                        fileMd5, vectorError.getMessage());

                // 标记为"纯文本模式"，等待后台补偿
                markAsFailed(fileMd5, userId, vectorError.getMessage());

                // 🔥 关键：不抛出异常，Kafka 消费正常 ack
            }
        } catch (Exception e) {
            logger.error("向量化失败，fileMd5: {}", fileMd5, e);
            throw new RuntimeException("向量化失败", e);
        }
    }


    /**
     * 阶段1: 先保存纯文本到 ES（不包含向量）
     */
    private void saveTextOnlyToES(List<TextChunk> chunks, String fileMd5,
                                  String userId, String orgTag, boolean isPublic) {
        List<EsDocument> esDocuments = new ArrayList<>();

        for (TextChunk chunk : chunks) {
            // 使用 fileMd5 + "_" + chunkId 作为文档ID，保证幂等性
            String docId = fileMd5 + "_" + chunk.getChunkId();

            EsDocument doc = new EsDocument();
            doc.setId(docId);
            doc.setFileMd5(fileMd5);
            doc.setChunkId(chunk.getChunkId());
            doc.setTextContent(chunk.getContent());
            doc.setVector(null);  // 🔥 向量暂时为 null
            doc.setModelVersion("text-only");  // 🔥 标记为纯文本模式
            doc.setUserId(userId);
            doc.setOrgTag(orgTag);
            doc.setPublic(isPublic);

            esDocuments.add(doc);
        }

        elasticsearchService.bulkIndex(esDocuments);
        logger.info("纯文本已保存到 ES: fileMd5={}, 数量={}", fileMd5, esDocuments.size());
    }

    /**
     * 阶段2: 更新 ES 文档，补充向量字段
     * ???
     */
    private void updateVectorsToES(String fileMd5, List<TextChunk> chunks, List<float[]> vectors) {
        List<EsDocument> docsToUpdate = new ArrayList<>();
        //向量更新
        int count = Math.min(chunks.size(), vectors.size());

        for (int i = 0; i < count; i++) {
            String docId = fileMd5 + "_" + chunks.get(i).getChunkId();

            EsDocument doc=new EsDocument();
            doc.setId(docId);
            doc.setVector(vectors.get(i));
            doc.setModelVersion("doubao-embedding");  // 更新模型版本

            docsToUpdate.add(doc);
        }
        int successCount = elasticsearchService.bulkUpdate(docsToUpdate);
        logger.info("向量已更新到 ES: fileMd5={}, 成功={}, 失败={}",
                fileMd5, successCount, docsToUpdate.size() - successCount);
    }

// ==================== 状态标记方法 ====================

    /**
     * 标记为"纯文本模式"（待向量化）
     */
    private void markAsTextOnly(String fileMd5, String userId, int totalCount) {
        fileUploadRepository.findByFileMd5AndUserId(fileMd5, userId).ifPresent(fileUpload -> {
            fileUpload.setVectorizationStatus(1);  // 1 = 纯文本模式（待向量化）
            fileUpload.setVectorizedCount(0);      // 向量数量 = 0
            fileUpload.setTotalChunkCount(totalCount);
            fileUpload.setLastVectorizationAttempt(LocalDateTime.now());
            fileUploadRepository.save(fileUpload);
            logger.debug("标记为纯文本模式: fileMd5={}, status=1", fileMd5);
        });
    }

    /**
     * 标记为"完全向量化"
     */
    private void markAsFullyVectorized(String fileMd5, String userId, int totalCount) {
        fileUploadRepository.findByFileMd5AndUserId(fileMd5, userId).ifPresent(fileUpload -> {
            fileUpload.setVectorizationStatus(2);  // 2 = 完全向量化
            fileUpload.setVectorizedCount(totalCount);
            fileUpload.setTotalChunkCount(totalCount);
            fileUpload.setVectorizationError(null);  // 清除错误信息
            fileUploadRepository.save(fileUpload);
            logger.info("标记为完全向量化: fileMd5={}, status=2, count={}", fileMd5, totalCount);
        });
    }

    /**
     * TODO
     * 标记为"部分向量化"
     */
    private void markAsPartiallyVectorized(String fileMd5, String userId, int vectorizedCount, int totalCount) {
        fileUploadRepository.findByFileMd5AndUserId(fileMd5, userId).ifPresent(fileUpload -> {
            fileUpload.setVectorizationStatus(1);  // 仍然是纯文本模式，等待补偿
            fileUpload.setVectorizedCount(vectorizedCount);
            fileUpload.setTotalChunkCount(totalCount);
            fileUpload.setLastVectorizationAttempt(LocalDateTime.now());
            fileUploadRepository.save(fileUpload);
            logger.warn("标记为部分向量化: fileMd5={}, vectorized={}/{}",
                    fileMd5, vectorizedCount, totalCount);
        });
    }

    /**
     * 标记为"处理失败"
     */
    private void markAsFailed(String fileMd5, String userId, String errorMessage) {
        fileUploadRepository.findByFileMd5AndUserId(fileMd5, userId).ifPresent(fileUpload -> {
            fileUpload.setVectorizationStatus(1);  // 保持为纯文本模式，等待补偿
            fileUpload.setVectorizedCount(0);
            fileUpload.setLastVectorizationAttempt(LocalDateTime.now());

            // 截断错误信息到1024字符
            String truncatedError = errorMessage != null && errorMessage.length() > 1024
                    ? errorMessage.substring(0, 1024)
                    : errorMessage;
            fileUpload.setVectorizationError(truncatedError);

            fileUploadRepository.save(fileUpload);
            logger.warn("标记为失败（等待补偿）: fileMd5={}, error={}", fileMd5, truncatedError);
        });
    }


    /**
     * 获取文件分块内容
     * @param fileMd5 文件指纹
     * @return 分块内容列表
     */
    // 从数据库获取分块内容
    private List<TextChunk> fetchTextChunks(String fileMd5) {
        // 调用 Repository 查询数据
        List<DocumentVector> vectors = documentVectorRepository.findByFileMd5(fileMd5);

        // 转换为 TextChunk 列表
        return vectors.stream()
                .map(vector -> new TextChunk(
                        vector.getChunkId(),
                        vector.getTextContent()
                ))
                .toList();
    }
}