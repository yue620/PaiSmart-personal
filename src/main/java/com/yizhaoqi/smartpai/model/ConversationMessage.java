package com.yizhaoqi.smartpai.model;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "conversation_messages", indexes = {
        @Index(name = "idx_conversation_messages_conversation", columnList = "conversation_id"),
        @Index(name = "idx_conversation_messages_user_agent", columnList = "user_id,agent_id"),
        @Index(name = "idx_conversation_messages_run", columnList = "run_id")
})
public class ConversationMessage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "conversation_id", nullable = false, length = 36)
    private String conversationId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "agent_id", nullable = false)
    private Long agentId;

    @Column(name = "run_id", length = 50)
    private String runId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role role;

    @Column(columnDefinition = "MEDIUMTEXT")
    private String content;

    @Column(name = "sequence_no", nullable = false)
    private Integer sequenceNo;

    @Column(name = "tool_calls", columnDefinition = "JSON")
    private String toolCalls;

    @Column(name = "tool_call_id", length = 100)
    private String toolCallId;

    @Column(name = "tool_name", length = 100)
    private String toolName;

    @Column(name = "tool_arguments", columnDefinition = "JSON")
    private String toolArguments;

    @Column(columnDefinition = "JSON")
    private String metadata;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private Status status = Status.COMPLETED;

    @CreationTimestamp
    @Column(name = "created_at")
    private LocalDateTime createdAt;

    public enum Role {
        USER, ASSISTANT, TOOL
    }

    public enum Status {
        STREAMING, COMPLETED, FAILED, STOPPED
    }
}
