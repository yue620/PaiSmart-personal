package com.yizhaoqi.smartpai.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import io.github.resilience4j.reactor.retry.RetryOperator;
import io.github.resilience4j.retry.RetryRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// 嵌入向量生成客户端
@Component
public class EmbeddingClient {

    @Value("${embedding.api.model}")
    private String modelId;
    
    @Value("${embedding.api.batch-size:100}")
    private int batchSize;

    @Value("${embedding.api.dimension:2048}")
    private int dimension;
    
    private static final Logger logger = LoggerFactory.getLogger(EmbeddingClient.class);
    private final WebClient webClient;
    private final ObjectMapper objectMapper;

    // Resilience4j 组件
    private final CircuitBreakerRegistry circuitBreakerRegistry;
    private final RetryRegistry retryRegistry;

    public EmbeddingClient(WebClient embeddingWebClient,
                           ObjectMapper objectMapper,
                           CircuitBreakerRegistry circuitBreakerRegistry,
                           RetryRegistry retryRegistry) {
        this.webClient = embeddingWebClient;
        this.objectMapper = objectMapper;
        this.circuitBreakerRegistry = circuitBreakerRegistry;
        this.retryRegistry = retryRegistry;
    }


    /**
     * 调用 Embedding API 生成向量（带场景隔离）
     * @param texts 输入文本列表
     * @param scene 场景类型: "file" = 文件向量化, "query" = 用户检索
     * @return 对应的向量列表
     */
    public List<float[]> embed(List<String> texts, String scene) {
        //根据场景选择熔断器和重试策略
        String circuitBreakerName = "file".equals(scene) ? "file-vectorization" : "user-query";
        String retryName = "file".equals(scene) ? "file-embedding" : "query-embedding";

        //
        CircuitBreaker circuitBreaker = circuitBreakerRegistry.circuitBreaker(circuitBreakerName);
        io.github.resilience4j.retry.Retry retry = retryRegistry.retry(retryName);

        logger.info("开始生成向量，文本数量: {}, 场景: {}, 熔断器: {}",
                texts.size(), scene, circuitBreakerName);
        try {
            List<float[]> all = new ArrayList<>(texts.size());
            for (int start = 0; start < texts.size(); start += batchSize) {
                int end = Math.min(start + batchSize, texts.size());
                //右边开区间
                List<String> sub = texts.subList(start, end);
                logger.debug("调用向量 API, 批次: {}-{} (size={})", start, end - 1, sub.size());

                try {
                    String response = callApiWithResilience(sub,circuitBreaker,retry);
                    all.addAll(parseVectors(response));
                    Thread.sleep(100);  // 速率限制：RPM 1800 = 30次/秒
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new RuntimeException("向量生成被中断", ie);
                } catch (Exception batchError) {
                    // 文件场景：单批失败只记录警告，继续处理其他批次
                    if ("file".equals(scene)) {
                        logger.warn("批次 {}-{} 向量化失败，跳过: {}", start, end - 1, batchError.getMessage());
                        // 可以选择添加空向量占位，或者记录失败的索引
                        continue;
                    }
                    // 查询场景：直接抛出异常
                    throw batchError;
                }
            }
            logger.info("成功生成向量，总数量: {}", all.size());
            return all;
        } catch (Exception e) {
            logger.error("调用向量化 API 失败: {}", e.getMessage(), e);
            throw new RuntimeException("向量生成失败", e);
        }
    }
    /**
     * 调用通义千问 API 生成向量
     * @param texts 输入文本列表
     * @return 对应的向量列表
     */
    public List<float[]> embed(List<String> texts) {
        return embed(texts, "file");
    }

    /**
     * 带熔断器和重试的 API 调用
     */
    private String callApiWithResilience(List<String>batch,
                                         CircuitBreaker circuitBreaker,
                                         io.github.resilience4j.retry.Retry retry){
        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("model", modelId);
        requestBody.put("input", batch);
        requestBody.put("dimension", dimension);  // 直接在根级别设置dimension
        requestBody.put("encoding_format", "float");  // 添加编码格式

        return webClient.post()
                .uri("/embeddings")
                .bodyValue(requestBody)
                .retrieve()
                .bodyToMono(String.class)
                .transformDeferred(CircuitBreakerOperator.of(circuitBreaker))
                .transformDeferred(RetryOperator.of(retry))
                .block(Duration.ofSeconds(30));

    }

/*    private String callApiOnce(List<String> batch) {
        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("model", modelId);
        requestBody.put("input", batch);
        requestBody.put("dimension", dimension);  // 直接在根级别设置dimension
        requestBody.put("encoding_format", "float");  // 添加编码格式

        return webClient.post()
                .uri("/embeddings")
                .bodyValue(requestBody)
                .retrieve()
                .bodyToMono(String.class)
                .retryWhen(Retry.fixedDelay(3, Duration.ofSeconds(1))
                        .filter(e -> e instanceof WebClientResponseException))
                .block(Duration.ofSeconds(30));
    }*/

    private List<float[]> parseVectors(String response) throws Exception {
        JsonNode jsonNode = objectMapper.readTree(response);
        JsonNode data = jsonNode.get("data");  // 兼容模式下使用data字段
        if (data == null || !data.isArray()) {
            throw new RuntimeException("API 响应格式错误: data 字段不存在或不是数组");
        }
        
        List<float[]> vectors = new ArrayList<>();
        for (JsonNode item : data) {
            JsonNode embedding = item.get("embedding");
            if (embedding != null && embedding.isArray()) {
                float[] vector = new float[embedding.size()];
                for (int i = 0; i < embedding.size(); i++) {
                    vector[i] = (float) embedding.get(i).asDouble();
                }
                vectors.add(vector);
            }
        }
        return vectors;
    }
}
