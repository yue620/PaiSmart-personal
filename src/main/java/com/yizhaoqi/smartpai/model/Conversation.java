package com.yizhaoqi.smartpai.model;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "conversations", indexes = {
        @Index(name = "idx_user_id", columnList = "user_id"),
        @Index(name = "idx_timestamp", columnList = "timestamp"),
        //新增索引
        @Index(name = "idx_conversation_id",columnList = "conversation_id"),
        @Index(name = "idx_user_conversation",columnList = "user_id,conversation_id"),
        @Index(name = "idx_agent_id", columnList = "agent_id"),
})
public class Conversation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id; // 对话记录唯一标识

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user; // 关联用户

    @Column(name = "conversation_id",nullable = false, length = 36)
    private String conversationId;

    @Column(name = "agent_id")
    private Long agentId;

    @Column(name = "title",nullable = true, length = 255)
    private String title;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String question; // 用户提问内容

    @Column(nullable = false, columnDefinition = "TEXT")
    private String answer; // 系统回答内容

    @CreationTimestamp
    private LocalDateTime timestamp; // 对话时间戳
}
