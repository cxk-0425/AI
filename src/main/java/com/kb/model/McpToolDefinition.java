package com.kb.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * MCP 工具定义元数据。
 */
@Entity
@Table(name = "mcp_tool_definition")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class McpToolDefinition {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "tool_name", nullable = false, unique = true, length = 128)
    private String toolName;

    @Column(name = "description", nullable = false, columnDefinition = "TEXT")
    private String description;

    @Column(name = "activity_types", columnDefinition = "TEXT")
    private String activityTypes;

    @Column(name = "action_tags", columnDefinition = "TEXT")
    private String actionTags;

    @Column(name = "intent_keywords", columnDefinition = "TEXT")
    private String intentKeywords;

    @Column(name = "params_json", columnDefinition = "TEXT")
    private String paramsJson;

    @Column(name = "http_method", length = 16)
    private String httpMethod;

    @Column(name = "api_path", length = 512)
    private String apiPath;

    @Column(name = "request_schema_json", columnDefinition = "TEXT")
    private String requestSchemaJson;

    @Column(name = "response_schema_json", columnDefinition = "TEXT")
    private String responseSchemaJson;

    @Column(name = "risk_level", length = 32)
    private String riskLevel;

    @Column(name = "version")
    private Integer version;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private ToolStatus status;

    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    public void prePersist() {
        if (id == null) {
            id = UUID.randomUUID();
        }
        if (status == null) {
            status = ToolStatus.ACTIVE;
        }
        if (version == null) {
            version = 1;
        }
        createdAt = LocalDateTime.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    public void preUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public enum ToolStatus {
        ACTIVE,
        DISABLED
    }
}
