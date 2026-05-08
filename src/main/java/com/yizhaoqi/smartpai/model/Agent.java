package com.yizhaoqi.smartpai.model;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "agents", indexes = {
        @Index(name = "idx_agent_user_id", columnList = "user_id"),
        @Index(name = "idx_agent_scope", columnList = "scope"),
        @Index(name = "idx_agent_provider_id", columnList = "provider_id")
})
public class Agent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id")
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Scope scope = Scope.USER;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(length = 100)
    private String icon = "robot";

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(name = "provider_id")
    private Long providerId;

    @Column(name = "model_name", length = 100)
    private String modelName;

    @Column(name = "system_prompt", columnDefinition = "TEXT")
    private String systemPrompt;

    private Double temperature = 0.7;

    @Column(name = "top_p")
    private Double topP = 0.9;

    @Column(name = "max_tokens")
    private Integer maxTokens = 4096;

    @Column(name = "enabled_tools", columnDefinition = "JSON")
    private String enabledTools;

    @Column(name = "tool_config", columnDefinition = "JSON")
    private String toolConfig;

    @Column(name = "is_default", nullable = false)
    private Boolean isDefault = false;

    @Column(name = "sort_order")
    private Integer sortOrder = 0;

    @Column(nullable = false)
    private Boolean enabled = true;

    @CreationTimestamp
    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public enum Scope {
        SYSTEM, USER
    }
}
