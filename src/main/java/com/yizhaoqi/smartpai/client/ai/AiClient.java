package com.yizhaoqi.smartpai.client.ai;

import reactor.core.publisher.Flux;

/**
 * Unified streaming AI client interface.
 */
public interface AiClient {

    Flux<AiStreamEvent> streamChat(AiChatRequest request);
}
