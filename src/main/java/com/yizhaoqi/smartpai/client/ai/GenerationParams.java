package com.yizhaoqi.smartpai.client.ai;

/**
 * Model generation parameters.
 */
public record GenerationParams(
        Double temperature,
        Double topP,
        Integer maxTokens
) {
}
