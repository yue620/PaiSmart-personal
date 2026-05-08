package com.yizhaoqi.smartpai.repository;

import com.yizhaoqi.smartpai.model.ChatSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ChatSessionRepository extends JpaRepository<ChatSession, Long> {

    Optional<ChatSession> findByConversationId(String conversationId);

    List<ChatSession> findByUserIdOrderByUpdatedAtDesc(Long userId);

    List<ChatSession> findByUserIdAndAgentIdOrderByUpdatedAtDesc(Long userId, Long agentId);

    boolean existsByConversationId(String conversationId);

    void deleteByConversationId(String conversationId);

    void deleteByAgentId(Long agentId);
}
