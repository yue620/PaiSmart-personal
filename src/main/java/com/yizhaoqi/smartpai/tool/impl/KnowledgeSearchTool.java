package com.yizhaoqi.smartpai.tool.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yizhaoqi.smartpai.client.ai.ToolDefinition;
import com.yizhaoqi.smartpai.entity.SearchResult;
import com.yizhaoqi.smartpai.service.HybridSearchService;
import com.yizhaoqi.smartpai.tool.AgentTool;
import com.yizhaoqi.smartpai.tool.ToolExecutionContext;
import com.yizhaoqi.smartpai.tool.ToolExecutionResult;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Component
public class KnowledgeSearchTool implements AgentTool {

    public static final String NAME = "knowledge_search";
    private static final int DEFAULT_TOP_K = 5;
    private static final int MIN_TOP_K = 1;
    private static final int MAX_TOP_K = 10;
    private static final int MAX_OUTPUT_CHARS = 12_000;

    private final HybridSearchService hybridSearchService;
    private final ObjectMapper objectMapper;
    private final ToolDefinition definition;

    public KnowledgeSearchTool(HybridSearchService hybridSearchService, ObjectMapper objectMapper) {
        this.hybridSearchService = hybridSearchService;
        this.objectMapper = objectMapper;
        this.definition = new ToolDefinition(NAME, getDescription(), buildParameters());
    }

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Search the user's permitted knowledge base documents for relevant context.";
    }

    @Override
    public ToolDefinition getDefinition() {
        return definition;
    }

    @Override
    public ToolExecutionResult execute(String argumentsJson, ToolExecutionContext context) {
        Map<String, Object> arguments;
        try {
            arguments = parseArguments(argumentsJson);
        } catch (IllegalArgumentException e) {
            return ToolExecutionResult.error(e.getMessage());
        }
        String query = stringValue(arguments.get("query"));
        if (query == null || query.isBlank()) {
            return ToolExecutionResult.error("knowledge_search requires a non-empty query argument");
        }

        int topK = resolveTopK(arguments.get("topK"), context);
        List<SearchResult> results = hybridSearchService.searchWithPermission(query.trim(), context.getUserId(), topK);
        return ToolExecutionResult.success(formatResults(results));
    }

    private Map<String, Object> parseArguments(String argumentsJson) {
        if (argumentsJson == null || argumentsJson.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(argumentsJson, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid knowledge_search arguments JSON", e);
        }
    }

    private int resolveTopK(Object value, ToolExecutionContext context) {
        Integer requested = integerValue(value);
        if (requested == null) {
            requested = integerValue(context.getToolConfig(NAME).get("topK"));
        }
        int topK = requested == null ? DEFAULT_TOP_K : requested;
        return Math.max(MIN_TOP_K, Math.min(MAX_TOP_K, topK));
    }

    private String formatResults(List<SearchResult> results) {
        if (results == null || results.isEmpty()) {
            return "No relevant knowledge base results found.";
        }

        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < results.size(); i++) {
            SearchResult result = results.get(i);
            builder.append('[').append(i + 1).append("] ");
            builder.append("(File: ").append(displayFile(result)).append(", ");
            builder.append("Chunk: ").append(result.getChunkId() == null ? "unknown" : result.getChunkId()).append(", ");
            builder.append("Score: ").append(formatScore(result.getScore())).append(")\n");
            builder.append(nullSafe(result.getTextContent())).append("\n\n");
            if (builder.length() >= MAX_OUTPUT_CHARS) {
                return builder.substring(0, MAX_OUTPUT_CHARS) + "\n[truncated]";
            }
        }
        return builder.toString().trim();
    }

    private String displayFile(SearchResult result) {
        if (result.getFileName() != null && !result.getFileName().isBlank()) {
            return result.getFileName();
        }
        if (result.getFileMd5() != null && !result.getFileMd5().isBlank()) {
            return result.getFileMd5();
        }
        return "unknown";
    }

    private String formatScore(Double score) {
        if (score == null) {
            return "unknown";
        }
        return String.format(Locale.ROOT, "%.4f", score);
    }

    private String stringValue(Object value) {
        return value == null ? null : value.toString();
    }

    private Integer integerValue(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Integer.parseInt(text);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private String nullSafe(String value) {
        return value == null ? "" : value;
    }

    private Map<String, Object> buildParameters() {
        Map<String, Object> query = new LinkedHashMap<>();
        query.put("type", "string");
        query.put("description", "The user's question or search query.");

        Map<String, Object> topK = new LinkedHashMap<>();
        topK.put("type", "integer");
        topK.put("description", "Maximum number of document chunks to return.");
        topK.put("minimum", MIN_TOP_K);
        topK.put("maximum", MAX_TOP_K);

        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("query", query);
        properties.put("topK", topK);

        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", List.of("query"));
        schema.put("additionalProperties", false);
        return schema;
    }
}
