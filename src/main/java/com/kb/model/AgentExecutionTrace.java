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
 * CONFIG 链路的一次执行轨迹，等待用户确认后可沉淀为候选 skill。
 */
@Entity
@Table(name = "agent_execution_trace")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentExecutionTrace {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "user_query", nullable = false, columnDefinition = "TEXT")
    private String userQuery;

    @Column(name = "sop_sources_json", columnDefinition = "TEXT")
    private String sopSourcesJson;

    @Column(name = "sop_matches_json", columnDefinition = "TEXT")
    private String sopMatchesJson;

    @Column(name = "plan_steps_json", nullable = false, columnDefinition = "TEXT")
    private String planStepsJson;

    @Column(name = "execution_path", length = 32)
    private String executionPath;

    @Column(name = "match_reason", columnDefinition = "TEXT")
    private String matchReason;

    @Column(name = "match_confidence")
    private Double matchConfidence;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 32)
    private TraceStatus status;

    @Column(name = "confirmed_at")
    private LocalDateTime confirmedAt;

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
            status = TraceStatus.PENDING_CONFIRMATION;
        }
        createdAt = LocalDateTime.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    public void preUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public enum TraceStatus {
        PENDING_CONFIRMATION,
        CONFIRMED_SUCCESS,
        REPORTED_PROBLEM
    }
}
