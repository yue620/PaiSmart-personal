package com.yizhaoqi.smartpai.service;

import com.yizhaoqi.smartpai.exception.CustomException;
import com.yizhaoqi.smartpai.model.User;
import com.yizhaoqi.smartpai.repository.UserRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.WebSocketSession;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

@Service
public class ChatExecutionService {

    private static final Logger logger = LoggerFactory.getLogger(ChatExecutionService.class);

    private final AgentExecutor agentExecutor;
    private final WebSocketPublisher webSocketPublisher;
    private final UserRepository userRepository;
    private final ExecutorService executorService = Executors.newCachedThreadPool();
    private final Map<String, AgentRunHandle> runs = new ConcurrentHashMap<>();

    public ChatExecutionService(AgentExecutor agentExecutor,
                              WebSocketPublisher webSocketPublisher,
                              UserRepository userRepository) {
        this.agentExecutor = agentExecutor;
        this.webSocketPublisher = webSocketPublisher;
        this.userRepository = userRepository;
    }

    public AgentRunHandle processMessage(String userId,
                                         String userMessage,
                                         String conversationId,
                                         Long agentId,
                                         String runId,
                                         WebSocketSession session) {
        validateConversationId(conversationId);
        String resolvedRunId = resolveRunId(runId);
        User user = resolveUser(userId);

        AgentRunRequest request = new AgentRunRequest(resolvedRunId, conversationId, user, agentId, userMessage);
        AgentRunHandle handle = new AgentRunHandle(resolvedRunId, conversationId);
        runs.put(resolvedRunId, handle);

        Future<?> future = executorService.submit(() -> {
            try {
                agentExecutor.execute(request, handle, webSocketPublisher.forSession(session));
            } finally {
                runs.remove(resolvedRunId, handle);
                logger.debug("Agent run cleaned up, runId={}", resolvedRunId);
            }
        });
        handle.setFuture(future);
        return handle;
    }

    public boolean stopRun(String runId) {
        if (runId == null || runId.isBlank()) {
            return false;
        }
        AgentRunHandle handle = runs.get(runId);
        if (handle == null) {
            return false;
        }
        handle.cancel();
        return true;
    }

    public boolean hasRun(String runId) {
        return runId != null && runs.containsKey(runId);
    }

    @PreDestroy
    public void shutdown() {
        executorService.shutdownNow();
    }

    private User resolveUser(String userId) {
        try {
            Long id = Long.parseLong(userId);
            return userRepository.findById(id)
                    .orElseThrow(() -> new CustomException("User not found", HttpStatus.NOT_FOUND));
        } catch (NumberFormatException e) {
            return userRepository.findByUsername(userId)
                    .orElseThrow(() -> new CustomException("User not found", HttpStatus.NOT_FOUND));
        }
    }

    private String resolveRunId(String runId) {
        if (runId == null || runId.isBlank()) {
            return "run_" + System.currentTimeMillis();
        }
        if (!runId.matches("^[A-Za-z0-9_-]{3,80}$")) {
            throw new CustomException("Invalid runId", HttpStatus.BAD_REQUEST);
        }
        return runId;
    }

    private void validateConversationId(String conversationId) {
        try {
            UUID.fromString(conversationId);
        } catch (Exception e) {
            throw new CustomException("Invalid conversationId", HttpStatus.BAD_REQUEST);
        }
    }
}
