package com.yizhaoqi.smartpai.service;

import com.yizhaoqi.smartpai.model.FileUpload;
import com.yizhaoqi.smartpai.repository.FileUploadRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

/**
 * 重新向量化测试
 * 用于在更换 Embedding 模型后，重新生成所有文档的向量
 */
@SpringBootTest
@ActiveProfiles("dev")
public class ReVectorizationTest {

    @Autowired
    private FileUploadRepository fileUploadRepository;

    @Autowired
    private VectorizationService vectorizationService;

    /**
     * 重新向量化所有已处理的文档
     * 适用场景：更换 Embedding 模型后，需要用新模型重新生成所有向量
     */
    @Test
    void reVectorizeAllDocuments() {
        System.out.println("╔════════════════════════════════════════════════════════════════╗");
        System.out.println("║              重新向量化所有文档                                  ║");
        System.out.println("╚════════════════════════════════════════════════════════════════╝");

        // 查询所有已向量化的文件（status = 2）和纯文本模式的文件（status = 1）
        List<FileUpload> files = fileUploadRepository.findAll().stream()
                .filter(f -> f.getVectorizationStatus() == 1 || f.getVectorizationStatus() == 2)
                .toList();

        System.out.println("找到 " + files.size() + " 个需要重新向量化的文件");

        int successCount = 0;
        int failCount = 0;

        for (int i = 0; i < files.size(); i++) {
            FileUpload file = files.get(i);
            System.out.printf("\n[%d/%d] 处理文件: %s (fileMd5: %s)%n",
                    i + 1, files.size(), file.getFileName(), file.getFileMd5());

            try {
                // 调用向量化服务重新生成向量
                vectorizationService.vectorize(
                        file.getFileMd5(),
                        file.getUserId(),
                        file.getOrgTag(),
                        file.isPublic()
                );

                // 检查结果
                FileUpload updated = fileUploadRepository.findById(file.getId()).orElse(null);
                if (updated != null && updated.getVectorizationStatus() == 2) {
                    System.out.println("  ✓ 成功");
                    successCount++;
                } else {
                    System.out.println("  ✗ 失败（状态未更新为完全向量化）");
                    failCount++;
                }
            } catch (Exception e) {
                System.out.println("  ✗ 异常: " + e.getMessage());
                failCount++;
            }
        }

        System.out.println("\n╔════════════════════════════════════════════════════════════════╗");
        System.out.println("║                      重新向量化完成                              ║");
        System.out.println("╠════════════════════════════════════════════════════════════════╣");
        System.out.printf("║  成功: %-5d  失败: %-5d  总计: %-5d                         ║%n",
                successCount, failCount, files.size());
        System.out.println("╚════════════════════════════════════════════════════════════════╝");
    }

    /**
     * 仅重新向量化指定用户的文档
     */
    @Test
    void reVectorizeByUserId() {
        String targetUserId = "1";  // 修改为目标用户ID

        System.out.println("重新向量化用户 " + targetUserId + " 的所有文档...");

        List<FileUpload> files = fileUploadRepository.findByUserId(targetUserId).stream()
                .filter(f -> f.getVectorizationStatus() == 1 || f.getVectorizationStatus() == 2)
                .toList();

        System.out.println("找到 " + files.size() + " 个文件");

        int successCount = 0;
        int failCount = 0;

        for (FileUpload file : files) {
            System.out.println("处理: " + file.getFileName());
            try {
                vectorizationService.vectorize(
                        file.getFileMd5(),
                        file.getUserId(),
                        file.getOrgTag(),
                        file.isPublic()
                );

                FileUpload updated = fileUploadRepository.findById(file.getId()).orElse(null);
                if (updated != null && updated.getVectorizationStatus() == 2) {
                    successCount++;
                } else {
                    failCount++;
                }
            } catch (Exception e) {
                System.out.println("  失败: " + e.getMessage());
                failCount++;
            }
        }

        System.out.printf("完成: 成功 %d, 失败 %d%n", successCount, failCount);
    }

    /**
     * 重新向量化单个文件（用于测试）
     */
    @Test
    void reVectorizeSingleFile() {
        String fileMd5 = "870d8bce1a2f5629376f8a187e5d82d1";  // 修改为目标文件MD5

        System.out.println("重新向量化文件: " + fileMd5);

        FileUpload file = fileUploadRepository.findByFileMd5(fileMd5).orElse(null);
        if (file == null) {
            System.out.println("文件不存在");
            return;
        }

        System.out.println("文件名: " + file.getFileName());
        System.out.println("当前状态: " + file.getVectorizationStatus());

        try {
            vectorizationService.vectorize(
                    file.getFileMd5(),
                    file.getUserId(),
                    file.getOrgTag(),
                    file.isPublic()
            );

            FileUpload updated = fileUploadRepository.findByFileMd5(fileMd5).orElse(null);
            if (updated != null) {
                System.out.println("更新后状态: " + updated.getVectorizationStatus());
                if (updated.getVectorizationStatus() == 2) {
                    System.out.println("✓ 向量化成功");
                } else {
                    System.out.println("✗ 向量化未完成");
                }
            }
        } catch (Exception e) {
            System.out.println("✗ 异常: " + e.getMessage());
            e.printStackTrace();
        }
    }
}
