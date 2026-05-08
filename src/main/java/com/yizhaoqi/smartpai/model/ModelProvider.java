package com.yizhaoqi.smartpai.model;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "model_providers", indexes = {
        @Index(name = "idx_model_provider_user_id", columnList = "user_id"),
        @Index(name = "idx_model_provider_scope", columnList = "scope")
})
public class ModelProvider {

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

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Protocol protocol = Protocol.OPENAI;

    @Column(name = "base_url", nullable = false, length = 500)
    private String baseUrl;

    @Column(name = "api_key_encrypted", nullable = false, length = 1000)
    private String apiKeyEncrypted;

    @Column(name = "api_key_iv", nullable = false, length = 100)
    private String apiKeyIv;

    @Column(columnDefinition = "JSON")
    private String models;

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

    public enum Protocol {
        OPENAI, ANTHROPIC
    }
}
