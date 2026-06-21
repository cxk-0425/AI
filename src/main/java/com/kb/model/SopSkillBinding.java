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
 * SOP chunk/node 到可执行 SkillWorkflow 的显式绑定。
 */
@Entity
@Table(name = "sop_skill_binding")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SopSkillBinding {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "sop_doc_id", length = 128)
    private String sopDocId;

    @Column(name = "sop_chunk_id", nullable = false, length = 256)
    private String sopChunkId;

    @Column(name = "sop_node_id", length = 256)
    private String sopNodeId;

    @Column(name = "skill_workflow_id", nullable = false)
    private UUID skillWorkflowId;

    @Column(name = "actions_signature", length = 512)
    private String actionsSignature;

    @Enumerated(EnumType.STRING)
    @Column(name = "binding_type", nullable = false, length = 32)
    private BindingType bindingType;

    @Column(name = "confidence")
    private Double confidence;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private BindingStatus status;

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
        if (bindingType == null) {
            bindingType = BindingType.CONFIRMED;
        }
        if (status == null) {
            status = BindingStatus.ACTIVE;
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

    public enum BindingType {
        AUTO,
        CONFIRMED,
        MANUAL
    }

    public enum BindingStatus {
        ACTIVE,
        DISABLED
    }
}
