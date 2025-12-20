package com.yizhaoqi.smartpai.entity.evaluation;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.List;

/**
 * 评测测试集数据结构
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class EvaluationTestset {

    private Metadata metadata;

    @JsonProperty("testset")
    private List<Question> testset;

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Metadata {
        @JsonProperty("total_questions")
        private Integer totalQuestions;

        @JsonProperty("created_at")
        private String createdAt;

        private String description;
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Question {
        private String id;

        private String question;

        @JsonProperty("relevant_chunk_ids")
        private List<String> relevantChunkIds;

        private EvaluationDifficulty difficulty;

        @JsonProperty("source_file")
        private String sourceFile;

        private String topic;
    }
}
