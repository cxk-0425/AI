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
 * 用户确认成功后沉淀出的候选/正式 Skill 流程。
 */
@Entity
@Table(name = "skill_workflow")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SkillWorkflow {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "source_execution_id", nullable = false)
    private UUID sourceExecutionId;

    @Column(name = "intent_signature", nullable = false, length = 256)
    private String intentSignature;

    @Column(name = "user_query", nullable = false, columnDefinition = "TEXT")
    private String userQuery;

    @Column(name = "sop_sources_json", columnDefinition = "TEXT")
    private String sopSourcesJson;

    @Column(name = "sop_matches_json", columnDefinition = "TEXT")
    private String sopMatchesJson;

    @Column(name = "plan_steps_json", nullable = false, columnDefinition = "TEXT")
    private String planStepsJson;

    @Column(name = "actions_signature", nullable = false, length = 512)
    private String actionsSignature;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private WorkflowStatus status;

    @Column(name = "hit_count")
    private Integer hitCount;

    @Column(name = "last_used_at")
    private LocalDateTime lastUsedAt;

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
            status = WorkflowStatus.CANDIDATE;
        }
        if (hitCount == null) {
            hitCount = 0;
        }
        createdAt = LocalDateTime.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    public void preUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public enum WorkflowStatus {
        CANDIDATE,
        ACTIVE,
        DISABLED
    }
}
