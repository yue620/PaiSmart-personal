package com.yizhaoqi.smartpai.service;

import com.yizhaoqi.smartpai.model.FileUpload;
import com.yizhaoqi.smartpai.repository.FileUploadRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 向量化补偿服务
 * 定时扫描失败或未完成的向量化任务，自动重新处理
 */
@Service
@ConditionalOnProperty(name = "vectorization.compensation.enabled",havingValue = "true",
matchIfMissing = true)
public class VectorizationCompensationService {
    private static final Logger logger = LoggerFactory.getLogger(VectorizationCompensationService.class);

    @Autowired
    private FileUploadRepository fileUploadRepository;

    @Autowired
    private VectorizationService vectorizationService;

    @Value("${vectorization.compensation.batch-size:10}")
    private int batchSize;

    @Value("${vectorization.compensation.max-retry-count:5}")
    private int maxRetryCount;

    @Scheduled(cron = "${vectorization.compensation.cron:0 0 * * * *}")
    public void compensateFailedVectorization() {
        logger.info("========== 开始向量化补偿任务 ==========");
        try {
            List<FileUpload> failedFiles = findFilesNeedingCompensation();

            if (failedFiles.isEmpty()) {
                logger.info("没有需要补偿的文件");
                return;
            }
            logger.info("找到 {} 个待补偿文件，开始处理", failedFiles.size());

            int successCount = 0;
            int failCount = 0;
            int skipCount = 0;

            for (FileUpload fileUpload : failedFiles) {
                try {
                    //检查是否超过最大重试次数
                    if (fileUpload.getRetryCount()>=maxRetryCount) {
                        logger.warn("文件超过最大重试次数，跳过: fileMd5={}, retryCount={}",
                                fileUpload.getFileMd5(), fileUpload.getRetryCount());
                        markAsMaxRetriesExceeded(fileUpload);
                        skipCount++;
                        continue;
                    }
                    //尝试补偿
                    // 尝试补偿
                    logger.info("补偿文件: fileMd5={}, userId={}, 当前重试次数={}",
                            fileUpload.getFileMd5(), fileUpload.getUserId(), fileUpload.getRetryCount());

                    vectorizationService.vectorize(fileUpload.getFileMd5(),
                            fileUpload.getUserId(), fileUpload.getOrgTag(), fileUpload.isPublic());

                    //成功后检查状态
                    FileUpload updated = fileUploadRepository.findById(fileUpload.getId()).orElse(null);
                    if (updated != null && updated.getVectorizationStatus() == 2) {
                        successCount++;
                        logger.info("补偿成功: fileMd5={}", fileUpload.getFileMd5());
                    } else {
                        // 仍然失败，更新重试信息
                        updateRetryInfo(fileUpload);
                        failCount++;
                    }
                }catch (Exception e) {
                    logger.error("补偿失败: fileMd5={}, 错误: {}", fileUpload.getFileMd5(), e.getMessage());
                    updateRetryInfo(fileUpload);
                    failCount++;
                }
            }
            logger.info("========== 补偿任务完成 ==========");
            logger.info("成功: {}, 失败: {}, 跳过: {}", successCount, failCount, skipCount);
        }catch (Exception e) {
            logger.error("补偿任务执行失败", e);
        }

    }

    /**
     * 查询需要补偿的文件
     * 条件：
     * 1. vectorizationStatus = 1 (纯文本模式，待向量化)
     * 2. nextRetryAt 为 null 或 <= 当前时间
     * 3. retryCount < maxRetryCount
     */
    private List<FileUpload> findFilesNeedingCompensation() {
        Pageable pageable = PageRequest.of(0, batchSize);
        // 使用自定义查询方法
        return fileUploadRepository.findFilesNeedingCompensation(maxRetryCount, pageable);
    }

    /**
     * 更新重试信息
     */
    private void updateRetryInfo(FileUpload fileUpload) {
        int newRetryCount = fileUpload.getRetryCount() + 1;
        fileUpload.setRetryCount(newRetryCount);
        fileUpload.setLastVectorizationAttempt(LocalDateTime.now());

        fileUploadRepository.save(fileUpload);

        logger.info("更新重试信息: fileMd5={}, retryCount={}",
                fileUpload.getFileMd5(), newRetryCount);
    }

    /**
     * 标记为超过最大重试次数
     */
    private void markAsMaxRetriesExceeded(FileUpload fileUpload) {
        fileUpload.setVectorizationStatus(3);  // 3 = 处理失败
        String errorMsg = String.format("超过最大重试次数 (%d次)", maxRetryCount);

        if (fileUpload.getVectorizationError() == null || fileUpload.getVectorizationError().isEmpty()) {
            fileUpload.setVectorizationError(errorMsg);
        } else {
            fileUpload.setVectorizationError(fileUpload.getVectorizationError() + "; " + errorMsg);
        }

        fileUploadRepository.save(fileUpload);
        logger.warn("标记为永久失败: fileMd5={}, error={}",
                fileUpload.getFileMd5(), fileUpload.getVectorizationError());
    }

}
